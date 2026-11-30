"""Server-side cache for "what can we make" (GET /api/recipes/suggest and GET /api/recipes)."""

import os
import random
import time
from datetime import date
from decimal import Decimal

import pytest
from pydantic import TypeAdapter
from sqlalchemy import text

from pantrynanny.models import Product, Recipe, RecipeIngredient, StockBatch
from pantrynanny.routers.recipes import _rows
from pantrynanny.schemas.recipes import RecipeBrief, RecipeSummary
from pantrynanny.services import recipes as svc
from pantrynanny.services import suggest_cache

# fmt: off
FOODS = [
    "mælk", "letmælk", "smør", "æg", "hvedemel", "sukker", "salt", "peber", "hvidløg", "løg",
    "rødløg", "gulerødder", "kartofler", "tomater", "hakkede tomater", "tomatpuré", "pasta",
    "spaghetti", "ris", "jasminris", "basmatiris", "kyllingebryst", "hakket oksekød",
    "hakket svinekød", "bacon", "laks", "rejer", "tun", "parmesan", "mozzarella", "feta",
    "revet ost", "fløde", "piskefløde", "creme fraiche", "yoghurt", "skyr", "citron", "lime",
    "ingefær", "chili", "koriander", "persille", "basilikum", "timian", "rosmarin", "oregano",
    "spidskommen", "paprika", "karry", "kanel", "vaniljesukker", "bagepulver", "gær", "honning",
    "sojasauce", "fiskesauce", "sesamolie", "olivenolie", "rapsolie", "eddike", "balsamico",
    "sennep", "ketchup", "mayonnaise", "kokosmælk", "kikærter", "kidneybønner", "linser",
    "spinat", "broccoli", "blomkål", "squash", "aubergine", "peberfrugt", "agurk", "salat",
    "champignon", "majs", "ærter", "porrer", "selleri", "æbler", "bananer", "appelsin",
    "jordbær", "blåbær", "havregryn", "mandler", "valnødder", "rosiner", "chokolade", "kakao",
    "flormelis", "rugbrød", "toastbrød", "tortilla", "nudler", "bouillon", "hønsebouillon",
    "grøntsagsbouillon", "hvidvin", "rødvin", "vand", "olive oil", "garlic cloves", "onion",
    "carrots", "potatoes", "chicken thighs", "ground beef", "heavy cream", "butter", "flour",
    "brown sugar", "eggs", "milk", "lemon juice", "fresh ginger", "green onions", "red pepper",
    "black beans", "coconut milk", "soy sauce", "rice vinegar", "sesame seeds", "cheddar",
]
BRANDS = ["Arla", "Lurpak", "Salling", "Coop", "Lidl", "Rema", "Øko", "", "", ""]
# fmt: on


async def _seed(app, household_id, location_id, *, recipes=500, lines=10, products=300):
    rnd = random.Random(7)
    async with app.state.sessionmaker() as s, s.begin():
        prods = []
        for i in range(products):
            name = f"{rnd.choice(BRANDS)} {rnd.choice(FOODS).capitalize()} {i % 7 or ''}".strip()
            p = Product(household_id=household_id, name=name, stock_unit="pcs")
            prods.append(p)
        s.add_all(prods)
        await s.flush()
        for p in prods:
            if rnd.random() < 0.7:
                s.add(
                    StockBatch(
                        household_id=household_id,
                        product_id=p.id,
                        location_id=location_id,
                        quantity=Decimal(rnd.randint(1, 5)),
                    )
                )
        for i in range(recipes):
            s.add(
                Recipe(
                    household_id=household_id,
                    title=f"Ret {i:04d} med {rnd.choice(FOODS)}",
                    servings=4,
                    prep_min=rnd.choice([None, 10, 20]),
                    cook_min=rnd.choice([None, 15, 30, 60]),
                    instructions=["Bland det hele.", "Bag i ovnen."],
                    tags=rnd.sample(["hverdag", "fest", "vegetar", "hurtig", "kylling"], 2),
                    categories=rnd.sample(["aftensmad", "frokost", "dessert"], 1),
                    ingredients=[
                        RecipeIngredient(
                            position=n,
                            raw=f"{n + 1} dl {name}",
                            name=name,
                            quantity=Decimal(n + 1),
                            unit="dl",
                        )
                        for n, name in enumerate(rnd.sample(FOODS, lines))
                    ],
                )
            )


@pytest.fixture(autouse=True)
def _fresh_cache():
    suggest_cache.CACHE.clear()
    yield
    suggest_cache.CACHE.clear()


@pytest.fixture
def counted(monkeypatch):
    """How many recipe availabilities were computed (a cache miss computes one per recipe)."""
    calls = {"n": 0}
    real = svc.availability

    def wrapped(*a, **kw):
        calls["n"] += 1
        return real(*a, **kw)

    monkeypatch.setattr(svc, "availability", wrapped)
    return calls


async def _stock(env, name, qty):
    p = await env.product(name)
    if qty:
        await env.ops(env.op("add", product_id=p["id"], quantity=qty))
    return p


OMELET = {
    "title": "Omelet",
    "servings": 2,
    "tags": ["hurtig"],
    "categories": ["frokost"],
    "course": "lunch",
    "ingredients": [{"raw": "3 æg"}, {"raw": "1 dl mælk"}, {"raw": "salt"}],
}
SOUP = {
    "title": "Spinatsuppe",
    "servings": 4,
    "tags": ["vegetar"],
    "categories": ["aftensmad"],
    "course": "dinner",
    "ingredients": [{"raw": "500 g spinat"}, {"raw": "1 løg"}, {"raw": "2 dl fløde"}],
}


async def _recipe(env, body):
    r = await env.client.post("/api/recipes", json=body, headers=env.member)
    assert r.status_code == 201, r.text
    return r.json()


async def _suggest(env, **params):
    r = await env.client.get("/api/recipes/suggest", params=params, headers=env.member)
    assert r.status_code == 200, r.text
    return r


async def test_second_call_is_served_from_cache(env, counted):
    await _stock(env, "Æg", 6)
    await _recipe(env, OMELET)
    await _recipe(env, SOUP)
    first = await _suggest(env, show_all="true")
    assert counted["n"] == 2
    second = await _suggest(env, show_all="true")
    assert counted["n"] == 2  # nothing recomputed
    assert second.json() == first.json()
    assert [x["recipe"]["title"] for x in first.json()] == ["Omelet", "Spinatsuppe"]
    # other filters, include and the plain list reuse the same entry
    await _suggest(env, include="summary", q="omel", max_missing="0")
    await env.client.get("/api/recipes", headers=env.member)
    assert counted["n"] == 2
    assert suggest_cache.CACHE.misses == 1 and suggest_cache.CACHE.hits == 3
    # a different servings count is its own entry
    await _suggest(env, servings="8")
    assert counted["n"] == 4


async def test_stock_and_recipe_changes_invalidate(env, counted):
    eggs = await _stock(env, "Æg", 0)
    await _stock(env, "Mælk", 1)
    omelet = await _recipe(env, OMELET)
    row = (await _suggest(env, show_all="true")).json()[0]["availability"]
    assert (row["have"], row["missing"]) == (1, 1)

    await env.ops(env.op("add", product_id=eggs["id"], quantity=6))  # stock changes
    row = (await _suggest(env, show_all="true")).json()[0]["availability"]
    assert (row["have"], row["missing"]) == (2, 0)

    body = {
        **OMELET,
        "title": "Omelet med ost",
        "ingredients": [*OMELET["ingredients"], {"raw": "ost"}],
    }
    r = await env.client.put(f"/api/recipes/{omelet['id']}", json=body, headers=env.member)
    assert r.status_code == 200, r.text
    rows = (await _suggest(env, show_all="true")).json()
    assert rows[0]["recipe"]["title"] == "Omelet med ost"
    assert rows[0]["availability"]["missing"] == 1  # the cheese
    assert counted["n"] == 3  # one recompute per change, nothing more

    await env.client.delete(f"/api/recipes/{omelet['id']}", headers=env.member)
    assert (await _suggest(env, show_all="true")).json() == []


async def test_fingerprint_covers_every_input(env, app):
    """Any write to a table the matching reads changes the fingerprint."""
    hid = env.household_id
    p = await _stock(env, "Æg", 1)
    await _recipe(env, OMELET)

    async def fp():
        async with app.state.sessionmaker() as s:
            return await suggest_cache.fingerprint(s, hid)

    writes = [
        "UPDATE recipes SET title = title || '!' WHERE household_id = :h",
        "UPDATE recipe_ingredients SET name = name || 'x' WHERE recipe_id IN "
        "(SELECT id FROM recipes WHERE household_id = :h)",
        "UPDATE products SET name = 'Hønseæg' WHERE household_id = :h",
        "INSERT INTO product_aliases (household_id, product_id, alias) "
        f"VALUES (:h, '{p['id']}', 'eggs')",
        "UPDATE stock_batches SET quantity = quantity + 1 WHERE household_id = :h",
        "INSERT INTO ingredient_substitutes (household_id, ingredient, product_id) "
        f"VALUES (:h, 'mælk', '{p['id']}')",
        "UPDATE household_settings SET staples = ARRAY['salt'] WHERE household_id = :h",
        "DELETE FROM product_aliases WHERE household_id = :h",
    ]
    seen = {await fp()}
    assert await fp() in seen  # stable while nothing changes
    for sql in writes:
        async with app.state.sessionmaker() as s, s.begin():
            await s.execute(text(sql), {"h": hid})
        now = await fp()
        assert now not in seen, sql
        seen.add(now)


async def test_filters_rank_and_include_match_uncached(env, app):
    """Cached rows filtered after the cache give what the uncached code computed."""
    await _seed(app, env.household_id, next(iter(env.locations.values())), recipes=60, products=80)
    cases = [
        {"show_all": "true"},
        {},
        {"max_missing": "3", "limit": "7"},
        {"q": "MED æg", "show_all": "true"},
        {"tag": ["hverdag", "fest"], "show_all": "true", "include": "summary"},
        {"category": ["frokost", "dessert"], "max_missing": "4"},
        {"exclude_course": "dessert", "min_ingredients": "9", "show_all": "true"},
        {"max_minutes": "30", "servings": "2", "show_all": "true"},
    ]
    for params in cases:
        got = (await _suggest(env, **params)).json()
        assert got == await _reference(app, env.household_id, params), params
    r = await env.client.get(
        "/api/recipes", params={"q": "ret 00", "include": "summary"}, headers=env.member
    )
    async with app.state.sessionmaker() as s:
        recipes = await svc.list_recipes(s, env.household_id, "ret 00")
        products = await svc.pantry(s, env.household_id)
        pairs = [(x, svc.availability(x, products, today=date.today())) for x in recipes]
    assert r.json() == TypeAdapter(list[RecipeBrief]).dump_python(
        _rows(pairs, "summary"), mode="json"
    )
    assert suggest_cache.CACHE.misses == 2  # default servings (shared with the list), servings=2


async def _reference(app, hid, params):
    """The pre-cache implementation of /recipes/suggest."""
    as_list = lambda k: [params[k]] if isinstance(params.get(k), str) else params.get(k)  # noqa: E731
    servings = int(params["servings"]) if "servings" in params else None
    async with app.state.sessionmaker() as s:
        recipes = await svc.list_recipes(
            s, hid, params.get("q"), tags=as_list("tag"), categories=as_list("category")
        )
        recipes = svc.filter_course(recipes, as_list("course"), as_list("exclude_course"))
        products = await svc.pantry(s, hid)
        pairs = [
            (r, svc.availability(r, products, servings=servings, today=date.today()))
            for r in recipes
        ]
        ranked = svc.rank(
            pairs,
            max_minutes=int(params["max_minutes"]) if "max_minutes" in params else None,
            max_missing=None
            if params.get("show_all") == "true"
            else int(params.get("max_missing", 1)),
            min_ingredients=int(params["min_ingredients"]) if "min_ingredients" in params else None,
        )
        if "limit" in params:
            ranked = ranked[: int(params["limit"])]
        include = params.get("include", "full")
        model = RecipeBrief if include == "summary" else RecipeSummary
        return TypeAdapter(list[model]).dump_python(_rows(ranked, include), mode="json")


async def test_etag_and_304(env, counted):
    eggs = await _stock(env, "Æg", 1)
    await _recipe(env, OMELET)
    r = await _suggest(env, show_all="true")
    tag = r.headers["etag"]
    assert r.headers["cache-control"] == "private, no-cache"
    again = await env.client.get(
        "/api/recipes/suggest",
        params={"show_all": "true"},
        headers={**env.member, "If-None-Match": tag},
    )
    assert again.status_code == 304 and again.content == b""
    assert again.headers["etag"] == tag
    weak = await env.client.get(
        "/api/recipes/suggest",
        params={"show_all": "true"},
        headers={**env.member, "If-None-Match": f'"other", W/{tag}'},
    )
    assert weak.status_code == 304
    assert (await _suggest(env)).headers["etag"] != tag  # other parameters, other tag
    lst = await env.client.get("/api/recipes", headers={**env.member, "If-None-Match": tag})
    assert lst.status_code == 200 and lst.headers["etag"] != tag

    await env.ops(env.op("add", product_id=eggs["id"], quantity=2))
    changed = await env.client.get(
        "/api/recipes/suggest",
        params={"show_all": "true"},
        headers={**env.member, "If-None-Match": tag},
    )
    assert changed.status_code == 200 and changed.headers["etag"] != tag


async def test_households_do_not_share(env, other_env):
    await _recipe(env, OMELET)
    assert len((await _suggest(env, show_all="true")).json()) == 1
    r = await other_env.client.get("/api/recipes/suggest?show_all=true", headers=other_env.member)
    assert r.json() == []


async def test_concurrent_misses_build_once(env, counted):
    import asyncio

    await _stock(env, "Æg", 1)
    await _recipe(env, OMELET)
    await _recipe(env, SOUP)
    rs = await asyncio.gather(*(_suggest(env, show_all="true") for _ in range(5)))
    assert len({r.content for r in rs}) == 1
    assert suggest_cache.CACHE.misses == 1 and counted["n"] == 2


async def test_lru_is_bounded_and_drops_stale_states():
    import uuid

    cache = suggest_cache.SuggestCache(max_entries=2)
    today = date.today()
    h1, h2, h3 = uuid.uuid4(), uuid.uuid4(), uuid.uuid4()

    async def build():
        return suggest_cache.Entry([])

    await cache.get((h1, "a", None, today, 3), build)
    await cache.get((h1, "a", 4, today, 3), build)
    assert len(cache._entries) == 2
    await cache.get((h1, "b", None, today, 3), build)  # h1 changed: its old entries go
    assert list(cache._entries) == [(h1, "b", None, today, 3)]
    await cache.get((h2, "a", None, today, 3), build)
    await cache.get((h3, "a", None, today, 3), build)  # over the bound: least recent goes
    assert [k[0] for k in cache._entries] == [h2, h3]


@pytest.mark.skipif(not os.environ.get("PN_BENCH"), reason="benchmark: set PN_BENCH=1")
async def test_benchmark(env, app):
    """Timings on a realistic household (500 recipes x 10 lines, 300 products); print only.
    Run: PN_BENCH=1 uv run pytest tests/test_suggest_cache.py -k benchmark -s"""
    await _seed(app, env.household_id, next(iter(env.locations.values())))
    hid = env.household_id

    async def best(fn, n=3):
        times = []
        for _ in range(n):
            t = time.perf_counter()
            out = await fn()
            times.append(time.perf_counter() - t)
        return out, f"{min(times) * 1000:.0f} ms"

    async with app.state.sessionmaker() as s:
        recipes, t_list = await best(lambda: svc.list_recipes(s, hid))
        products, t_pantry = await best(lambda: svc.pantry(s, hid))

        async def avail():
            p = await svc.pantry(s, hid)  # a fresh pantry: its match memo starts empty
            return [(r, svc.availability(r, p, today=date.today())) for r in recipes]

        pairs, t_avail = await best(avail)

        async def sync(f):
            return f()

        ranked, t_rank = await best(lambda: sync(lambda: svc.rank(pairs)))
        full, t_full = await best(lambda: sync(lambda: _rows(ranked, "full")))
        _, t_brief = await best(lambda: sync(lambda: _rows(ranked, "summary")))
        _, t_dump = await best(
            lambda: sync(lambda: TypeAdapter(list[RecipeSummary]).dump_json(full))
        )
        _, t_fp = await best(lambda: suggest_cache.fingerprint(s, hid))
    print(
        f"\nlist_recipes {t_list}, pantry {t_pantry}, availability (incl. pantry) {t_avail}, "
        f"rank {t_rank}, rows full {t_full}, rows brief {t_brief}, json full {t_dump}, "
        f"fingerprint {t_fp}"
    )

    async def get(params, headers=None):
        r = await env.client.get(
            "/api/recipes/suggest", params=params, headers={**env.member, **(headers or {})}
        )
        assert r.status_code in (200, 304)
        return r

    for label, params in [
        ("full show_all", {"show_all": "true"}),
        ("summary show_all", {"show_all": "true", "include": "summary"}),
        ("default", {}),
    ]:

        async def miss(params=params):
            suggest_cache.CACHE.clear()
            return await get(params)

        r, t_miss = await best(miss)
        _, t_hit = await best(lambda params=params: get(params))
        _, t_304 = await best(
            lambda params=params, r=r: get(params, {"If-None-Match": r.headers["etag"]})
        )
        print(f"http {label}: miss {t_miss}, hit {t_hit}, 304 {t_304}, {len(r.content)} bytes")
