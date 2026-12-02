"""Sale prices on the shopping list end with their offer; then the item is priced by estimate."""

from datetime import timedelta
from decimal import Decimal

from sqlalchemy import text

from pantrynanny.models import ItemPrice
from pantrynanny.services.shopping import today_start

from .test_mcp import call
from .test_offers import lifehub, refresh  # noqa: F401


async def add(env, **body) -> dict:
    r = await env.client.post("/api/shopping", json=body, headers=env.member)
    assert r.status_code in (200, 201), r.text
    return r.json()


async def items(env) -> dict[str, dict]:
    r = await env.client.get("/api/shopping", headers=env.member)
    assert r.status_code == 200, r.text
    return {i["name"]: i for i in r.json()}


async def web_price(env, key: str, price: str) -> None:
    async with env.app.state.sessionmaker() as s, s.begin():
        s.add(
            ItemPrice(
                household_id=env.household_id, name_key=key, price=Decimal(price), source="web"
            )
        )


async def test_label_price_links_to_current_offer(env, lifehub):  # noqa: F811
    await refresh(env)  # Lidl "Kaffe" 59.95, ends in 3 days
    out = await add(env, name="Kaffe", store="Lidl", price=59.95, price_is_sale=True, quantity=2)
    assert out["price_is_sale"] and out["offer_id"] and out["offer_valid_until"]
    i = (await items(env))["Kaffe"]
    assert i["sale_ended"] is False and i["price_source"] == "offer"
    assert i["estimated_price"] is None and i["line_total"] == 119.9


async def test_label_without_offer_is_ended_and_uses_estimate(env):
    await web_price(env, "te", "24.50")
    await add(env, name="Te", store="Rema", price=20, price_is_sale=True)
    i = (await items(env))["Te"]
    # the stored price stays (the shopping bridge round-trips it) but no longer counts
    assert i["price"] == 20.0 and i["sale_ended"] is True
    assert i["estimated_price"] == 24.5 and i["price_source"] == "web" and i["line_total"] == 24.5


async def test_refresh_links_items_added_before_the_offer_arrived(env, lifehub):  # noqa: F811
    await add(env, name="Agurk", store="Netto", price=5, price_is_sale=True)
    assert (await items(env))["Agurk"]["sale_ended"] is True
    await refresh(env)  # Netto "Agurk" 5 kr, ends tomorrow
    i = (await items(env))["Agurk"]
    assert i["sale_ended"] is False and i["offer_id"] and i["price_source"] == "offer"


async def test_ended_offer_end_date(env, lifehub):  # noqa: F811
    await refresh(env)
    await add(env, name="Kaffe", store="Lidl", price=59.95, price_is_sale=True)
    async with env.app.state.sessionmaker() as s, s.begin():
        await s.execute(
            text("UPDATE shopping_items SET offer_valid_until = :d"),
            {"d": today_start()},
        )
    # an offer is valid through its last (local) day
    assert (await items(env))["Kaffe"]["sale_ended"] is False
    async with env.app.state.sessionmaker() as s, s.begin():
        await s.execute(
            text("UPDATE shopping_items SET offer_valid_until = :d"),
            {"d": today_start() - timedelta(days=1)},
        )
        # the offer is over too (else it would price the item at its store)
        await s.execute(
            text("UPDATE offers SET validity_end = :d"), {"d": today_start() - timedelta(days=1)}
        )
    i = (await items(env))["Kaffe"]
    assert i["sale_ended"] is True and i["price_source"] != "offer"


async def test_from_offer_is_sale_and_user_price_is_not(env, lifehub):  # noqa: F811
    await refresh(env)
    offers = (await env.client.get("/api/offers/browse", headers=env.member)).json()["offers"]
    kaffe = next(o for o in offers if o["product_name"] == "Kaffe")
    r = await env.client.post(
        "/api/shopping/from-offer", json={"offer_id": kaffe["id"]}, headers=env.member
    )
    item = r.json()["item"]
    assert item["price_is_sale"] is True
    # the user types their own price: no longer a sale price, unlinked from the offer
    r = await env.client.patch(
        f"/api/shopping/{item['id']}",
        json={"price": 49},
        headers={**env.member, "If-Match": str(item["version"])},
    )
    assert r.status_code == 200, r.text
    i = (await items(env))["Kaffe"]
    assert i["price_is_sale"] is False and i["offer_id"] is None
    assert i["sale_ended"] is False and i["price"] == 49.0
    # ...but the offer still runs at that store, so it prices the item
    assert i["price_source"] == "offer" and i["store_offer_price"] == 59.95

    plain = await add(env, name="Mel", price=15)
    assert plain["price_is_sale"] is False
    assert (await items(env))["Mel"]["price_source"] == "manual"


async def test_mcp_treats_ended_sale_as_unpriced(env):
    await add(env, name="Ost", store="Rema", price=20, price_is_sale=True)
    await add(env, name="Smør", store="Rema", price=15, price_is_sale=True)
    await web_price(env, "smør", "22")
    res, err = await call(env, env.member, "get_shopping_list", {"needs_price": True})
    assert not err
    got = {i["name"]: i for i in res["items"]}
    assert got["Ost"] == {"name": "Ost", "quantity": 1, "sale_ended": True} or (
        got["Ost"].get("sale_ended") is True and "price" not in got["Ost"]
    )
    assert "Smør" not in got  # ended, but already has a web estimate
    res, _ = await call(env, env.member, "get_shopping_list")
    smor = next(i for i in res["items"] if i["name"] == "Smør")
    assert smor["price"] == 22 and smor["price_source"] == "web" and smor["sale_ended"] is True


async def test_set_price_gives_way_to_offer_at_its_store(env, lifehub):  # noqa: F811
    await refresh(env)  # Lidl "Kaffe" 59.95, ends in 3 days
    await add(env, name="Kaffe", store="Lidl", price=70, quantity=2)
    await add(env, name="Kaffe", store="Netto", price=65)
    rows = (await env.client.get("/api/shopping", headers=env.member)).json()
    lidl = next(i for i in rows if i["store"] == "Lidl")
    netto = next(i for i in rows if i["store"] == "Netto")
    # the set price stays; the offer prices the line while it runs
    assert lidl["price"] == 70.0 and lidl["store_offer_price"] == 59.95
    assert lidl["store_offer_id"] and lidl["store_offer_until"]
    assert lidl["price_source"] == "offer" and lidl["line_total"] == 119.9
    # no such offer at that store: the set price stands
    assert netto["store_offer_price"] is None and netto["price_source"] == "manual"
    assert netto["line_total"] == 65.0
