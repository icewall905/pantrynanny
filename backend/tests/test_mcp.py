import json

from tests.conftest import PASSWORD

URL = "/api/mcp"


def rpc(method: str, params: dict | None = None, rid: int = 1) -> dict:
    return {"jsonrpc": "2.0", "id": rid, "method": method, "params": params or {}}


async def call(env, headers, name: str, arguments: dict | None = None) -> tuple[dict, bool]:
    r = await env.client.post(
        URL, json=rpc("tools/call", {"name": name, "arguments": arguments or {}}), headers=headers
    )
    assert r.status_code == 200, r.text
    res = r.json()["result"]
    text = res["content"][0]["text"]
    if res["isError"]:
        return {"error": text}, True
    body = text.split("\n", 1)[1].rsplit("\n", 1)[0]  # strip untrusted-data delimiters
    return json.loads(body), False


async def recipe(env, title: str, tags: list[str] | None = None) -> str:
    r = await env.client.post(
        "/api/recipes",
        json={"title": title, "tags": tags or [], "ingredients": [{"raw": "200 g kylling"}]},
        headers=env.member,
    )
    assert r.status_code == 201, r.text
    return r.json()["id"]


async def read_token(env) -> dict:
    r = await env.client.post(
        "/api/auth/token",
        json={
            "username": "member",
            "password": PASSWORD,
            "device_name": "agent",
            "scope": "read",
        },
    )
    assert r.status_code == 200, r.text
    return {"Authorization": f"Bearer {r.json()['token']}"}


async def test_initialize_and_list(env):
    r = await env.client.post(
        URL, json=rpc("initialize", {"protocolVersion": "2025-03-26"}), headers=env.member
    )
    assert r.status_code == 200
    res = r.json()["result"]
    assert res["protocolVersion"] == "2025-03-26"
    assert res["serverInfo"]["name"] == "pantrynanny"

    r = await env.client.post(
        URL, json={"jsonrpc": "2.0", "method": "notifications/initialized"}, headers=env.member
    )
    assert r.status_code == 202

    r = await env.client.post(URL, json=rpc("tools/list"), headers=env.member)
    names = {t["name"] for t in r.json()["result"]["tools"]}
    assert {"list_recipes", "get_recipe", "set_recipe_tags", "get_meal_plan"} <= names
    assert not any(n.startswith("propose_") for n in names)

    r = await env.client.post(URL, json=rpc("nope"), headers=env.member)
    assert r.json()["error"]["code"] == -32601
    r = await env.client.post(URL, content=b"{bad", headers=env.member)
    assert r.json()["error"]["code"] == -32700


async def test_auth_required(env, client):
    r = await client.post(URL, json=rpc("ping"))
    assert r.status_code == 401
    r = await client.post(
        "/api/auth/login", json={"username": "member", "password": PASSWORD, "remember": False}
    )
    assert r.status_code == 200, r.text
    r = await client.post(URL, json=rpc("ping"), headers={"X-PN-CSRF": "1"})
    assert r.status_code == 403  # cookie sessions are not allowed
    client.cookies.clear()


async def test_recipes_and_tags(env, other_env):
    a = await recipe(env, "Alpha kylling", ["Aftensmad"])
    b = await recipe(env, "Beta salat")
    foreign = await recipe(other_env, "Fremmed")

    page, err = await call(env, env.member, "list_recipes", {"limit": 1})
    assert not err and page["total"] == 2 and page["items"][0]["id"] == a

    full, err = await call(env, env.member, "get_recipe", {"recipe_id": a})
    assert not err and full["ingredients"][0]["name"] and full["servings"] == 4

    _, err = await call(env, env.member, "get_recipe", {"recipe_id": foreign})
    assert err

    res, err = await call(
        env, env.member, "set_recipe_tags", {"recipe_id": a, "add": ["high-protein"]}
    )
    assert not err and res["tags"] == ["Aftensmad", "high-protein"]
    r = await env.client.get(f"/api/recipes/{a}", headers=env.member)
    assert r.json()["version"] == 2 and "high-protein" in r.json()["tags"]

    # idempotent, case-insensitive
    res, _ = await call(
        env, env.member, "set_recipe_tags", {"recipe_id": a, "add": ["HIGH-PROTEIN"]}
    )
    assert res["tags"] == ["Aftensmad", "high-protein"]

    page, _ = await call(env, env.member, "list_recipes", {"without_tag": "high-protein"})
    assert [i["id"] for i in page["items"]] == [b]
    page, _ = await call(env, env.member, "list_recipes", {"tag": "High-Protein"})
    assert [i["id"] for i in page["items"]] == [a]

    tags, _ = await call(env, env.member, "list_recipe_tags")
    assert {"tag": "high-protein", "count": 1} in tags["items"]

    res, _ = await call(
        env, env.member, "set_recipe_tags", {"recipe_id": a, "remove": ["aftensmad"]}
    )
    assert res["tags"] == ["high-protein"]

    _, err = await call(env, env.member, "set_recipe_tags", {"recipe_id": "not-a-uuid"})
    assert err


async def test_read_token_cannot_write(env):
    rid = await recipe(env, "Gamma")
    ro = await read_token(env)
    page, err = await call(env, ro, "list_recipes")
    assert not err and page["total"] == 1
    res, err = await call(env, ro, "set_recipe_tags", {"recipe_id": rid, "add": ["x"]})
    assert err and "full-scope" in res["error"]
    r = await env.client.get(f"/api/recipes/{rid}", headers=env.member)
    assert r.json()["tags"] == [] and r.json()["version"] == 1
    # the exemption is only for MCP: other POSTs stay blocked
    r = await env.client.post("/api/shopping", json={"name": "x"}, headers=ro)
    assert r.status_code == 403


async def test_assistant_tools(env):
    res, err = await call(env, env.member, "get_shopping_list")
    assert not err and "items" in res


async def test_list_inventory_compact_paged(env):
    milk = await env.product("Mælk", category_id=env.categories["Mejeri"])
    rice = await env.product("Ris", category_id=env.categories["Kolonial"])
    loose = await env.product("Løs ting")
    for p in (milk, rice, loose):
        await env.ops(env.op("add", quantity=2, product_id=p["id"]))

    page, err = await call(env, env.member, "list_inventory", {"limit": 2})
    assert not err and page["total"] == 3 and page["returned"] == 2 and page["next_offset"] == 2
    assert {"name", "quantity", "unit", "locations"} <= set(page["items"][0])
    page, _ = await call(env, env.member, "list_inventory", {"offset": 2})
    assert page["returned"] == 1 and page["next_offset"] is None

    page, _ = await call(env, env.member, "list_inventory", {"category": "kolonial"})
    assert [i["name"] for i in page["items"]] == ["Ris"]
    page, _ = await call(env, env.member, "list_inventory", {"category": "none"})
    assert [i["name"] for i in page["items"]] == ["Løs ting"]
    res, err = await call(env, env.member, "list_inventory", {"category": "nope"})
    assert err and "Valid:" in res["error"] and "Kolonial" in res["error"]

    names, err = await call(env, env.member, "list_categories_and_locations")
    assert not err and "Mejeri" in names["categories"] and names["locations"]


async def test_rest_inventory_paging(env):
    for n in ("A", "B", "C"):
        p = await env.product(n)
        await env.ops(env.op("add", product_id=p["id"]))
    r = await env.client.get("/api/inventory", params={"limit": 2, "offset": 1}, headers=env.member)
    assert r.status_code == 200 and r.headers["X-Total-Count"] == "3"
    assert [i["product"]["name"] for i in r.json()] == ["B", "C"]
    r = await env.client.get("/api/inventory", headers=env.member)
    assert len(r.json()) == 3


async def test_list_inventory_never_cuts_json(env, monkeypatch):
    from pantrynanny import mcp_tools

    monkeypatch.setattr(mcp_tools, "MAX_RECIPE_CHARS", 900)
    for n in range(8):
        p = await env.product(f"Produkt med et ret langt navn nummer {n}")
        await env.ops(env.op("add", product_id=p["id"]))
    page, err = await call(env, env.member, "list_inventory", {"limit": 8})
    assert not err and 1 <= page["returned"] < 8
    assert page["next_offset"] == page["returned"]


async def test_shopping_list_paged_and_needs_price(env, app):
    from decimal import Decimal

    from pantrynanny.models import ItemPrice

    for i in range(45):
        r = await env.client.post(
            "/api/shopping", json={"name": f"Vare {i:02d}"}, headers=env.member
        )
        assert r.status_code in (200, 201), r.text
    await env.client.post("/api/shopping", json={"name": "Mælk", "price": 12}, headers=env.member)
    await env.client.post("/api/shopping", json={"name": "Ost"}, headers=env.member)
    await env.client.post("/api/shopping", json={"name": "Te"}, headers=env.member)
    async with app.state.sessionmaker() as s, s.begin():
        s.add(
            ItemPrice(
                household_id=env.household_id, name_key="ost", price=Decimal("30"), source="web"
            )
        )
        s.add(
            ItemPrice(
                household_id=env.household_id, name_key="te", price=Decimal("20"), source="ai"
            )
        )

    res, err = await call(env, env.member, "get_shopping_list")
    assert not err and res["count"] == 48 and len(res["items"]) == 40
    assert res["next_offset"] == 40 and res["truncated"] is True
    names = [i["name"] for i in res["items"]]
    res, err = await call(env, env.member, "get_shopping_list", {"offset": 40})
    assert not err and len(res["items"]) == 8 and "next_offset" not in res
    names += [i["name"] for i in res["items"]]
    assert len(set(names)) == 48

    res, err = await call(env, env.member, "get_shopping_list", {"needs_price": True, "limit": 100})
    got = {i["name"]: i for i in res["items"]}
    assert res["count"] == 46 and "next_offset" not in res
    assert "Mælk" not in got and "Ost" not in got  # real price / web price
    assert got["Te"]["price_source"] == "ai" and "price_source" not in got["Vare 00"]

    _, err = await call(env, env.member, "get_shopping_list", {"limit": 0})
    assert err


async def test_shopping_list_size_cap_keeps_paging_exact(env):
    for i in range(60):
        name = f"Vare {i:02d} " + "meget langt navn " * 5
        r = await env.client.post("/api/shopping", json={"name": name}, headers=env.member)
        assert r.status_code in (200, 201), r.text
    seen, offset, pages = [], 0, 0
    while offset is not None:
        res, err = await call(
            env, env.member, "get_shopping_list", {"offset": offset, "limit": 100}
        )
        assert not err and res["items"]
        seen += [i["name"] for i in res["items"]]
        offset, pages = res.get("next_offset"), pages + 1
    assert pages > 1  # the 6000-char cap cut the first page short
    assert len(seen) == len(set(seen)) == 60


async def test_shopping_list_offset_past_end_and_filtered_paging(env):
    for i in range(5):
        await env.client.post("/api/shopping", json={"name": f"V{i}"}, headers=env.member)
    res, err = await call(env, env.member, "get_shopping_list", {"offset": 50})
    assert not err and res["items"] == [] and res["count"] == 5 and "next_offset" not in res
    res, _ = await call(env, env.member, "get_shopping_list", {"needs_price": True, "limit": 2})
    assert res["count"] == 5 and len(res["items"]) == 2 and res["next_offset"] == 2
