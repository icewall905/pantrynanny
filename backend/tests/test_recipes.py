"""Recipes: parsing, pantry matching, safe URL import, what-can-we-cook, shopping and meal plan."""

import io
from datetime import date, timedelta
from decimal import Decimal

import httpx
import pytest
from PIL import Image

from pantrynanny.errors import AppError
from pantrynanny.recipes.fetch import fetch_image, fetch_page
from pantrynanny.recipes.jsonld import extract, minutes
from pantrynanny.recipes.match import (
    Pantry,
    ProductCandidate,
    best_match,
    needed_in_stock_units,
)
from pantrynanny.recipes.parse import parse_line


@pytest.mark.parametrize(
    "line,name,qty,unit,note,optional",
    [
        ("2 dl mælk", "mælk", "2", "dl", None, False),
        ("1 1/2 cups flour, sifted", "flour", "1.5", "cup", "sifted", False),
        ("½ tsk salt", "salt", "0.5", "tsp", None, False),
        ("2-3 fed hvidløg (presset)", "hvidløg", "3", "clove", "presset", False),
        ("400 g hakket oksekød", "hakket oksekød", "400", "g", None, False),
        ("evt. 1 spsk honning", "honning", "1", "tbsp", None, True),
        ("3 æg", "æg", "3", None, None, False),
        ("Salt og peber", "Salt og peber", None, None, None, False),
        ("1,5 l vand", "vand", "1.5", "l", None, False),
        # imported lines that were misread before
        (".50 cup chia seeds", "chia seeds", "0.5", "cup", None, False),
        (".5 cup quinoa", "quinoa", "0.5", "cup", None, False),
        (
            "180 g/ 6 oz thinly sliced chicken breast",
            "thinly sliced chicken breast",
            "180",
            "g",
            None,
            False,
        ),
        ("6 oz/180 g chicken", "chicken", "6", "oz", None, False),
        ("1 cup / 240 ml milk", "milk", "1", "cup", None, False),
        ("1 and 2/3 cups flour", "flour", "1.667", "cup", None, False),
        ("1 og 1/2 dl mælk", "mælk", "1.5", "dl", None, False),
        ("1-1/2 cups sugar", "sugar", "1.5", "cup", None, False),
        ("1/2-1 tsk salt", "salt", "1", "tsp", None, False),
        ("1½ dl skyr", "skyr", "1.5", "dl", None, False),
        ("1 cup (240 g) milk", "milk", "1", "cup", "240 g", False),
        ("2 large eggs", "large eggs", "2", None, None, False),
        ("400 grams chicken mince", "chicken mince", "400", "g", None, False),
        ("1 spsk honning, evt.", "honning", "1", "tbsp", None, True),
    ],
)
def test_parse_line(line, name, qty, unit, note, optional):
    p = parse_line(line)
    assert (p.name, p.unit, p.note, p.optional) == (name, unit, note, optional)
    assert p.quantity == (Decimal(qty) if qty else None)
    assert p.raw == line


def cand(name, total=1, unit="pcs", size=None, punit=None, aliases=()):
    return ProductCandidate(
        id=name,
        name=name,
        aliases=list(aliases),
        total=Decimal(total),
        stock_unit=unit,
        package_size=Decimal(size) if size else None,
        package_unit=punit,
    )


def test_matching_handles_compounds_synonyms_and_traps():
    pantry = [
        cand("Letmælk", size="1", punit="l"),
        cand("Hvidløg"),
        cand("Rødløg"),
        cand("Hvedemel", unit="g", total=1000),
        cand("Karamel"),
    ]
    assert best_match("mælk", pantry).name == "Letmælk"
    assert best_match("milk", pantry).name == "Letmælk"  # English recipe, Danish pantry
    assert best_match("løg", pantry).name == "Rødløg"  # an onion, never garlic
    assert best_match("hvidløg", pantry).name == "Hvidløg"
    assert best_match("mel", pantry).name == "Hvedemel"  # not "Karamel"
    assert best_match("kanel", pantry) is None
    # in-stock product wins among equal matches
    two = [cand("Sødmælk", total=0), cand("Minimælk", total=2)]
    assert best_match("mælk", two).name == "Minimælk"


def test_matching_needs_the_same_thing_not_just_a_shared_word():
    pantry = [
        cand("Ollineo Sunflower Oil"),
        cand("æg erstatningspulver"),
        cand("Sour Cream & Onion Flavour Chips"),
        cand("Halkidiki oliven m. hvidløg og peberfrugt"),
        cand("Jasmine rice"),
        cand("Gochujang Sauce"),
    ]
    assert best_match("eggs", pantry) is None  # egg replacer powder is not eggs
    assert best_match("green onion", pantry) is None  # crisps are not onions
    assert best_match("garlic", pantry) is None  # olives stuffed with garlic are olives
    assert best_match("light soy sauce", pantry) is None  # any sauce is not soy sauce
    assert best_match("sesame oil", pantry) is None  # another oil
    assert best_match("oil", pantry).name == "Ollineo Sunflower Oil"
    assert best_match("cooked Jasmin rice", pantry).name == "Jasmine rice"
    more = [cand("Æg 10 stk"), cand("Løg, gule"), cand("Rødløg"), cand("Soja sauce")]
    assert best_match("eggs", more).name == "Æg 10 stk"
    assert best_match("red onion", more).name == "Rødløg"
    assert best_match("onion", more).name == "Løg, gule"
    assert best_match("soy sauce", more).name == "Soja sauce"
    other = [cand("Jasmine rice"), cand("Mel"), cand("Peanut butter"), cand("Kokosmælk")]
    other += [cand("Rød karry pasta"), cand("Kikærter"), cand("Pickled Onions")]
    for wrong in ["ice", "saltkaramel", "butter", "milk", "pasta", "ærter", "tacosauce", "onion"]:
        assert best_match(wrong, other) is None, wrong
    assert best_match("olive or rapeseed oil", [cand("Oliven"), cand("Olivenolie")]).name == (
        "Olivenolie"
    )


def test_pantry_index_gives_the_same_answers_as_scoring_everything():
    products = [cand(n) for n in ["Rødløg", "Løg", "Letmælk", "Mel", "Jasmine rice", "Æg"]]
    pantry = Pantry(products)
    for name in ["løg", "red onion", "milk", "hvedemel", "rice", "ice", "eggs", "kanel"]:
        assert pantry.best(name) is best_match(name, products), name


def test_amount_conversion_to_stock_units():
    carton = cand("Letmælk", size="1", punit="l")
    assert needed_in_stock_units(Decimal(2), "dl", carton) == Decimal("0.2")
    flour = cand("Mel", unit="g", total=1000)
    assert needed_in_stock_units(Decimal("0.5"), "kg", flour) == Decimal(500)
    eggs = cand("Æg", total=10)
    assert needed_in_stock_units(Decimal(3), None, eggs) == Decimal(3)
    assert needed_in_stock_units(Decimal(1), "bunch", eggs) is None  # cannot tell


PAGE = """<html><head><title>x</title>
<meta property="og:site_name" content="Madbloggen">
<script type="application/ld+json">{"@context":"https://schema.org","@graph":[
 {"@type":"WebPage","name":"page"},
 {"@type":["Recipe"],"name":"Pandekager <b>nemme</b>","recipeYield":["4","4 stk"],
  "prepTime":"PT10M","cookTime":"PT1H5M","image":{"url":"https://img.example/p.jpg"},
  "keywords":"dessert, nem","recipeCategory":"Dessert",
  "recipeIngredient":["3 æg","5 dl mælk","250 g hvedemel","1 knivspids salt"],
  "recipeInstructions":[{"@type":"HowToSection","itemListElement":[
     {"@type":"HowToStep","text":"Pisk æg og mælk."},{"@type":"HowToStep","text":"Tilsæt mel <script>x<\\/script>."}]}]}
]}</script></head><body></body></html>"""


def test_jsonld_extraction_is_plain_text_only():
    d = extract(PAGE)
    assert d.title == "Pandekager nemme"
    assert d.servings == 4 and d.prep_min == 10 and d.cook_min == 65
    assert d.ingredients[1] == "5 dl mælk" and len(d.ingredients) == 4
    assert d.instructions == ["Pisk æg og mælk.", "Tilsæt mel x ."]
    assert d.image_url == "https://img.example/p.jpg" and d.source_name == "Madbloggen"
    assert d.tags == ["dessert", "nem", "Dessert"]
    assert extract("<html>no recipe</html>") is None
    assert minutes("P1DT2H") == 1560 and minutes("garbage") is None


async def _resolver_for(table):
    async def resolve(host, port):
        return table[host]

    return resolve


@pytest.mark.parametrize(
    "url,addrs",
    [
        ("http://localhost/x", ["127.0.0.1"]),
        ("http://router.lan/", ["192.168.1.1"]),
        ("http://pantry.example/", ["10.1.2.3"]),
        ("http://metadata/", ["169.254.169.254"]),
        ("http://v6.example/", ["::1"]),
        ("http://mapped.example/", ["::ffff:10.0.0.1"]),
        ("http://mixed.example/", ["93.184.216.34", "10.0.0.5"]),
    ],
)
async def test_fetch_refuses_private_networks(url, addrs):
    host = httpx.URL(url).host
    with pytest.raises(AppError) as e:
        await fetch_page(
            url,
            resolve=await _resolver_for({host: addrs}),
            transport=httpx.MockTransport(lambda r: httpx.Response(200)),
        )
    assert e.value.code == "import_blocked"


async def test_fetch_rechecks_redirects_and_pins_the_ip():
    seen = []

    def handler(req: httpx.Request):
        seen.append((req.url.host, req.headers["host"]))
        if req.headers["host"] == "good.example":
            return httpx.Response(302, headers={"location": "http://evil.example/"})
        return httpx.Response(200, html="<html></html>")

    resolve = await _resolver_for({"good.example": ["93.184.216.34"], "evil.example": ["10.1.1.1"]})
    with pytest.raises(AppError) as e:
        await fetch_page(
            "http://good.example/r", resolve=resolve, transport=httpx.MockTransport(handler)
        )
    assert e.value.code == "import_blocked"
    assert seen == [("93.184.216.34", "good.example")]  # connected to the checked address
    for bad in (
        "file:///etc/passwd",
        "ftp://x.example/",
        "http://u:p@x.example/",
        "http://x.example:22/",
    ):
        with pytest.raises(AppError):
            await fetch_page(bad, resolve=resolve)


async def test_fetch_image_same_rules_and_only_images():
    resolve = await _resolver_for({"img.example": ["93.184.216.34"], "lan.example": ["10.0.0.9"]})
    with pytest.raises(AppError) as e:
        await fetch_image("http://lan.example/p.jpg", 1000, resolve=resolve)
    assert e.value.code == "import_blocked"

    def handler(req: httpx.Request):
        if req.url.path == "/page":
            return httpx.Response(200, html="<html></html>")
        if req.url.path == "/big.jpg":
            return httpx.Response(200, content=b"x" * 2000, headers={"content-type": "image/jpeg"})
        return httpx.Response(200, content=b"jpeg", headers={"content-type": "image/jpeg"})

    t = httpx.MockTransport(handler)
    assert (
        await fetch_image("http://img.example/p.jpg", 1000, resolve=resolve, transport=t) == b"jpeg"
    )
    for path in ("/page", "/big.jpg"):
        with pytest.raises(AppError):
            await fetch_image(f"http://img.example{path}", 1000, resolve=resolve, transport=t)


# --------------------------------------------------------------------------- API


async def _stock(env, name, qty, **kw):
    p = await env.product(name, **kw)
    if qty:
        await env.ops(env.op("add", product_id=p["id"], quantity=qty))
    return p


PANCAKES = {
    "title": "Pandekager",
    "servings": 4,
    "prep_min": 10,
    "cook_min": 20,
    "instructions": ["Pisk", "Steg"],
    "ingredients": [
        {"raw": "3 æg"},
        {"raw": "5 dl mælk"},
        {"raw": "250 g speltmel"},
        {"raw": "1 knivspids salt"},
        {"raw": "evt. rosiner"},
    ],
}


async def test_recipe_crud_availability_and_shopping(env):
    c, h = env.client, env.member
    await _stock(env, "Æg", 6)
    await _stock(env, "Letmælk", 1, package_size=1, package_unit="l")
    r = await c.post("/api/recipes", json=PANCAKES, headers=h)
    assert r.status_code == 201, r.text
    rec = r.json()
    assert [i["name"] for i in rec["ingredients"]][:3] == ["æg", "mælk", "speltmel"]
    assert rec["ingredients"][4]["optional"] is True

    a = (await c.get(f"/api/recipes/{rec['id']}/availability?servings=8", headers=h)).json()
    st = {i["ingredient"]["name"]: i for i in a["items"]}
    assert st["æg"]["status"] == "have" and st["æg"]["need"] == 6
    assert st["mælk"]["status"] == "have" and st["mælk"]["need"] == 1  # 10 dl of a 1 l carton
    assert st["speltmel"]["status"] == "missing"
    assert st["salt"]["status"] == "staple" and st["rosiner"]["status"] == "optional"
    assert (a["have"], a["missing"], a["required"]) == (2, 1, 3)

    a = (await c.get(f"/api/recipes/{rec['id']}/availability?servings=12", headers=h)).json()
    st = {i["ingredient"]["name"]: i for i in a["items"]}
    assert st["mælk"]["status"] == "low" and st["mælk"]["enough"] is False

    r = await c.post(f"/api/recipes/{rec['id']}/shopping", json={}, headers=h)
    assert r.json()["added"] == ["speltmel"]
    shop = (await c.get("/api/shopping", headers=h)).json()
    assert [s["name"] for s in shop] == ["speltmel"]
    # asking again does not put a second "speltmel" on the list
    r = await c.post(f"/api/recipes/{rec['id']}/shopping", json={}, headers=h)
    assert r.json() == {"added": [], "skipped": ["speltmel"]}

    # editing replaces the ingredient list; a stale version is refused
    body = {**PANCAKES, "title": "Pandekager (dobbelt)", "ingredients": [{"raw": "6 æg"}]}
    assert (
        await c.put(f"/api/recipes/{rec['id']}", json=body, headers={**h, "If-Match": "99"})
    ).status_code == 409
    r = await c.put(f"/api/recipes/{rec['id']}", json=body, headers={**h, "If-Match": "1"})
    assert r.status_code == 200 and r.json()["version"] == 2
    assert len(r.json()["ingredients"]) == 1
    assert (await c.delete(f"/api/recipes/{rec['id']}", headers=h)).status_code == 204
    assert (await c.get(f"/api/recipes/{rec['id']}", headers=h)).status_code == 404


async def test_what_can_we_cook_ranks_cookable_and_expiring_first(env):
    c, h = env.client, env.member
    eggs = await _stock(env, "Æg", 6)
    soon = (date.today() + timedelta(days=1)).isoformat()
    spinach = await env.product("Spinat")
    await env.ops(env.op("add", product_id=spinach["id"], quantity=1, expires_at=soon))
    mk = lambda title, lines, mins=20: c.post(  # noqa: E731
        "/api/recipes",
        json={"title": title, "cook_min": mins, "ingredients": [{"raw": x} for x in lines]},
        headers=h,
    )
    await mk("Kage", ["4 æg", "200 g smør"])
    await mk("Omelet", ["3 æg", "salt"])
    await mk("Spinatomelet", ["3 æg", "100 g spinat"])
    await mk("Langtidsstegt", ["2 æg"], mins=300)
    await mk("Lagkage", ["4 æg", "200 g smør", "1 l fløde"])
    await mk("Alt er valgfrit", ["evt. 2 æg"])
    r = await c.get("/api/recipes/suggest?max_minutes=60", headers=h)
    titles = [x["recipe"]["title"] for x in r.json()]
    assert titles == ["Spinatomelet", "Omelet", "Kage"]  # two missing: not a suggestion
    assert r.json()[0]["availability"]["uses_expiring"] == ["Spinat"]
    assert r.json()[2]["availability"]["missing"] == 1
    r = await c.get("/api/recipes/suggest?max_minutes=60&max_missing=0", headers=h)
    assert [x["recipe"]["title"] for x in r.json()] == ["Spinatomelet", "Omelet"]
    r = await c.get("/api/recipes/suggest?max_minutes=60&show_all=true", headers=h)
    titles = [x["recipe"]["title"] for x in r.json()]  # everything; nothing-to-check last
    assert titles == ["Spinatomelet", "Omelet", "Kage", "Lagkage", "Alt er valgfrit"]
    r = await c.get("/api/recipes/suggest?max_minutes=60&q=omelet", headers=h)
    assert [x["recipe"]["title"] for x in r.json()] == ["Spinatomelet", "Omelet"]
    r = await c.get("/api/recipes/suggest?max_minutes=60&limit=1", headers=h)
    assert [x["recipe"]["title"] for x in r.json()] == ["Spinatomelet"]
    for i in range(25):  # no hidden cap: every match comes back
        await mk(f"Æggeret {i:02d}", ["1 æg"])
    assert len((await c.get("/api/recipes/suggest", headers=h)).json()) == 25 + 4
    assert eggs  # untouched: suggesting never changes stock
    inv = (await c.get(f"/api/inventory/{eggs['id']}", headers=h)).json()
    assert inv["total_quantity"] == 6


async def test_import_uses_safe_fetcher_and_returns_a_draft(env, app):
    async def fake_fetch(url):
        assert url == "https://madbloggen.example/pandekager"
        return url, PAGE

    app.state.recipe_fetcher = fake_fetch
    try:
        r = await env.client.post(
            "/api/recipes/import",
            json={"url": "https://madbloggen.example/pandekager"},
            headers=env.member,
        )
    finally:
        del app.state.recipe_fetcher
    assert r.status_code == 200, r.text
    d = r.json()
    assert d["title"] == "Pandekager nemme" and d["source_url"].startswith("https://")
    assert (await env.client.get("/api/recipes", headers=env.member)).json() == []  # not saved

    # the real fetcher is used by default and refuses local addresses
    r = await env.client.post(
        "/api/recipes/import", json={"url": "http://127.0.0.1:8734/"}, headers=env.member
    )
    assert r.status_code == 422 and r.json()["code"] == "import_blocked"


async def test_extension_import_saves_once_from_the_browsers_copy(env, app, tmp_path, monkeypatch):
    async def no_fetch(url):
        raise AssertionError("the page sent along is used; the server does not fetch")

    photos: list[str] = []

    async def fake_image(url, max_bytes):
        photos.append(url)
        out = io.BytesIO()
        Image.new("RGB", (40, 30), (200, 80, 20)).save(out, "PNG")
        return out.getvalue()

    monkeypatch.setattr(app.state.settings, "upload_dir", str(tmp_path))
    app.state.recipe_fetcher = no_fetch
    app.state.image_fetcher = fake_image
    url = "https://madbloggen.example/pandekager"
    try:
        first = await env.client.post(
            "/api/recipes/import/save", json={"url": url, "html": PAGE}, headers=env.member
        )
        again = await env.client.post(
            "/api/recipes/import/save", json={"url": url, "html": PAGE}, headers=env.member
        )
    finally:
        del app.state.recipe_fetcher
        del app.state.image_fetcher
    assert first.status_code == 200, first.text
    assert first.json()["created"] is True and again.json()["created"] is False
    rec = first.json()["recipe"]
    # the photo is copied in (the app only shows its own images), once
    assert photos == ["https://img.example/p.jpg"]
    assert rec["image_url"].startswith("/api/media/") and rec["image_url"].endswith(".webp")
    assert (tmp_path / rec["image_url"].rsplit("/", 1)[1]).is_file()
    assert rec["title"] == "Pandekager nemme" and rec["source_url"] == url
    assert rec["ingredients"] and again.json()["recipe"]["id"] == rec["id"]
    assert len((await env.client.get("/api/recipes", headers=env.member)).json()) == 1


async def test_saving_a_recipe_copies_its_photo_or_drops_an_unusable_link(
    env, app, tmp_path, monkeypatch
):
    async def fake_image(url, max_bytes):
        if "broken" in url:
            raise AppError(422, "import_failed", "The website answered 404.")
        out = io.BytesIO()
        Image.new("RGB", (20, 20), (0, 120, 0)).save(out, "JPEG")
        return out.getvalue()

    monkeypatch.setattr(app.state.settings, "upload_dir", str(tmp_path))
    app.state.image_fetcher = fake_image
    try:
        ok = await env.client.post(
            "/api/recipes",
            json={"title": "Suppe", "image_url": "https://site.example/s.jpg"},
            headers=env.member,
        )
        bad = await env.client.post(
            "/api/recipes",
            json={"title": "Grød", "image_url": "https://site.example/broken.jpg"},
            headers=env.member,
        )
    finally:
        del app.state.image_fetcher
    assert ok.json()["image_url"].startswith("/api/media/")
    assert bad.status_code == 201 and bad.json()["image_url"] is None
    # a stored photo is kept as it is on edit (nothing downloaded again)
    r = await env.client.put(
        f"/api/recipes/{ok.json()['id']}",
        json={"title": "Suppe", "image_url": ok.json()["image_url"]},
        headers={**env.member, "If-Match": "1"},
    )
    assert r.json()["image_url"] == ok.json()["image_url"]


async def test_meal_plan_never_touches_stock_and_shops_for_the_week(env):
    c, h = env.client, env.member
    eggs = await _stock(env, "Æg", 4)
    rec = (
        await c.post(
            "/api/recipes",
            json={
                "title": "Omelet",
                "servings": 2,
                "ingredients": [{"raw": "3 æg"}, {"raw": "1 dl fløde"}],
            },
            headers=h,
        )
    ).json()
    monday = date(2026, 10, 19)
    for d in (0, 2):
        r = await c.post(
            "/api/meal-plan",
            json={"day": (monday + timedelta(days=d)).isoformat(), "recipe_id": rec["id"]},
            headers=h,
        )
        assert r.status_code == 201, r.text
    await c.post(
        "/api/meal-plan",
        json={"day": monday.isoformat(), "slot": "lunch", "title": "Rester"},
        headers=h,
    )
    plan = (await c.get(f"/api/meal-plan?start={monday}&days=7", headers=h)).json()
    assert [(p["slot"], p["recipe_title"] or p["title"], p["missing"]) for p in plan] == [
        ("dinner", "Omelet", 1),
        ("lunch", "Rester", None),
        ("dinner", "Omelet", 1),
    ]
    inv = (await c.get(f"/api/inventory/{eggs['id']}", headers=h)).json()
    assert inv["total_quantity"] == 4  # planning deducts nothing

    r = await c.post("/api/meal-plan/shopping", json={"start": monday.isoformat()}, headers=h)
    # two omelets need 6 eggs, 4 in stock -> buy 2; cream is missing entirely
    assert sorted(r.json()["added"]) == ["fløde", "Æg"]
    shop = {
        s["name"]: (s["quantity"], s["unit"])
        for s in (await c.get("/api/shopping", headers=h)).json()
    }
    assert shop == {"Æg": (2, "pcs"), "fløde": (2, "dl")}  # the recipe's amount, summed over meals
    # asking again changes nothing
    r = await c.post("/api/meal-plan/shopping", json={"start": monday.isoformat()}, headers=h)
    assert r.json()["added"] == [] and sorted(r.json()["skipped"]) == ["fløde", "Æg"]
    assert len((await c.get("/api/shopping", headers=h)).json()) == 2

    first = plan[0]["id"]
    r = await c.patch(f"/api/meal-plan/{first}", json={"cooked": True}, headers=h)
    assert r.json()["cooked_at"] is not None
    assert (await c.delete(f"/api/meal-plan/{first}", headers=h)).status_code == 204
    assert (
        await c.post("/api/meal-plan", json={"day": monday.isoformat()}, headers=h)
    ).status_code == 422


async def test_meal_plan_entries_can_be_edited_and_list_missing_names(env):
    c, h = env.client, env.member
    await _stock(env, "Æg", 4)
    rec = (
        await c.post(
            "/api/recipes",
            json={
                "title": "Omelet",
                "servings": 2,
                "ingredients": [{"raw": "3 æg"}, {"raw": "1 dl fløde"}],
            },
            headers=h,
        )
    ).json()
    monday = date(2026, 10, 19)
    note = (
        await c.post(
            "/api/meal-plan", json={"day": monday.isoformat(), "title": "Rester"}, headers=h
        )
    ).json()
    # a note becomes a recipe on another day and slot, with a note of its own
    r = await c.patch(
        f"/api/meal-plan/{note['id']}",
        json={
            "recipe_id": rec["id"],
            "day": (monday + timedelta(days=1)).isoformat(),
            "slot": "lunch",
            "note": "dobbelt portion",
            "title": None,
        },
        headers=h,
    )
    assert r.status_code == 200, r.text
    body = r.json()
    assert (body["recipe_title"], body["day"], body["slot"], body["note"]) == (
        "Omelet",
        (monday + timedelta(days=1)).isoformat(),
        "lunch",
        "dobbelt portion",
    )
    assert body["missing"] == 1 and body["missing_items"] == ["fløde"]
    plan = (await c.get(f"/api/meal-plan?start={monday}&days=7", headers=h)).json()
    assert plan[0]["missing_items"] == ["fløde"]
    # dropping the recipe needs a title to fall back on
    r = await c.patch(f"/api/meal-plan/{note['id']}", json={"recipe_id": None}, headers=h)
    assert r.status_code == 422
    r = await c.patch(
        f"/api/meal-plan/{note['id']}", json={"recipe_id": None, "title": "Takeaway"}, headers=h
    )
    assert r.json()["recipe_id"] is None and r.json()["missing_items"] is None
    # someone else's or unknown recipe
    r = await c.patch(
        f"/api/meal-plan/{note['id']}",
        json={"recipe_id": "00000000-0000-0000-0000-000000000000"},
        headers=h,
    )
    assert r.status_code == 404


async def test_recipe_needs_merge_into_existing_list_items(env):
    from decimal import Decimal

    from pantrynanny.services.shopping import shopping_amount, sum_amounts

    assert shopping_amount(Decimal(3), "tbsp") == (Decimal(45), "ml")
    assert shopping_amount(Decimal(1200), "g") == (Decimal("1.2"), "kg")
    assert shopping_amount(Decimal(2), "clove") == (Decimal(2), "pcs")
    assert shopping_amount(Decimal(1), "pinch") is None and shopping_amount(None, "g") is None
    assert sum_amounts([(Decimal(100), "g"), None, (Decimal(1), "kg"), (Decimal(2), "dl")]) == [
        (Decimal(1100), "g"),
        (Decimal(2), "dl"),
    ]

    c, h = env.client, env.member
    # already listed by hand: cream in ml, sugar without a unit
    await c.post("/api/shopping", json={"name": "Fløde", "quantity": 300, "unit": "ml"}, headers=h)
    await c.post("/api/shopping", json={"name": "rosiner"}, headers=h)
    rec = (
        await c.post(
            "/api/recipes",
            json={
                "title": "Creme",
                "servings": 2,
                "ingredients": [
                    {"raw": "2 dl fløde"},
                    {"raw": "100 g rosiner"},
                    {"raw": "1 l mælk"},
                ],
            },
            headers=h,
        )
    ).json()
    r = await c.post(f"/api/recipes/{rec['id']}/shopping", json={"servings": 4}, headers=h)
    assert sorted(r.json()["added"]) == ["fløde", "mælk", "rosiner"]
    shop = {s["name"].lower(): s for s in (await c.get("/api/shopping", headers=h)).json()}
    assert len(shop) == 3  # nothing listed twice
    assert (shop["fløde"]["quantity"], shop["fløde"]["unit"]) == (700, "ml")  # 300 ml + 4 dl
    assert (
        shop["rosiner"]["quantity"] == 1 and "+200 g" in shop["rosiner"]["note"]
    )  # units do not mix
    assert (shop["mælk"]["quantity"], shop["mælk"]["unit"]) == (2, "l")
    assert "Creme" in shop["fløde"]["note"]
    # the same recipe again: already counted
    r = await c.post(f"/api/recipes/{rec['id']}/shopping", json={"servings": 4}, headers=h)
    assert r.json()["added"] == []
    assert (await c.get("/api/shopping", headers=h)).json()[0]["quantity"] in (700, 1)
