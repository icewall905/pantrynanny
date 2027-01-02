from tests.test_mcp import call


async def add(env, title, lines, tags=("Aftensmad",), **more):
    r = await env.client.post(
        "/api/recipes",
        json={"title": title, "tags": list(tags), "ingredients": [{"raw": x} for x in lines],
              **more},
        headers=env.member,
    )  # fmt: skip
    assert r.status_code == 201, r.text
    return r.json()["id"]


async def find(env, **args):
    page, err = await call(env, env.member, "find_recipes", args)
    assert not err, page
    return page


def titles(page):
    return [i["title"] for i in page["items"]]


async def book(env):
    # the vocabulary is what at least three recipes use
    base = ["400 g kartofler", "1 løg", "2 fed hvidløg", "1 dåse hakkede tomater"]
    await add(env, "Aloo gryde", [*base, "1 spsk frisk ingefær", "2 tsk garam masala"])
    await add(env, "Kartoffelgryde med ingefær", [*base, "1 spsk frisk ingefær"])
    await add(env, "Tomato ginger soup", ["4 tomatoes", "1 tbsp fresh ginger", "1 onion"])
    await add(env, "Kartoffelsuppe med bacon", [*base, "100 g bacon"])
    await add(env, "Paella", ["300 g ris", "200 g rejer", "1 løg"])
    await add(env, "Svamperisotto", ["300 g ris", "200 g champignon", "1 løg"])
    await add(env, "Ingefærkage", ["200 g sukker", "1 tsk ingefær"], tags=["Kager"])


SAID = (
    "I want ginger and potato and onion and garlic and tomato and some stuff. "
    "What should I put in that I don't want to eat Indian?"
)


async def test_a_spoken_wish_finds_recipes_and_leaves_the_cuisine_out(env):
    await book(env)
    page = await find(env, text=SAID, not_cuisine=["indian"])
    assert page["understood"] == ["ginger", "potato", "onion", "garlic", "tomato"]
    assert titles(page)[0] == "Kartoffelgryde med ingefær"
    assert "Aloo gryde" not in titles(page) and "Ingefærkage" not in titles(page)
    assert page["items"][0]["uses"] == page["understood"]
    assert any("kartofler" in x for x in page["items"][0]["ingredients"])


async def test_groups_and_diets_are_left_out(env):
    await book(env)
    assert "Paella" not in titles(await find(env, have=["ris"], without=["shellfish"]))
    assert titles(await find(env, have=["rice"], without=["skaldyr", "mushrooms"])) == []
    assert "Kartoffelsuppe med bacon" in titles(await find(env, have=["potato"]))
    for args in ({"without": ["pork"]}, {"diet": "vegetarian"}):
        assert "Kartoffelsuppe med bacon" not in titles(await find(env, have=["potato"], **args))


async def test_plant_versions_are_not_the_animal_food(env):
    await add(env, "Kokossuppe", ["1 dåse kokosmælk", "1 løg"])
    await add(env, "Flødesuppe", ["2 dl fløde", "1 løg"])
    assert titles(await find(env, diet="vegan")) == ["Kokossuppe"]


async def test_kind_of_dish_time_and_already_suggested(env):
    await book(env)
    slow = await add(env, "Langsom suppe", ["1 løg"], cook_min=180)
    assert "Langsom suppe" in titles(await find(env, words=["soup", "suppe"]))
    page = await find(env, words=["soup", "suppe"], max_minutes=60)
    assert set(titles(page)) == {"Tomato ginger soup", "Kartoffelsuppe med bacon"}
    assert "Langsom suppe" not in titles(await find(env, words=["suppe"], skip=[slow]))


async def test_ideas_without_ingredients_and_other_households(env, other_env):
    await book(env)
    assert len((await find(env, text="What should we have for dinner?"))["items"]) == 5
    page, err = await call(other_env, other_env.member, "find_recipes", {})
    assert not err and page["items"] == []


async def test_what_is_never_served_is_found_in_both_languages_and_named(env):
    for n in range(3):
        await add(env, f"Ovnbagt laks {n}", ["400 g laks", "1 citron"])
    await add(env, "Citronsuppe", ["1 citron", "1 løg"])
    page = await find(env, have=["lemon"], without=["salmon"])
    assert titles(page) == ["Citronsuppe"] and page["left_out"] == 3
    page = await find(env, text="What can I make with salmon?", without=["salmon"])
    assert page["refused"] == ["salmon"] and page["items"] == []


async def test_disliked_food_comes_last_but_stays(env):
    await add(env, "Bøfgryde", ["400 g oksekød", "1 løg"])
    await add(env, "Linsegryde", ["200 g linser", "1 løg", "1 selleri", "1 porre"])
    assert titles(await find(env, have=["løg"], avoid=["meat"])) == ["Linsegryde", "Bøfgryde"]
    await add(env, "Kyllingegryde", ["400 g kylling", "1 porre"])
    await add(env, "Porresuppe", ["1 porre"])
    page = await find(env, have=["porre", "chicken"], avoid=["meat"])
    assert titles(page)[0] == "Kyllingegryde"  # asked for by name


async def test_gluten_knows_its_exceptions_and_porridge_is_no_dinner_idea(env):
    await add(env, "Quesadillas", ["4 tortillas", "1 løg"])
    await add(env, "Tacos", ["8 corn tortillas", "1 løg"])
    await add(env, "Pasta pesto", ["400 g glutenfri pasta", "1 løg"])
    await add(env, "Risengrød", ["2 dl ris", "1 l mælk"])
    assert set(titles(await find(env, without=["gluten"]))) == {"Tacos", "Pasta pesto"}
    assert "Risengrød" in titles(await find(env, words=["grød"]))


async def test_a_plain_meat_is_any_cut_of_it_but_not_its_stock(env):
    await add(env, "Ris med lår", ["300 g ris", "500 g kyllingelår", "1 løg"])
    await add(env, "Rice pot", ["1 cup rice", "2 boneless, skinless chicken thighs", "1 onion"])
    await add(env, "Risotto", ["300 g ris", "1 l kyllingebouillon", "1 løg"])
    await add(env, "Kyllingesalat", ["300 g kylling", "1 salat"])
    page = await find(env, have=["chicken", "rice"])
    assert set(titles(page)[:2]) == {"Ris med lår", "Rice pot"}
    assert all(i["uses"] == ["chicken", "rice"] for i in page["items"][:2])
    assert "500 g kyllingelår" not in str(
        page["items"][titles(page).index("Ris med lår")].get("missing")
    )
    assert next(i for i in page["items"] if i["title"] == "Risotto")["uses"] == ["rice"]
    assert "Risotto" not in titles(await find(env, have=["chicken"]))
    # asked for as a cut, it is that cut
    assert "Ris med lår" not in titles(await find(env, have=["chicken breast"]))
