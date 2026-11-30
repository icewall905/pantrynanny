"""Meal-plan "complete recipe": several recipes in one slot combined into one cooking plan."""

import json
from datetime import date, timedelta

import httpx
import pytest

from pantrynanny.routers.ai import ai_limiter

from .test_ai import FakeAI, install

DAY = (date.today() + timedelta(days=2)).isoformat()

MEATBALLS = {
    "title": "Frikadeller",
    "servings": 4,
    "prep_min": 15,
    "cook_min": 20,
    "instructions": ["Rør farsen", "Steg frikadellerne"],
    "ingredients": [{"raw": "500 g hakket svinekød"}, {"raw": "1 løg"}],
}
MASH = {
    "title": "Kartoffelmos",
    "servings": 2,
    "cook_min": 25,
    "instructions": ["Kog kartoflerne", "Mos dem"],
    "ingredients": [{"raw": "500 g kartofler"}, {"raw": "1 dl mælk"}],
}

PLAN = {
    "title": "Frikadeller med kartoffelmos",
    "total_minutes": 45,
    "ingredients": [
        {"name": "hakket svinekød", "amount": 250, "unit": "g", "dish": "Frikadeller"},
        {"name": "kartofler", "amount": "1/2", "unit": "kg", "dish": "kartoffelmos"},
        {"name": "trøffel", "amount": 1, "unit": None, "dish": "Trøffelpasta"},
    ],
    "timeline": [
        {"at_min": 10, "duration_min": 25, "step": "Steg frikadellerne", "dish": "Frikadeller"},
        {"at_min": 0, "duration_min": 5, "step": "Hak alle løg", "dish": "all"},
        {"at_min": 5, "duration_min": 9999, "step": "Kog kartofler", "dish": "Kartoffelmos"},
        {"at_min": 3, "duration_min": 2, "step": "", "dish": "all"},
    ],
    "tips": ["Hold frikadellerne varme i ovnen", 42, ""],
}


@pytest.fixture(autouse=True)
def _reset(app):
    ai_limiter.reset()
    yield
    ai_limiter.reset()
    if hasattr(app.state, "ai_client"):
        del app.state.ai_client


async def _plan(env, *recipes, servings=(2, 4), slot="dinner"):
    c, h = env.client, env.member
    ids = []
    for rec, s in zip(recipes, servings, strict=False):
        r = await c.post("/api/recipes", json=rec, headers=h)
        assert r.status_code == 201, r.text
        ids.append(r.json()["id"])
        m = await c.post(
            "/api/meal-plan",
            json={"day": DAY, "slot": slot, "recipe_id": ids[-1], "servings": s},
            headers=h,
        )
        assert m.status_code == 201, m.text
    return ids


async def _combine(env, **kw):
    body = {"day": DAY, "slot": "dinner", **kw}
    return await env.client.post("/api/meal-plan/combine", json=body, headers=env.member)


async def test_combine_success_validated_and_cached(env, app):
    await _plan(env, MEATBALLS, MASH)
    fake = FakeAI([json.dumps(PLAN)])
    install(app, fake)
    r = await _combine(env)
    assert r.status_code == 200, r.text
    out = r.json()
    assert out["cached"] is False and out["model"] == "fake-model"
    assert out["dishes"] == ["Frikadeller", "Kartoffelmos"]
    # invented dish dropped, fraction parsed, dish label mapped to the real title
    assert [(i["name"], i["amount"], i["dish"]) for i in out["ingredients"]] == [
        ("hakket svinekød", 250, "Frikadeller"),
        ("kartofler", 0.5, "Kartoffelmos"),
    ]
    # sorted by start, empty step dropped, duration clamped
    assert [s["at_min"] for s in out["timeline"]] == [0, 5, 10]
    assert out["timeline"][1]["duration_min"] == 720
    assert out["total_minutes"] == 720
    assert out["tips"] == ["Hold frikadellerne varme i ovnen", "42"]
    # the prompt carries the scaled amounts: 500 g for 4 → 250 g for 2; mash 2 → 4 servings
    prompt = fake.requests[0]["messages"][1]["content"]
    assert "250 g hakket svinekød" in prompt and "1000 g kartofler" in prompt
    assert "Frikadeller" in prompt and "Steg frikadellerne" in prompt

    # same input → cached instantly, no new AI request
    r = await _combine(env)
    assert r.status_code == 200 and r.json()["cached"] is True
    assert r.json()["title"] == PLAN["title"]
    assert len(fake.requests) == 1


async def test_refresh_and_changed_entries_regenerate(env, app):
    await _plan(env, MEATBALLS, MASH)
    second = {**PLAN, "title": "Ny plan"}
    third = {**PLAN, "title": "Tredje plan"}
    fake = FakeAI([json.dumps(PLAN), json.dumps(second), json.dumps(third)])
    install(app, fake)
    assert (await _combine(env)).json()["cached"] is False
    r = await _combine(env, refresh=True)
    assert r.json()["cached"] is False and r.json()["title"] == "Ny plan"
    assert (await _combine(env)).json()["title"] == "Ny plan"  # refreshed row is the cache
    # change servings of one entry → hash differs → regenerated
    plan = (await env.client.get(f"/api/meal-plan?start={DAY}&days=1", headers=env.member)).json()
    r = await env.client.patch(
        f"/api/meal-plan/{plan[0]['id']}", json={"servings": 6}, headers=env.member
    )
    assert r.status_code == 200
    r = await _combine(env)
    assert r.json()["cached"] is False and r.json()["title"] == "Tredje plan"
    assert len(fake.requests) == 3


async def test_fewer_than_two_recipes_400(env, app):
    await _plan(env, MEATBALLS, servings=(4,))
    await env.client.post(
        "/api/meal-plan", json={"day": DAY, "slot": "dinner", "title": "Salat"}, headers=env.member
    )
    # a recipe in another slot does not count
    await _plan(env, MASH, servings=(2,), slot="lunch")
    install(app, FakeAI())
    r = await _combine(env)
    assert r.status_code == 400 and r.json()["code"] == "not_enough_recipes"


async def test_ai_disabled_503(env):
    await _plan(env, MEATBALLS, MASH)
    r = await _combine(env)
    assert r.status_code == 503 and r.json()["code"] == "ai_unavailable"


async def test_invalid_json_retries_then_502(env, app):
    await _plan(env, MEATBALLS, MASH)
    fake = FakeAI(["not json", json.dumps({"title": "x", "timeline": []})])
    install(app, fake)
    r = await _combine(env)
    assert r.status_code == 502 and r.json()["code"] == "ai_bad_response"
    assert len(fake.requests) == 2
    # nothing cached: a later good answer is used
    fake.replies.append(json.dumps(PLAN))
    r = await _combine(env)
    assert r.status_code == 200 and r.json()["cached"] is False


async def test_invalid_first_answer_retried(env, app):
    await _plan(env, MEATBALLS, MASH)
    bad_ings = {**PLAN, "ingredients": [{"name": "x", "dish": "Pizza"}]}
    install(app, FakeAI(["```json\n{oops", json.dumps(bad_ings)]))
    r = await _combine(env, locale="en")
    assert r.status_code == 200, r.text
    # no usable ingredient lines from the model → the scaled recipe lists are shown instead
    ings = r.json()["ingredients"]
    assert ("hakket svinekød", 250, "g", "Frikadeller") in [
        (i["name"], i["amount"], i["unit"], i["dish"]) for i in ings
    ]


# --- background preparation (worker) -------------------------------------------------------


async def test_worker_prepares_upcoming_meals(env, app):
    from pantrynanny.services import meal_combine as mc

    mc._failed.clear()
    await _plan(env, MEATBALLS, MASH)  # dinner: two recipes
    await _plan(env, MEATBALLS, servings=(2,), slot="lunch")  # one recipe: nothing to combine
    fake = FakeAI([json.dumps(PLAN)])
    ai = install(app, fake)
    sm = app.state.sessionmaker

    assert await mc.prepare_upcoming(sm, ai, "Europe/Copenhagen") == 1
    assert len([r for r in fake.requests if "messages" in r]) == 1
    # prepared in the household's language (da): the app's request is served from it
    r = await _combine(env)
    assert r.status_code == 200 and r.json()["cached"] is True
    assert r.json()["title"] == PLAN["title"]
    # nothing left to do
    assert await mc.prepare_upcoming(sm, ai, "Europe/Copenhagen") == 0


async def test_worker_skips_when_ai_off_and_backs_off_failures(env, app):
    from pantrynanny.services import meal_combine as mc

    mc._failed.clear()
    await _plan(env, MEATBALLS, MASH)
    sm = app.state.sessionmaker
    from pantrynanny.ai.client import AIClient
    from pantrynanny.config import Settings

    from .conftest import TEST_DB_URL

    off = AIClient(Settings(database_url=TEST_DB_URL, ai_base_url=""))  # no endpoint

    assert await mc.prepare_upcoming(sm, off, "Europe/Copenhagen") == 0

    fake = FakeAI(["nope", "still nope"])
    ai = install(app, fake)
    assert await mc.prepare_upcoming(sm, ai, "Europe/Copenhagen") == 0
    sent = len(fake.requests)
    # the failed meal is not retried at once
    assert await mc.prepare_upcoming(sm, ai, "Europe/Copenhagen") == 0
    assert len(fake.requests) == sent


async def test_truncated_structured_output_retried_without_thinking(env, app):
    """A thinking model that runs out of budget makes the server answer 502
    structured_output_failed: retried once without thinking and with a bigger budget."""
    await _plan(env, MEATBALLS, MASH)
    calls = []

    def handler(request):
        if request.url.path.endswith("/models"):
            return httpx.Response(200, json={"data": [{"id": "m"}]})
        body = json.loads(request.content)
        calls.append(body)
        if len(calls) == 1:
            return httpx.Response(
                502,
                json={
                    "error": {
                        "code": "structured_output_failed",
                        "message": "structured output was incomplete (finish_reason=length)",
                    }
                },
            )
        msg = {"role": "assistant", "content": json.dumps(PLAN)}
        return httpx.Response(200, json={"choices": [{"message": msg, "finish_reason": "stop"}]})

    ai = install(app, None)
    ai._transport = httpx.MockTransport(handler)
    r = await _combine(env)
    assert r.status_code == 200, r.text
    assert len(calls) == 2
    assert calls[1]["chat_template_kwargs"] == {"enable_thinking": False}
    assert calls[1]["max_tokens"] > calls[0]["max_tokens"]


async def test_worker_keeps_plan_opened_in_other_language(env, app):
    from pantrynanny.services import meal_combine as mc

    mc._failed.clear()
    await _plan(env, MEATBALLS, MASH)
    fake = FakeAI([json.dumps(PLAN)])
    ai = install(app, fake)
    r = await _combine(env, locale="en")  # English app, Danish household
    assert r.status_code == 200
    sent = len(fake.requests)
    assert await mc.prepare_upcoming(app.state.sessionmaker, ai, "Europe/Copenhagen") == 0
    assert len(fake.requests) == sent  # not regenerated in Danish


async def test_worker_failures_count_toward_limit(env, app):
    from pantrynanny.services import meal_combine as mc

    mc._failed.clear()
    await _plan(env, MEATBALLS, MASH, slot="dinner")
    await _plan(env, MEATBALLS, MASH, slot="lunch")
    fake = FakeAI(["bad"] * 10)
    ai = install(app, fake)
    assert await mc.prepare_upcoming(app.state.sessionmaker, ai, "Europe/Copenhagen", limit=1) == 0
    chats = [r for r in fake.requests if "messages" in r]
    assert len(chats) == 2  # one meal tried (two attempts), the other left for later


async def test_model_switch_flapping_is_bounded(env, app):
    calls = []

    def handler(request):
        if request.url.path.endswith("/models"):
            return httpx.Response(200, json={"data": [{"id": "a"}]})
        body = json.loads(request.content)
        calls.append(body["model"])
        other = "b" if body["model"] == "a" else "a"
        msg = f"The model '{body['model']}' is not loaded; currently serving '{other}'"
        return httpx.Response(404, json={"error": {"message": msg}})

    ai = install(app, None)
    ai._transport = httpx.MockTransport(handler)
    with pytest.raises(Exception):  # noqa: B017
        await ai.chat([{"role": "user", "content": "hi"}])
    assert len(calls) == 2


async def test_app_uses_background_plan_made_in_other_language(env, app):
    from pantrynanny.services import meal_combine as mc

    mc._failed.clear()
    await _plan(env, MEATBALLS, MASH)
    fake = FakeAI([json.dumps(PLAN)])
    ai = install(app, fake)
    assert await mc.prepare_upcoming(app.state.sessionmaker, ai, "Europe/Copenhagen") == 1
    sent = len(fake.requests)
    r = await _combine(env, locale="en")  # household is da
    assert r.status_code == 200 and r.json()["cached"] is True
    assert len(fake.requests) == sent
