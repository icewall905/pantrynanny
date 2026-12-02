"""Normal-price estimates for shopping items: verified > found on the web by an agent >
learned from offers > AI guess."""

import asyncio
import re
import time
import uuid
from collections.abc import Iterable
from datetime import UTC, datetime
from decimal import Decimal, InvalidOperation
from statistics import median
from typing import TYPE_CHECKING, Any

from fastapi import FastAPI
from sqlalchemy import select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.ext.asyncio import AsyncSession

from ..logging import get_logger
from ..models import ItemPrice, OfferPriceSeen, ShoppingItem

if TYPE_CHECKING:
    from ..ai.client import AIClient
    from ..schemas.shopping import ShoppingItemOut

log = get_logger("pantrynanny.prices")

# Offers are cheaper than the normal shelf price; learned prices are scaled back up.
OFFER_TO_NORMAL = Decimal("1.25")
CENT = Decimal("0.01")
MAX_AI_BATCH = 30
AI_RETRY_S = 600.0
PIECE_UNITS = (None, "pcs", "pkg")

_TAG = re.compile(r"\s*\([^()]*?-\s*\d+(?:[.,]\d+)?\s*kr\)\s*$", re.I)

_inflight: set[tuple[uuid.UUID, str]] = set()
_failed: dict[tuple[uuid.UUID, str], float] = {}
_tasks: set[asyncio.Task] = set()


def norm_text(s: str | None) -> str:
    return " ".join((s or "").split()).casefold()


def name_key(name: str | None) -> str:
    """Normalised item name; LifeHub's "(Store - 12kr)" label is dropped."""
    return norm_text(_TAG.sub("", name or ""))


def _money(v: Decimal) -> Decimal:
    return v.quantize(CENT)


async def record_offer_prices(session: AsyncSession, offers: Iterable[dict[str, Any]]) -> int:
    """Remember every priced offer (kept after the offer itself expires)."""
    now = datetime.now(UTC)
    rows: dict[tuple[str, str], dict[str, Any]] = {}
    for o in offers:
        price, key = o.get("price"), name_key(o.get("product_name"))
        if price is None or price <= 0 or not key:
            continue
        rows[(o["store_name"], o["source_id"])] = {
            "name_key": key,
            "store": o["store_name"],
            "source_id": o["source_id"],
            "price": price,
            "seen_at": now,
        }
    values = list(rows.values())
    for i in range(0, len(values), 500):
        stmt = insert(OfferPriceSeen).values(values[i : i + 500])
        await session.execute(
            stmt.on_conflict_do_update(
                index_elements=["store", "source_id"],
                set_={
                    "name_key": stmt.excluded.name_key,
                    "price": stmt.excluded.price,
                    "seen_at": stmt.excluded.seen_at,
                },
            )
        )
    return len(values)


async def _upsert(
    session: AsyncSession,
    household_id: uuid.UUID,
    rows: list[dict[str, Any]],
    *,
    protect: tuple[str, ...],
) -> None:
    """Insert or update; existing rows whose source is in ``protect`` are left alone."""
    if not rows:
        return
    # Fixed key order so concurrent upserts for one household cannot deadlock.
    rows = sorted(rows, key=lambda r: r["name_key"])
    stmt = insert(ItemPrice).values(
        [
            {"household_id": household_id, "updated_at": datetime.now(UTC), "per": None, **r}
            for r in rows
        ]
    )
    stmt = stmt.on_conflict_do_update(
        index_elements=["household_id", "name_key"],
        set_={
            "price": stmt.excluded.price,
            "per": stmt.excluded.per,
            "source": stmt.excluded.source,
            "product_id": stmt.excluded.product_id,
            "updated_at": stmt.excluded.updated_at,
        },
        where=ItemPrice.source.not_in(protect) if protect else None,
    )
    await session.execute(stmt)


async def set_verified(
    session: AsyncSession,
    household_id: uuid.UUID,
    name: str,
    price: Decimal,
    product_id: uuid.UUID | None = None,
) -> str:
    key = name_key(name)
    await _upsert(
        session,
        household_id,
        [
            {
                "name_key": key,
                "product_id": product_id,
                "price": _money(price),
                "source": "verified",
            }
        ],
        protect=(),
    )
    return key


async def set_web_price(
    session: AsyncSession,
    household_id: uuid.UUID,
    name: str,
    price: Decimal,
    per: str | None = None,
) -> ItemPrice | None:
    """Save a normal price an agent found on supermarket sites (source ``web``). Never replaces
    a user-verified price. Returns the row now stored for that name (None for an empty name)."""
    key = name_key(name)
    if not key:
        return None
    await _upsert(
        session,
        household_id,
        [
            {
                "name_key": key,
                "product_id": None,
                "price": _money(price),
                "per": per,
                "source": "web",
            }
        ],
        protect=("verified",),
    )
    return await session.scalar(
        select(ItemPrice)
        .where(ItemPrice.household_id == household_id, ItemPrice.name_key == key)
        .execution_options(populate_existing=True)
    )


async def list_prices(session: AsyncSession, household_id: uuid.UUID) -> list[ItemPrice]:
    stmt = (
        select(ItemPrice).where(ItemPrice.household_id == household_id).order_by(ItemPrice.name_key)
    )
    return list((await session.execute(stmt)).scalars().all())


async def estimates_for(
    session: AsyncSession, household_id: uuid.UUID, items: Iterable[ShoppingItem]
) -> dict[uuid.UUID, tuple[Decimal, str]]:
    """Estimated normal price per item id (items with their own price are skipped)."""
    from .shopping import sale_ended, today_start

    today = today_start()
    by_key: dict[str, list[uuid.UUID]] = {}
    for it in items:
        if it.price is None or sale_ended(it, today):
            by_key.setdefault(name_key(it.name), []).append(it.id)
    by_key.pop("", None)
    if not by_key:
        return {}
    keys = list(by_key)
    existing = {
        r.name_key: r
        for r in (
            await session.execute(
                select(ItemPrice).where(
                    ItemPrice.household_id == household_id, ItemPrice.name_key.in_(keys)
                )
            )
        )
        .scalars()
        .all()
    }
    found: dict[str, tuple[Decimal, str]] = {
        k: (r.price, r.source) for k, r in existing.items() if r.source in ("verified", "web")
    }
    rest = [k for k in keys if k not in found]
    if rest:
        seen: dict[str, list[Decimal]] = {}
        for k, p in (
            await session.execute(
                select(OfferPriceSeen.name_key, OfferPriceSeen.price).where(
                    OfferPriceSeen.name_key.in_(rest)
                )
            )
        ).all():
            seen.setdefault(k, []).append(p)
        learned: list[dict[str, Any]] = []
        for k, prices in seen.items():
            price = _money(Decimal(median(prices)) * OFFER_TO_NORMAL)
            found[k] = (price, "offers")
            cur = existing.get(k)
            if cur is None or cur.source != "offers" or cur.price != price:
                learned.append(
                    {"name_key": k, "product_id": None, "price": price, "source": "offers"}
                )
        await _upsert(session, household_id, learned, protect=("verified", "web"))
        for k, r in existing.items():
            if k not in found and r.source in ("offers", "ai"):
                found[k] = (r.price, r.source)
    return {iid: found[k] for k, ids in by_key.items() if k in found for iid in ids}


def _line_total(it: ShoppingItem, price: Decimal | None) -> Decimal | None:
    if price is None:
        return None
    if it.unit in PIECE_UNITS:
        return _money(price * it.quantity)
    return _money(price)


async def decorate(
    session: AsyncSession,
    household_id: uuid.UUID,
    items: list[ShoppingItem],
    app: FastAPI | None = None,
) -> list["ShoppingItemOut"]:
    """Serialise items with estimated_price / price_source / line_total (one estimates call).
    Names without any estimate are queued for the AI when ``app`` is given."""
    from ..schemas.shopping import ShoppingItemOut
    from .shopping import sale_ended, store_offer_prices, today_start

    est = await estimates_for(session, household_id, items)
    at_store = await store_offer_prices(session, items)
    today = today_start()
    out: list[ShoppingItemOut] = []
    missing: list[str] = []
    for it in items:
        o = ShoppingItemOut.model_validate(it)
        o.sale_ended = sale_ended(it, today)
        own = it.price if it.price is not None and not o.sale_ended else None
        hit = at_store.get(it.id)
        if hit is not None:
            # a current offer at the item's store beats its set price (which stays in `price`)
            o.store_offer_id, o.store_offer_price, o.store_offer_until = hit
            o.estimated_price = None
            own = hit[1]
            o.price_source = "offer"
        elif own is not None:
            o.price_source = "offer" if it.price_is_sale else "manual"
        elif it.id in est:
            o.estimated_price, o.price_source = est[it.id]
        elif not it.checked and name_key(it.name):
            missing.append(it.name)
        o.line_total = _line_total(it, own if own is not None else o.estimated_price)
        out.append(o)
    if missing and app is not None:
        queue_ai_estimates(app, household_id, missing)
    return out


# ---- AI estimates -----------------------------------------------------------------------------

_PROMPT = (
    "You estimate everyday supermarket prices in Denmark (Netto, Rema 1000, Føtex), normal shelf "
    "price without offers, in DKK, for one typical pack or unit of each item. Answer with JSON "
    'only: {"prices": {"<item name exactly as given>": <number>}}. Omit items you cannot price.'
)


def _parse_prices(text: str, names: list[str]) -> dict[str, Decimal]:
    from ..ai.service import parse_json_object

    raw = parse_json_object(text).get("prices")
    if not isinstance(raw, dict):
        raise ValueError("missing prices")
    wanted = {name_key(n) for n in names}
    out: dict[str, Decimal] = {}
    for n, v in raw.items():
        k = name_key(str(n))
        try:
            p = _money(Decimal(str(v)))
        except InvalidOperation:
            continue
        if not p.is_finite():
            continue
        if k in wanted and Decimal(0) < p < Decimal(10000):
            out[k] = p
    return out


def queue_ai_estimates(app: FastAPI, household_id: uuid.UUID, names: Iterable[str]) -> bool:
    """Fire-and-forget: ask the AI for prices of names without an estimate. Never blocks."""
    from ..ai.client import get_ai_client

    ai = get_ai_client(app)
    if not ai.enabled or not ai.feature("prices"):
        return False
    now = time.monotonic()
    todo: dict[str, str] = {}
    for n in names:
        k = name_key(n)
        ident = (household_id, k)
        if not k or ident in _inflight or _failed.get(ident, 0.0) > now:
            continue
        todo.setdefault(k, n.strip()[:80])
    batch = list(todo.items())[:MAX_AI_BATCH]
    if not batch:
        return False
    idents = [(household_id, k) for k, _ in batch]
    _inflight.update(idents)
    task = asyncio.create_task(
        run_ai_estimates(ai, app.state.sessionmaker, household_id, [n for _, n in batch], idents)
    )
    _tasks.add(task)
    task.add_done_callback(_tasks.discard)
    return True


async def run_ai_estimates(
    ai: "AIClient",
    sm,
    household_id: uuid.UUID,
    names: list[str],
    idents: list[tuple[uuid.UUID, str]],
) -> int:
    """Ask once for all names and store the answers as source=ai. Never raises."""
    stored = 0
    got: dict[str, Decimal] = {}
    try:
        await ai.refresh(sm)
        if not ai.feature("prices"):
            return 0
        msg = await ai.chat(
            [
                {"role": "system", "content": _PROMPT},
                {"role": "user", "content": "\n".join(names)},
            ],
            json_mode=True,
            max_tokens=1024,
            temperature=0.2,
        )
        got = _parse_prices(msg.get("content") or "", names)
        async with sm() as session:
            await _upsert(
                session,
                household_id,
                [
                    {"name_key": k, "product_id": None, "price": p, "source": "ai"}
                    for k, p in got.items()
                ],
                protect=("verified", "web"),
            )
            await session.commit()
        stored = len(got)
    except asyncio.CancelledError:
        raise
    except Exception as exc:  # noqa: BLE001 -- background guess; must not surface anywhere
        log.warning("ai_prices_failed", error=type(exc).__name__)
    finally:
        retry = time.monotonic() + AI_RETRY_S
        for ident in idents:
            _inflight.discard(ident)
            if ident[1] not in got or stored == 0:
                _failed[ident] = retry
        if len(_failed) > 5000:
            _failed.clear()
    return stored
