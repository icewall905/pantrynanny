"""Store offers copied from LifeHub (HTTP mocked with respx), actions, shopping from offers."""

from datetime import UTC, datetime, timedelta

import httpx
import pytest
import respx
from sqlalchemy import select, text

from pantrynanny.models import Offer
from pantrynanny.services import offers as svc

LIFE = "https://life.example.com"
IMG_HOST = "http://img.example.net"


def _day(offset: int) -> str:
    return (datetime.now(UTC) + timedelta(days=offset)).date().isoformat()


def raw_offer(oid="o1", store="Lidl", name="Kaffe", price=59.95, end=3, **kw) -> dict:
    return {
        "id": 900,
        "offer_id": oid,
        "store_name": store,
        "product_name": name,
        "description": "400 g",
        "price": price,
        "quantity": "400 g",
        "validity_start": _day(-1),
        "validity_end": _day(end),
        "created_at": "2026-11-28T08:00:00.000Z",
        "image_url": f"{IMG_HOST}/img/{oid}.jpg",
        "logo_url": f"{IMG_HOST}/logo/{store}.png",
        "price_per_kg": 149.88,
        "price_per_l": None,
        "price_per_can": None,
        "price_per_item": None,
        **kw,
    }


@pytest.fixture
def lifehub(app, monkeypatch):
    monkeypatch.setattr(app.state.settings, "offers_lifehub_url", LIFE + "/")
    with respx.mock(assert_all_called=False) as m:
        m.browse = m.get(f"{LIFE}/api/offers/browse").mock(
            return_value=httpx.Response(
                200,
                json={
                    "offers": [raw_offer(), raw_offer("o2", "Netto", "Agurk", 5, end=1)],
                    "freshness": {"Lidl": "2026-11-30T05:00:00.000Z"},
                    "fetchedAt": "2026-11-30T06:00:00.000Z",
                },
            )
        )
        m.aisles = m.get(f"{LIFE}/api/offers/aisles").mock(
            return_value=httpx.Response(
                200, json={"aisles": {"Lidl|o1": "drinks"}, "pending": 1, "running": False}
            )
        )
        yield m


async def refresh(env) -> dict:
    r = await env.client.post("/api/offers/refresh", headers=env.admin)
    assert r.status_code == 200, r.text
    return r.json()


async def offers(env) -> list[dict]:
    r = await env.client.get("/api/offers/browse", headers=env.member)
    assert r.status_code == 200, r.text
    return r.json()["offers"]


async def test_refresh_upserts_and_browse_has_lifehub_shape(env, lifehub):
    body = await refresh(env)
    assert body["count"] == 2 and body["fetchedAt"]
    r = await env.client.get("/api/offers/browse", headers=env.member)
    data = r.json()
    assert data["freshness"] == {"Lidl": "2026-11-30T05:00:00.000Z"}
    assert data["fetchedAt"] == body["fetchedAt"]
    kaffe = next(o for o in data["offers"] if o["product_name"] == "Kaffe")
    assert set(kaffe) == {
        "id",
        "offer_id",
        "store_name",
        "product_name",
        "description",
        "price",
        "quantity",
        "validity_start",
        "validity_end",
        "created_at",
        "image_url",
        "logo_url",
        "price_per_kg",
        "price_per_l",
        "price_per_can",
        "price_per_item",
        "ai_aisle",
    }
    assert kaffe["offer_id"] == "o1" and kaffe["price"] == 59.95 and kaffe["ai_aisle"] == "drinks"
    assert kaffe["image_url"] == "/api/offers/image?url=http%3A%2F%2Fimg.example.net%2Fimg%2Fo1.jpg"
    assert kaffe["price_per_kg"] == 149.88 and kaffe["price_per_l"] is None
    first_id = kaffe["id"]

    # second refresh: same row updated in place, a vanished offer is dropped
    lifehub.browse.mock(
        return_value=httpx.Response(
            200, json={"offers": [raw_offer(price=49.95)], "freshness": {}, "fetchedAt": None}
        )
    )
    assert (await refresh(env))["count"] == 1
    rows = await offers(env)
    assert [(o["id"], o["price"]) for o in rows] == [(first_id, 49.95)]


async def test_refresh_drops_long_ended_offers_and_keeps_shopping_copy(env, lifehub):
    await refresh(env)
    kaffe = next(o for o in await offers(env) if o["product_name"] == "Kaffe")
    r = await env.client.post(
        "/api/shopping/from-offer", json={"offer_id": kaffe["id"]}, headers=env.member
    )
    assert r.json()["status"] == "added"
    async with env.app.state.sessionmaker() as s, s.begin():
        await s.execute(
            text("UPDATE offers SET validity_end = now() - interval '3 days' WHERE id = :i"),
            {"i": kaffe["id"]},
        )
    # LifeHub answers empty: only the ended offer goes, Agurk stays (empty is not trusted)
    lifehub.browse.mock(
        return_value=httpx.Response(200, json={"offers": [], "freshness": {}, "fetchedAt": None})
    )
    await refresh(env)
    async with env.app.state.sessionmaker() as s:
        names = (await s.execute(select(Offer.product_name))).scalars().all()
    assert names == ["Agurk"]
    item = (await env.client.get("/api/shopping", headers=env.member)).json()[0]
    assert item["offer_id"] is None and item["price"] == 59.95 and item["store"] == "Lidl"


async def test_browse_hides_ended_offers(env, lifehub):
    lifehub.browse.mock(
        return_value=httpx.Response(
            200,
            json={
                "offers": [raw_offer(), raw_offer("old", name="Gammel", end=-2)],
                "freshness": {},
            },
        )
    )
    await refresh(env)
    assert [o["product_name"] for o in await offers(env)] == ["Kaffe"]


async def test_refresh_errors(env, app, monkeypatch):
    r = await env.client.post("/api/offers/refresh", headers=env.admin)
    assert r.status_code == 503 and r.json()["detail"] == "offers source not configured"
    monkeypatch.setattr(app.state.settings, "offers_lifehub_url", LIFE)
    r = await env.client.post("/api/offers/refresh", headers=env.member)
    assert r.status_code == 403
    with respx.mock() as m:
        m.get(f"{LIFE}/api/offers/browse").mock(side_effect=httpx.ConnectError("down"))
        r = await env.client.post("/api/offers/refresh", headers=env.admin)
    assert r.status_code == 502
    # unconfigured browse is simply empty
    r = await env.client.get("/api/offers/browse", headers=env.member)
    assert r.json() == {"offers": [], "freshness": {}, "fetchedAt": None}


async def test_refresh_survives_missing_aisles(env, lifehub):
    lifehub.aisles.mock(return_value=httpx.Response(500, json={"error": "x"}))
    assert (await refresh(env))["count"] == 2
    assert all(o["ai_aisle"] is None for o in await offers(env))


async def test_refresh_loop_logs_and_continues(app, monkeypatch):
    calls = []

    async def boom(session, settings):
        calls.append(1)
        raise RuntimeError("nope")

    async def stop(_):
        raise KeyboardInterrupt  # leave the loop after one round

    monkeypatch.setattr(svc, "refresh_from_lifehub", boom)
    monkeypatch.setattr(svc.asyncio, "sleep", stop)
    with pytest.raises(KeyboardInterrupt):
        await svc.refresh_loop(app.state.sessionmaker, app.state.settings)
    assert calls == [1]


async def test_image_proxy_allowlist(env, lifehub, client):
    await refresh(env)
    url = f"{IMG_HOST}/img/o1.jpg"
    lifehub.get(url).mock(
        return_value=httpx.Response(
            200, content=b"\x89PNG..", headers={"content-type": "image/png"}
        )
    )
    r = await client.get("/api/offers/image", params={"url": url})  # no auth needed
    assert r.status_code == 200 and r.content == b"\x89PNG.."
    assert r.headers["content-type"] == "image/png"
    assert "max-age=86400" in r.headers["cache-control"]
    for bad in (
        "http://evil.example.org/x.jpg",
        "http://img.example.net.evil.org/x.jpg",
        "file:///etc/passwd",
        "http://user:pw@img.example.net/x.jpg",
    ):
        r = await client.get("/api/offers/image", params={"url": bad})
        assert r.status_code == 404, bad
    # not an image / too big
    lifehub.get(f"{IMG_HOST}/page").mock(
        return_value=httpx.Response(200, text="<html>", headers={"content-type": "text/html"})
    )
    r = await client.get("/api/offers/image", params={"url": f"{IMG_HOST}/page"})
    assert r.status_code == 502
    lifehub.get(f"{IMG_HOST}/big").mock(
        return_value=httpx.Response(
            200, content=b"0" * (svc.IMAGE_MAX_BYTES + 1), headers={"content-type": "image/jpeg"}
        )
    )
    r = await client.get("/api/offers/image", params={"url": f"{IMG_HOST}/big"})
    assert r.status_code == 502


async def test_actions_idempotent_and_per_household(env, other_env):
    body = {"product_name": "Kaffe", "store_name": "Lidl", "action": "favorite"}
    r = await env.client.post("/api/offers/actions", json=body, headers=env.member)
    assert r.status_code == 201
    first = r.json()
    assert set(first) == {"id", "product_name", "store_name", "action", "created_at"}
    r = await env.client.post("/api/offers/actions", json=body, headers=env.member)
    assert r.status_code == 200 and r.json()["id"] == first["id"]
    r = await env.client.post(
        "/api/offers/actions", json={**body, "action": "blacklist"}, headers=env.member
    )
    assert r.status_code == 201
    r = await env.client.post(
        "/api/offers/actions", json={**body, "action": "nope"}, headers=env.member
    )
    assert r.status_code == 422
    assert len((await env.client.get("/api/offers/actions", headers=env.member)).json()) == 2
    assert (await env.client.get("/api/offers/actions", headers=other_env.member)).json() == []
    r = await env.client.delete(f"/api/offers/actions/{first['id']}", headers=other_env.member)
    assert r.status_code == 404
    r = await env.client.delete(f"/api/offers/actions/{first['id']}", headers=env.member)
    assert r.status_code == 204
    assert len((await env.client.get("/api/offers/actions", headers=env.member)).json()) == 1


async def test_deals_and_monitors_pass_through(env, app, monkeypatch):
    for path in ("/api/offers/deals", "/api/offers/monitors"):
        r = await env.client.get(path, headers=env.member)
        assert r.status_code == 503 and r.json()["detail"] == "offers source not configured"
    r = await env.client.put("/api/offers/monitors/3", json={"enabled": False}, headers=env.member)
    assert r.status_code == 503
    monkeypatch.setattr(app.state.settings, "offers_lifehub_url", LIFE)
    deal = {"monitor_id": 3, "raw_price_dkk": 10, "monitor_name": "Kaffe"}
    with respx.mock() as m:
        hist = m.get(f"{LIFE}/api/offer-monitors/history").mock(
            return_value=httpx.Response(200, json=[deal])
        )
        m.get(f"{LIFE}/api/offer-monitors").mock(return_value=httpx.Response(200, json=[]))
        put = m.put(f"{LIFE}/api/offer-monitors/3").mock(
            return_value=httpx.Response(200, json={"id": 3, "enabled": False})
        )
        m.put(f"{LIFE}/api/offer-monitors/4").mock(
            return_value=httpx.Response(404, json={"error": "Monitor not found"})
        )
        r = await env.client.get("/api/offers/deals?days=7", headers=env.member)
        assert r.status_code == 200 and r.json() == [deal]
        assert hist.calls.last.request.url.params["days"] == "7"
        assert hist.calls.last.request.url.params["activeOnly"] == "true"
        assert (await env.client.get("/api/offers/monitors", headers=env.member)).json() == []
        r = await env.client.put(
            "/api/offers/monitors/3", json={"enabled": False}, headers=env.member
        )
        assert r.json() == {"id": 3, "enabled": False}
        assert put.calls.last.request.content == b'{"enabled":false}'
        r = await env.client.put(
            "/api/offers/monitors/4", json={"enabled": True}, headers=env.member
        )
        assert r.status_code == 404
    with respx.mock() as m:
        m.get(f"{LIFE}/api/offer-monitors").mock(side_effect=httpx.ConnectError("down"))
        r = await env.client.get("/api/offers/monitors", headers=env.member)
        assert r.status_code == 502


async def test_from_offer_added_exists_and_remove(env, lifehub, other_env):
    await refresh(env)
    rows = await offers(env)
    kaffe = next(o for o in rows if o["product_name"] == "Kaffe")
    agurk = next(o for o in rows if o["product_name"] == "Agurk")
    r = await env.client.post(
        "/api/shopping/from-offer", json={"offer_id": kaffe["id"]}, headers=env.member
    )
    assert r.status_code == 200
    body = r.json()
    item = body["item"]
    assert body["status"] == "added"
    assert item["name"] == "Kaffe" and item["store"] == "Lidl" and item["price"] == 59.95
    assert item["offer_id"] == kaffe["id"] and item["icon"] == "🧃"
    assert item["offer_valid_until"][:10] == kaffe["validity_end"][:10]
    r = await env.client.post(
        "/api/shopping/from-offer", json={"offer_id": kaffe["id"]}, headers=env.member
    )
    assert r.json()["status"] == "exists" and r.json()["item"]["id"] == item["id"]
    # same product and store typed by hand counts as already there
    await env.client.post(
        "/api/shopping", json={"name": " agurk ", "store": "netto"}, headers=env.member
    )
    r = await env.client.post(
        "/api/shopping/from-offer", json={"offer_id": agurk["id"]}, headers=env.member
    )
    assert r.json()["status"] == "exists" and r.json()["item"]["offer_id"] is None
    # another household adds its own copy; remove-offer only touches the caller's list
    r = await env.client.post(
        "/api/shopping/from-offer", json={"offer_id": kaffe["id"]}, headers=other_env.member
    )
    assert r.json()["status"] == "added"
    r = await env.client.post(
        "/api/shopping/remove-offer", json={"offer_id": kaffe["id"]}, headers=env.member
    )
    assert r.status_code == 204
    names = [i["name"] for i in (await env.client.get("/api/shopping", headers=env.member)).json()]
    assert names == ["agurk"]
    assert len((await env.client.get("/api/shopping", headers=other_env.member)).json()) == 1
    r = await env.client.post(
        "/api/shopping/from-offer",
        json={"offer_id": "00000000-0000-0000-0000-000000000000"},
        headers=env.member,
    )
    assert r.status_code == 404


async def test_shopping_icon_price_and_unlink(env, lifehub):
    await refresh(env)
    kaffe = next(o for o in await offers(env) if o["product_name"] == "Kaffe")
    item = (
        await env.client.post(
            "/api/shopping/from-offer", json={"offer_id": kaffe["id"]}, headers=env.member
        )
    ).json()["item"]
    r = await env.client.patch(
        f"/api/shopping/{item['id']}",
        json={"offer_id": None, "price": 55.5, "icon": "☕"},
        headers={**env.member, "If-Match": str(item["version"])},
    )
    assert r.status_code == 200, r.text
    out = r.json()
    assert out["offer_id"] is None and out["offer_valid_until"] is None
    assert out["price"] == 55.5 and out["icon"] == "☕"
    r = await env.client.patch(
        f"/api/shopping/{item['id']}",
        json={"offer_id": "00000000-0000-0000-0000-000000000000"},
        headers={**env.member, "If-Match": str(out["version"])},
    )
    assert r.status_code == 404
    r = await env.client.post(
        "/api/shopping", json={"name": "Æg", "icon": "🥚", "price": 32}, headers=env.member
    )
    assert r.status_code == 201 and r.json()["icon"] == "🥚" and r.json()["price"] == 32
    r = await env.client.post(
        "/api/shopping", json={"name": "Æg2", "price": 1.234}, headers=env.member
    )
    assert r.status_code == 422


async def test_patch_links_offer_in_place(env, lifehub):
    await refresh(env)
    agurk = next(o for o in await offers(env) if o["product_name"] == "Agurk")
    item = (
        await env.client.post(
            "/api/shopping",
            json={"name": "Agurk", "quantity": 3, "note": "økologisk", "icon": "🥒"},
            headers=env.member,
        )
    ).json()
    r = await env.client.patch(
        f"/api/shopping/{item['id']}",
        json={"offer_id": agurk["id"]},
        headers={**env.member, "If-Match": str(item["version"])},
    )
    assert r.status_code == 200, r.text
    out = r.json()
    assert out["id"] == item["id"] and out["offer_id"] == agurk["id"]
    assert out["store"] == "Netto" and out["price"] == 5
    assert out["offer_valid_until"][:10] == agurk["validity_end"][:10]
    assert out["quantity"] == 3 and out["note"] == "økologisk" and out["icon"] == "🥒"
    # store / price sent in the same patch win over the offer's
    r = await env.client.patch(
        f"/api/shopping/{item['id']}",
        json={"offer_id": agurk["id"], "store": "Føtex", "price": 4.5},
        headers={**env.member, "If-Match": str(out["version"])},
    )
    assert r.json()["store"] == "Føtex" and r.json()["price"] == 4.5
    # stale version is refused
    r = await env.client.patch(
        f"/api/shopping/{item['id']}",
        json={"offer_id": agurk["id"]},
        headers={**env.member, "If-Match": str(out["version"])},
    )
    assert r.status_code == 409
