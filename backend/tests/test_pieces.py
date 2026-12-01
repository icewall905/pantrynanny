import uuid


async def patch_product(env, p, params=None, **body):
    r = await env.client.patch(
        f"/api/products/{p['id']}",
        params=params,
        json=body,
        headers={**env.member, "If-Match": str(p["version"])},
    )
    assert r.status_code == 200, r.text
    return r.json()


async def test_packs_multiply_pieces_per_package(env):
    p = await env.product("Kiwi", pieces_per_package=5)
    assert p["pieces_per_package"] == 5
    (res,) = await env.ops(env.op("add", quantity=None, packs=2, product_id=p["id"]))
    assert res["status"] == "applied" and res["total_quantity"] == 10


async def test_packs_without_pieces_is_one_each(env):
    p = await env.product("Mælk")
    (res,) = await env.ops(env.op("add", quantity=None, packs=3, product_id=p["id"]))
    assert res["total_quantity"] == 3


async def test_explicit_quantity_wins_over_packs(env):
    p = await env.product("Kiwi", pieces_per_package=5)
    (res,) = await env.ops(env.op("add", quantity=2, packs=4, product_id=p["id"]))
    assert res["total_quantity"] == 2


async def test_packs_idempotent_and_validated(env):
    p = await env.product("Kiwi", pieces_per_package=5)
    op = env.op("add", quantity=None, packs=1, product_id=p["id"])
    await env.ops(op)
    (dup,) = await env.ops(op)
    assert dup["status"] == "duplicate" and await env.total(p["id"]) == 5
    (bad,) = await env.ops(env.op("add", quantity=None, packs=0, product_id=p["id"]))
    assert bad["status"] == "rejected" and bad["error_code"] == "invalid_quantity"
    (none,) = await env.ops(env.op("add", quantity=None, product_id=p["id"]))
    assert none["status"] == "rejected"


async def test_pieces_patch_locks_field_and_rejects_nonpositive(env):
    p = await env.product("Kiwi")
    q = await patch_product(env, p, pieces_per_package=5)
    assert q["pieces_per_package"] == 5 and "pieces_per_package" in q["locked_fields"]
    r = await env.client.patch(
        f"/api/products/{p['id']}",
        json={"pieces_per_package": 0},
        headers={**env.member, "If-Match": str(q["version"])},
    )
    assert r.status_code == 422


async def test_convert_stock_adjusts_and_undo_restores(env):
    p = await env.product("Kiwi")
    await env.ops(env.op("add", quantity=2, product_id=p["id"]))
    await env.ops(
        env.op("add", quantity=1, product_id=p["id"], location_id=env.locations["Fryser"])
    )
    p = (await env.client.get(f"/api/products/{p['id']}", headers=env.member)).json()
    # without convert_stock stock is untouched
    q = await patch_product(env, p, pieces_per_package=5)
    assert await env.total(p["id"]) == 3
    q = await patch_product(env, q, {"convert_stock": "true"}, pieces_per_package=10)
    assert await env.total(p["id"]) == 6  # every batch scaled by new/old = 2
    r = await env.client.get(f"/api/inventory/{p['id']}", headers=env.member)
    txns = [t for t in r.json()["transactions"] if t["type"] == "adjust"]
    assert len(txns) == 1
    r = await env.client.post(
        f"/api/transactions/{txns[0]['id']}/undo",
        json={"client_op_id": str(uuid.uuid4())},
        headers=env.member,
    )
    assert r.status_code == 200 and r.json()["total_quantity"] == 3


async def test_convert_stock_from_none_treated_as_one(env):
    p = await env.product("Kiwi")
    await env.ops(env.op("add", quantity=2, product_id=p["id"]))
    p = (await env.client.get(f"/api/products/{p['id']}", headers=env.member)).json()
    await patch_product(env, p, {"convert_stock": "true"}, pieces_per_package=5)
    assert await env.total(p["id"]) == 10


async def _set_order(env, kind, ids_to_order):
    for id_, n in ids_to_order.items():
        r = await env.client.patch(f"/api/{kind}/{id_}", json={"sort_order": n}, headers=env.admin)
        assert r.status_code == 200, r.text


async def _names(env, sort):
    r = await env.client.get("/api/inventory", params={"sort": sort}, headers=env.member)
    assert r.status_code == 200, r.text
    return r.json()


async def test_sort_storage_spices_last(env):
    L, C = env.locations, env.categories
    await _set_order(env, "locations", {L["Spisekammer"]: 1, L["Køleskab"]: 2, L["Fryser"]: 3})
    a = await env.product("Zebra-ost", default_location_id=L["Køleskab"])
    b = await env.product("Ris", default_location_id=L["Spisekammer"])
    c = await env.product("Ærter", default_location_id=L["Fryser"])
    d = await env.product("Anis", category_id=C["Krydderier"], default_location_id=L["Spisekammer"])
    e_ = await env.product("Brød", default_location_id=L["Køleskab"])
    # Ærter: most stock in the freezer despite fridge default
    await env.ops(
        env.op("add", quantity=1, product_id=c["id"], location_id=L["Fryser"]),
        env.op("add", quantity=1, product_id=a["id"]),
        env.op("add", quantity=1, product_id=b["id"], location_id=L["Spisekammer"]),
        env.op("add", quantity=1, product_id=d["id"], location_id=L["Spisekammer"]),
        env.op("add", quantity=1, product_id=e_["id"]),
    )
    items = await _names(env, "storage")
    assert [i["product"]["name"] for i in items] == ["Ris", "Brød", "Zebra-ost", "Ærter", "Anis"]
    assert [i["group_last"] for i in items] == [False] * 4 + [True]
    assert items[0]["location_id"] == L["Spisekammer"]
    assert items[3]["location_id"] == L["Fryser"]


async def test_sort_storage_primary_location_is_where_most_stock_is(env):
    L = env.locations
    await _set_order(env, "locations", {L["Spisekammer"]: 1, L["Køleskab"]: 2})
    p = await env.product("Mel", default_location_id=L["Køleskab"])
    await env.ops(
        env.op("add", quantity=1, product_id=p["id"], location_id=L["Køleskab"]),
        env.op("add", quantity=5, product_id=p["id"], location_id=L["Spisekammer"]),
    )
    (item,) = await _names(env, "storage")
    assert item["location_id"] == L["Spisekammer"]


async def test_sort_category(env):
    C = env.categories
    await _set_order(env, "categories", {C["Kolonial"]: 1, C["Mejeri"]: 2})
    x = await env.product("Mælk", category_id=C["Mejeri"])
    y = await env.product("Pasta", category_id=C["Kolonial"])
    z = await env.product("Ukendt")
    w = await env.product("Ris", category_id=C["Kolonial"])
    for pr in (x, y, z, w):
        await env.ops(env.op("add", product_id=pr["id"]))
    items = await _names(env, "category")
    assert [i["product"]["name"] for i in items][:3] == ["Pasta", "Ris", "Mælk"]
    assert items[-1]["product"]["name"] == "Ukendt"


async def test_existing_sorts_still_work(env):
    p = await env.product("B")
    await env.ops(env.op("add", product_id=p["id"]))
    for s in ("name", "quantity", "expiry", "updated"):
        assert len(await _names(env, s)) == 1
