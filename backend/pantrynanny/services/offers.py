"""Store offers copied from LifeHub, plus thin pass-through calls for its deal monitors.

LifeHub (``PN_OFFERS_LIFEHUB_URL``) needs no authentication. Offers are global (not per
household); each refresh upserts what LifeHub calls current or upcoming and drops what it no
longer lists and what ended more than a day ago. Shopping items keep their own copy of the
name, store, price and end date, so a dropped offer only clears their ``offer_id``.
"""

import asyncio
import uuid
from datetime import UTC, date, datetime, time, timedelta
from decimal import Decimal, InvalidOperation
from typing import Any
from urllib.parse import quote, urlparse
from zoneinfo import ZoneInfo

import httpx
from sqlalchemy import delete, or_, select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker

from ..config import Settings
from ..errors import AppError, not_found
from ..logging import get_logger
from ..models import AppSetting, Offer, OfferProductAction
from .prices import record_offer_prices

log = get_logger("pantrynanny.offers")

META_KEY = "offers_refresh"
ACTIONS = ("favorite", "blacklist")
# LifeHub's aisle ids (offer_assistant.js / OfferUtils.kt) and their emoji.
AISLE_EMOJI = {
    "produce": "🥦",
    "meat": "🥩",
    "fish": "🐟",
    "dairy": "🧀",
    "bakery": "🥐",
    "pantry": "🥫",
    "ready": "🍕",
    "frozen": "🧊",
    "snacks": "🍫",
    "drinks": "🧃",
    "alcohol": "🍷",
    "household": "🧽",
    "care": "🧴",
    "pets": "🐾",
    "flowers": "💐",
    "home": "🏠",
    "clothes": "👕",
    "tech": "🔌",
    "toys": "🧸",
}
RASTER_TYPES = {"image/jpeg", "image/png", "image/webp", "image/gif", "image/avif"}
IMAGE_MAX_BYTES = 8 * 1024 * 1024
_TIMEOUT = httpx.Timeout(20.0, connect=5.0)


def lifehub_url(settings: Settings) -> str | None:
    return (settings.offers_lifehub_url or "").strip().rstrip("/") or None


def _client(transport: httpx.AsyncBaseTransport | None = None) -> httpx.AsyncClient:
    return httpx.AsyncClient(timeout=_TIMEOUT, follow_redirects=False, transport=transport)


def unconfigured() -> AppError:
    return AppError(503, "offers_unconfigured", "offers source not configured")


def unreachable() -> AppError:
    return AppError(502, "offers_unreachable", "offers source unreachable")


async def lifehub(
    settings: Settings, method: str, path: str, *, params: dict | None = None, json: Any = None
) -> Any:
    """Call LifeHub and return its JSON. 503 when unconfigured, 502 when it cannot be reached
    or fails; its own 4xx answers (unknown monitor ...) are passed on with their status."""
    base = lifehub_url(settings)
    if base is None:
        raise unconfigured()
    try:
        async with _client() as client:
            r = await client.request(method, base + path, params=params, json=json)
    except httpx.HTTPError:
        raise unreachable() from None
    if r.status_code >= 500 or r.status_code in (401, 403):
        raise unreachable()
    try:
        body = r.json()
    except ValueError:
        raise unreachable() from None
    if r.status_code >= 400:
        detail = body.get("error") if isinstance(body, dict) else None
        raise AppError(r.status_code, "offers_upstream", str(detail or "offers source refused"))
    return body


# ---- parsing ---------------------------------------------------------------------------------


def _text(v: Any) -> str | None:
    if v is None:
        return None
    s = str(v).strip()
    return s or None


def _decimal(v: Any) -> Decimal | None:
    if v is None or isinstance(v, bool):
        return None
    try:
        d = Decimal(str(v).replace(",", "."))
    except InvalidOperation:
        return None
    if not d.is_finite() or abs(d) >= Decimal("100000000"):
        return None
    return d.quantize(Decimal("0.01"))


def _float(v: Any) -> float | None:
    d = _decimal(v)
    return float(d) if d is not None else None


def _when(v: Any, tz: ZoneInfo) -> datetime | None:
    """ISO timestamp or date; a naive value is local time, a bare date is local midnight."""
    s = _text(v)
    if s is None:
        return None
    try:
        if len(s) == 10:
            return datetime.combine(date.fromisoformat(s), time(), tz)
        dt = datetime.fromisoformat(s.replace("Z", "+00:00"))
    except ValueError:
        return None
    return dt if dt.tzinfo else dt.replace(tzinfo=tz)


def source_id(raw: dict) -> str | None:
    """LifeHub's own aisle key uses ``offer_id`` and falls back to its row id."""
    return _text(raw.get("offer_id")) or _text(raw.get("id"))


def parse_offer(raw: Any, aisles: dict, tz: ZoneInfo, fetched_at: datetime) -> dict | None:
    if not isinstance(raw, dict):
        return None
    sid, store, name = source_id(raw), _text(raw.get("store_name")), _text(raw.get("product_name"))
    if not (sid and store and name):
        return None
    aisle = aisles.get(f"{store}|{sid}")
    return {
        "source_id": sid,
        "store_name": store,
        "product_name": name,
        "description": _text(raw.get("description")),
        "price": _decimal(raw.get("price")),
        "quantity": _text(raw.get("quantity")),
        "validity_start": _when(raw.get("validity_start"), tz),
        "validity_end": _when(raw.get("validity_end"), tz),
        "source_created_at": _when(raw.get("created_at"), tz),
        "image_url": _text(raw.get("image_url")),
        "logo_url": _text(raw.get("logo_url")),
        "price_per_kg": _float(raw.get("price_per_kg")),
        "price_per_l": _float(raw.get("price_per_l")),
        "price_per_can": _float(raw.get("price_per_can")),
        "price_per_item": _float(raw.get("price_per_item")),
        "aisle": aisle if isinstance(aisle, str) and aisle.strip() else None,
        "fetched_at": fetched_at,
    }


# ---- refresh ---------------------------------------------------------------------------------


async def refresh_from_lifehub(
    session: AsyncSession, settings: Settings, *, now: datetime | None = None
) -> tuple[int, datetime]:
    """Copy LifeHub's current and upcoming offers. Returns (offers stored, fetched at)."""
    base = lifehub_url(settings)
    if base is None:
        raise unconfigured()
    now = now or datetime.now(UTC)
    tz = ZoneInfo(settings.timezone)
    try:
        async with _client() as client:
            r = await client.get(base + "/api/offers/browse")
            r.raise_for_status()
            browse = r.json()
            aisles: dict = {}
            try:
                a = await client.get(base + "/api/offers/aisles")
                a.raise_for_status()
                aisles = a.json().get("aisles") or {}
            except (httpx.HTTPError, ValueError, AttributeError):
                log.warning("offers_aisles_unavailable")
    except (httpx.HTTPError, ValueError):
        raise unreachable() from None
    raw_offers = browse.get("offers") if isinstance(browse, dict) else None
    if not isinstance(raw_offers, list):
        raise unreachable()
    if not isinstance(aisles, dict):
        aisles = {}

    rows: dict[tuple[str, str], dict] = {}
    for raw in raw_offers:
        row = parse_offer(raw, aisles, tz, now)
        if row is not None:
            rows[(row["store_name"], row["source_id"])] = row  # last one wins on duplicates
    values = list(rows.values())
    for i in range(0, len(values), 500):
        chunk = values[i : i + 500]
        stmt = insert(Offer).values(chunk)
        cols = {c: stmt.excluded[c] for c in chunk[0] if c not in ("store_name", "source_id")}
        await session.execute(
            stmt.on_conflict_do_update(index_elements=["store_name", "source_id"], set_=cols)
        )

    await record_offer_prices(session, values)

    # Gone from LifeHub (withdrawn, or ended) or ended over a day ago. An empty answer is more
    # likely a LifeHub hiccup than "no offers anywhere", so it only drops ended offers.
    gone = [Offer.validity_end < now - timedelta(days=1)]
    if values:
        gone.append(Offer.fetched_at < now)
    await session.execute(delete(Offer).where(or_(*gone)))
    # Sale-priced list items without an offer (LifeHub labels) learn their offer's end date.
    from .shopping import link_sale_prices

    await link_sale_prices(session)

    freshness = browse.get("freshness")
    meta = {
        "fetchedAt": now.isoformat(),
        "freshness": freshness if isinstance(freshness, dict) else {},
    }
    stmt = insert(AppSetting).values(key=META_KEY, value=meta)
    await session.execute(
        stmt.on_conflict_do_update(
            index_elements=["key"], set_={"value": stmt.excluded.value, "updated_at": now}
        )
    )
    await session.flush()
    return len(values), now


async def refresh_loop(sm: async_sessionmaker[AsyncSession], settings: Settings) -> None:
    """Background task: refresh now and every ``offers_refresh_min`` minutes. Never raises."""
    interval = max(1, settings.offers_refresh_min) * 60
    while True:
        try:
            async with sm() as session:
                count, _ = await refresh_from_lifehub(session, settings)
                await session.commit()
            log.info("offers_refreshed", count=count)
        except asyncio.CancelledError:
            raise
        except Exception as exc:  # noqa: BLE001 -- a failed refresh must not stop the app
            log.warning("offers_refresh_failed", error=type(exc).__name__)
        await asyncio.sleep(interval)


# ---- browse ----------------------------------------------------------------------------------


def proxied(url: str | None) -> str | None:
    return f"/api/offers/image?url={quote(url, safe='')}" if url else None


def _num(d: Decimal | None) -> float | None:
    return float(d) if d is not None else None


def _iso(dt: datetime | None) -> str | None:
    return dt.isoformat() if dt else None


def offer_out(o: Offer) -> dict:
    return {
        "id": str(o.id),
        "offer_id": o.source_id,
        "store_name": o.store_name,
        "product_name": o.product_name,
        "description": o.description,
        "price": _num(o.price),
        "quantity": o.quantity,
        "validity_start": _iso(o.validity_start),
        "validity_end": _iso(o.validity_end),
        "created_at": _iso(o.source_created_at),
        "image_url": proxied(o.image_url),
        "logo_url": proxied(o.logo_url),
        "price_per_kg": o.price_per_kg,
        "price_per_l": o.price_per_l,
        "price_per_can": o.price_per_can,
        "price_per_item": o.price_per_item,
        "ai_aisle": o.aisle,
    }


def _start_of_today(settings: Settings) -> datetime:
    tz = ZoneInfo(settings.timezone)
    return datetime.combine(datetime.now(tz).date(), time(), tz)


async def browse(session: AsyncSession, settings: Settings) -> dict:
    """Current and upcoming offers (ended before today are left out), LifeHub's shape."""
    stmt = (
        select(Offer)
        .where(or_(Offer.validity_end.is_(None), Offer.validity_end >= _start_of_today(settings)))
        .order_by(Offer.store_name, Offer.product_name, Offer.id)
    )
    offers = (await session.execute(stmt)).scalars().all()
    meta = await session.scalar(select(AppSetting.value).where(AppSetting.key == META_KEY))
    meta = meta if isinstance(meta, dict) else {}
    return {
        "offers": [offer_out(o) for o in offers],
        "freshness": meta.get("freshness") or {},
        "fetchedAt": meta.get("fetchedAt"),
    }


async def get_offer(session: AsyncSession, offer_id: uuid.UUID) -> Offer:
    offer = await session.get(Offer, offer_id)
    if offer is None:
        raise not_found("Offer not found")
    return offer


def aisle_emoji(aisle: str | None) -> str | None:
    return AISLE_EMOJI.get(aisle or "")


# ---- image proxy -----------------------------------------------------------------------------


async def allowed_image_host(session: AsyncSession, url: str) -> bool:
    """Only hosts that serve an offer's image or store logo (no open proxy, no SSRF)."""
    p = urlparse(url)
    if p.scheme not in ("http", "https") or not p.hostname or p.username or p.password:
        return False
    host = p.hostname.lower()
    for col in (Offer.image_url, Offer.logo_url):
        # The prefix match narrows the rows; the exact host check rejects "host.evil.example".
        rows = await session.execute(select(col).where(col.ilike(f"%://{host}%")).limit(50))
        if any((urlparse(u).hostname or "").lower() == host for u in rows.scalars()):
            return True
    return False


async def fetch_image(
    url: str, transport: httpx.AsyncBaseTransport | None = None
) -> tuple[bytes, str]:
    """Upstream image bytes and content type; 404 when unavailable, 502 when not an image."""
    try:
        async with _client(transport) as client, client.stream("GET", url) as r:
            if r.status_code != 200:
                raise not_found("Image not available")
            ctype = r.headers.get("content-type", "image/jpeg").split(";")[0].strip()
            if ctype not in RASTER_TYPES:  # no SVG: it could carry script
                raise AppError(502, "not_an_image", "Upstream did not return an image")
            declared = r.headers.get("content-length")
            if declared and declared.isdigit() and int(declared) > IMAGE_MAX_BYTES:
                raise AppError(502, "image_too_large", "Image too large")
            buf = bytearray()
            async for chunk in r.aiter_bytes():
                buf.extend(chunk)
                if len(buf) > IMAGE_MAX_BYTES:
                    raise AppError(502, "image_too_large", "Image too large")
    except httpx.HTTPError:
        raise not_found("Image not available") from None
    return bytes(buf), ctype


# ---- household favourite / hidden products ---------------------------------------------------


def action_out(a: OfferProductAction) -> dict:
    return {
        "id": str(a.id),
        "product_name": a.product_name,
        "store_name": a.store_name,
        "action": a.action,
        "created_at": a.created_at.isoformat(),
    }


async def list_actions(session: AsyncSession, household_id: uuid.UUID) -> list[OfferProductAction]:
    stmt = (
        select(OfferProductAction)
        .where(OfferProductAction.household_id == household_id)
        .order_by(OfferProductAction.created_at, OfferProductAction.id)
    )
    return list((await session.execute(stmt)).scalars().all())


async def add_action(
    session: AsyncSession, household_id: uuid.UUID, product_name: str, store_name: str, action: str
) -> tuple[OfferProductAction, bool]:
    """(row, created). Asking twice returns the existing row."""
    values = {
        "household_id": household_id,
        "product_name": product_name.strip(),
        "store_name": store_name.strip(),
        "action": action,
    }
    created = await session.scalar(
        insert(OfferProductAction)
        .values(**values)
        .on_conflict_do_nothing()
        .returning(OfferProductAction.id)
    )
    row = (
        await session.execute(
            select(OfferProductAction)
            .where(*(getattr(OfferProductAction, k) == v for k, v in values.items()))
            .execution_options(populate_existing=True)
        )
    ).scalar_one()
    return row, created is not None


async def delete_action(
    session: AsyncSession, household_id: uuid.UUID, action_id: uuid.UUID
) -> None:
    res = await session.execute(
        delete(OfferProductAction).where(
            OfferProductAction.id == action_id, OfferProductAction.household_id == household_id
        )
    )
    if not res.rowcount:
        raise not_found("Offer action not found")
