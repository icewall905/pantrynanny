"""Shopping-list price estimates: verified > learned from offers > AI guess."""

import asyncio
import json
from decimal import Decimal

import httpx
import pytest
from sqlalchemy import select

from pantrynanny.ai.client import AIClient
from pantrynanny.config import Settings
from pantrynanny.models import ItemPrice, OfferPriceSeen
from pantrynanny.services import prices as svc

from .conftest import TEST_DB_URL
from .test_offers import lifehub, raw_offer, refresh  # noqa: F401


async def add(env, **body) -> dict:
    r = await env.client.post("/api/shopping", json=body, headers=env.member)
    assert r.status_code in (200, 201), r.text
    return r.json()


async def shopping(env) -> dict[str, dict]:
    r = await env.client.get("/api/shopping", headers=env.member)
    assert r.status_code == 200, r.text
    return {i["name"]: i for i in r.json()}


async def seen(app, key, *prices, store="Lidl"):
    async with app.state.sessionmaker() as s, s.begin():
        await svc.record_offer_prices(
            s,
            [
                {"product_name": key, "store_name": store, "source_id": f"{key}-{i}", "price": p}
                for i, p in enumerate(prices)
            ],
        )


def test_name_key_strips_offer_tag():
    assert svc.name_key("  Kaffe  (Lidl - 59.95kr) ") == "kaffe"
    assert svc.name_key("Skyr (Netto - 12kr)") == "skyr"
    assert svc.name_key("Økologisk  MÆLK") == "økologisk mælk"


async def test_offers_median_times_factor_and_cache(env, app):
    await seen(app, "kaffe", Decimal("40"), Decimal("50"), Decimal("100"))
    await add(env, name="Kaffe", quantity=2)
    i = (await shopping(env))["Kaffe"]
    assert i["price"] is None and i["price_source"] == "offers"
    assert i["estimated_price"] == 62.5  # median 50 x 1.25
    assert i["line_total"] == 125.0
    async with app.state.sessionmaker() as s:
        row = (await s.execute(select(ItemPrice).where(ItemPrice.name_key == "kaffe"))).scalar_one()
    assert row.source == "offers" and row.price == Decimal("62.50")


async def test_verified_beats_offers_and_ai(env, app):
    await seen(app, "ost", Decimal("20"))
    await add(env, name="Ost")
    assert (await shopping(env))["Ost"]["price_source"] == "offers"
    r = await env.client.put(
        "/api/prices", json={"name": "Ost (Netto - 20kr)", "price": 39.5}, headers=env.member
    )
    assert r.status_code == 200 and r.json() == {
        "name_key": "ost",
        "price": 39.5,
        "source": "verified",
    }
    i = (await shopping(env))["Ost"]
    assert i["price_source"] == "verified" and i["estimated_price"] == 39.5
    # a later offer sync must not overwrite verified
    await seen(app, "ost", Decimal("5"), store="Netto")
    assert (await shopping(env))["Ost"]["estimated_price"] == 39.5
    rows = (await env.client.get("/api/prices", headers=env.member)).json()
    assert [(x["name_key"], x["source"]) for x in rows] == [("ost", "verified")]


async def test_ai_row_used_but_offers_win(env, app):
    async with app.state.sessionmaker() as s, s.begin():
        s.add(
            ItemPrice(
                household_id=env.household_id,
                name_key="te",
                price=Decimal("30"),
                source="ai",
            )
        )
    await add(env, name="Te")
    i = (await shopping(env))["Te"]
    assert i["price_source"] == "ai" and i["estimated_price"] == 30.0
    await seen(app, "te", Decimal("16"))
    i = (await shopping(env))["Te"]
    assert i["price_source"] == "offers" and i["estimated_price"] == 20.0


async def test_patch_save_as_normal_and_line_totals(env):
    a = await add(env, name="Smør", quantity=3)
    r = await env.client.patch(
        f"/api/shopping/{a['id']}",
        json={"price": 22.5, "save_as_normal": True},
        headers={**env.member, "If-Match": str(a["version"])},
    )
    assert r.status_code == 200, r.text
    body = r.json()
    assert body["price"] == 22.5 and body["price_source"] == "manual"
    assert body["estimated_price"] is None and body["line_total"] == 67.5
    b = await add(env, name="Smør", quantity=2, unit="kg")  # same name, weight: price as-is
    assert b["estimated_price"] == 22.5 and b["price_source"] == "verified"
    assert b["line_total"] == 22.5
    c = await add(env, name="Ukendt ting")
    assert c["estimated_price"] is None and c["price_source"] is None
    assert c["line_total"] is None


async def test_without_save_as_normal_nothing_verified(env):
    a = await add(env, name="Brød")
    r = await env.client.patch(
        f"/api/shopping/{a['id']}",
        json={"price": 20},
        headers={**env.member, "If-Match": str(a["version"])},
    )
    assert r.status_code == 200
    assert (await env.client.get("/api/prices", headers=env.member)).json() == []


async def test_put_price_validation(env):
    r = await env.client.put("/api/prices", json={"name": "x", "price": -1}, headers=env.member)
    assert r.status_code == 422
    r = await env.client.put(
        "/api/prices",
        json={"name": "x", "price": 1, "product_id": "00000000-0000-0000-0000-000000000000"},
        headers=env.member,
    )
    assert r.status_code == 404


async def test_offer_sync_records_prices_and_prices_flow_to_list(env, app, lifehub):  # noqa: F811
    await refresh(env)
    async with app.state.sessionmaker() as s:
        rows = (await s.execute(select(OfferPriceSeen))).scalars().all()
    assert {(r.name_key, r.store, r.price) for r in rows} == {
        ("kaffe", "Lidl", Decimal("59.95")),
        ("agurk", "Netto", Decimal("5.00")),
    }
    await refresh(env)  # idempotent (unique store+source_id)
    async with app.state.sessionmaker() as s:
        assert len((await s.execute(select(OfferPriceSeen))).scalars().all()) == 2
    await add(env, name="Agurk")
    assert (await shopping(env))["Agurk"]["estimated_price"] == 6.25


async def test_record_offer_prices_skips_unpriced(app):
    async with app.state.sessionmaker() as s, s.begin():
        n = await svc.record_offer_prices(
            s,
            [
                {"product_name": "A", "store_name": "X", "source_id": "1", "price": None},
                {"product_name": "B", "store_name": "X", "source_id": "2", "price": Decimal(0)},
            ],
        )
    assert n == 0


def _ai(app, answer, **kw):
    seen_req: list[dict] = []

    def handler(request: httpx.Request) -> httpx.Response:
        if request.url.path.endswith("/models"):
            return httpx.Response(200, json={"data": [{"id": "m"}]})
        seen_req.append(json.loads(request.content))
        msg = {"role": "assistant", "content": answer}
        return httpx.Response(200, json={"choices": [{"message": msg, "finish_reason": "stop"}]})

    cfg = Settings(database_url=TEST_DB_URL, ai_base_url="http://ai.test/v1", **kw)
    app.state.ai_client = AIClient(cfg, transport=httpx.MockTransport(handler))
    return seen_req


@pytest.fixture(autouse=True)
def _reset(app):
    svc._inflight.clear()
    svc._failed.clear()
    yield
    if hasattr(app.state, "ai_client"):
        del app.state.ai_client


async def test_ai_batch_stores_estimates_and_never_blocks_list(env, app):
    reqs = _ai(app, '```json\n{"prices": {"Havregryn": 14.5, "Bogus": "x", "Kaffe": 0}}\n```')
    await add(env, name="Havregryn")
    await add(env, name="Kaffe")
    await shopping(env)
    await asyncio.gather(*svc._tasks)
    assert 1 <= len(reqs) <= 2  # POST and GET each queue their own names, one prompt per batch
    items = await shopping(env)
    assert (
        items["Havregryn"]["price_source"] == "ai" and items["Havregryn"]["estimated_price"] == 14.5
    )
    assert items["Kaffe"]["estimated_price"] is None  # zero price rejected
    assert not svc._inflight


async def test_ai_queue_dedupes_and_respects_switches(env, app):
    _ai(app, '{"prices": {}}')
    assert svc.queue_ai_estimates(app, env.household_id, ["Mel", "mel"]) is True
    assert svc.queue_ai_estimates(app, env.household_id, ["MEL"]) is False  # in flight
    await asyncio.gather(*svc._tasks)
    assert svc.queue_ai_estimates(app, env.household_id, ["Mel"]) is False  # cooling down
    # feature off
    _ai(app, '{"prices": {}}')
    app.state.ai_client.source.set({"features": {"prices": False}})
    assert svc.queue_ai_estimates(app, env.household_id, ["Salt"]) is False


async def test_ai_inactive_does_not_queue(env, app):
    app.state.ai_client = AIClient(Settings(database_url=TEST_DB_URL, ai_base_url=""))
    await add(env, name="Sukker")
    assert (await shopping(env))["Sukker"]["estimated_price"] is None
    assert not svc._tasks and not svc._inflight


async def test_ai_garbage_answer_is_swallowed(env, app):
    _ai(app, "sorry, no idea")
    await add(env, name="Peber")
    await shopping(env)
    await asyncio.gather(*svc._tasks)
    assert (await shopping(env))["Peber"]["estimated_price"] is None


async def test_list_does_not_wait_for_ai(env, app, monkeypatch):
    _ai(app, "{}")
    gate = asyncio.Event()

    async def slow(*a, **kw):
        await gate.wait()
        return 0

    monkeypatch.setattr(svc, "run_ai_estimates", slow)
    await add(env, name="Rosiner")
    items = await asyncio.wait_for(shopping(env), 5)  # returns while the AI task is pending
    assert items["Rosiner"]["estimated_price"] is None
    assert svc._inflight and svc._tasks
    gate.set()
    await asyncio.gather(*svc._tasks)


async def test_mcp_set_price_estimate_web_source(env, app):
    from .test_mcp import call, read_token

    await seen(app, "smør", Decimal("12"))
    await add(env, name="Smør")
    assert (await shopping(env))["Smør"]["price_source"] == "offers"

    res, err = await call(
        env, env.member, "set_price_estimate", {"name": "Smør", "price": 24.95, "per": "250 g"}
    )
    assert not err and res == {"name": "Smør", "stored": True, "price": 24.95, "source": "web"}
    i = (await shopping(env))["Smør"]
    assert i["price_source"] == "web" and i["estimated_price"] == 24.95 and i["price"] is None
    # later offer syncs and AI guesses must not replace a web price
    await seen(app, "smør", Decimal("5"), store="Netto")
    async with app.state.sessionmaker() as s, s.begin():
        await svc._upsert(
            s,
            env.household_id,
            [{"name_key": "smør", "product_id": None, "price": Decimal("99"), "source": "ai"}],
            protect=("verified", "web"),
        )
    assert (await shopping(env))["Smør"]["estimated_price"] == 24.95
    async with app.state.sessionmaker() as s:
        row = await s.scalar(select(ItemPrice).where(ItemPrice.name_key == "smør"))
    assert row.per == "250 g"

    # a verified price wins and is never replaced by the agent
    r = await env.client.put("/api/prices", json={"name": "Smør", "price": 21}, headers=env.member)
    assert r.status_code == 200
    res, err = await call(env, env.member, "set_price_estimate", {"name": "smør", "price": 30})
    assert not err and res["stored"] is False and res["source"] == "verified"
    assert res["price"] == 21.0
    assert (await shopping(env))["Smør"]["price_source"] == "verified"

    # validation and scope
    _, err = await call(env, env.member, "set_price_estimate", {"name": "Mel", "price": 0})
    assert err
    _, err = await call(env, env.member, "set_price_estimate", {"name": "  ", "price": 5})
    assert err
    ro = await read_token(env)
    res, err = await call(env, ro, "set_price_estimate", {"name": "Mel", "price": 10})
    assert err and "full-scope" in res["error"]


async def test_web_price_is_household_scoped(env, other_env):
    from .test_mcp import call

    await call(env, env.member, "set_price_estimate", {"name": "Kanel", "price": 15})
    await add(other_env, name="Kanel")
    r = await other_env.client.get("/api/shopping", headers=other_env.member)
    item = next(i for i in r.json() if i["name"] == "Kanel")
    assert item["price_source"] != "web"
