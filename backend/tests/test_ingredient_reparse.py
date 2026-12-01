"""Re-reading stored ingredient lines after a parser fix (``reparse-ingredients``)."""

import asyncio
from decimal import Decimal

from sqlalchemy import select

from pantrynanny.cli import main
from pantrynanny.models import Recipe, RecipeIngredient
from pantrynanny.services.ingredient_reparse import reparse


async def _stale_recipe(env, app):
    r = await env.client.post(
        "/api/recipes",
        json={
            "title": "Bowl",
            "ingredients": [{"raw": ".5 cup quinoa"}, {"raw": "2 dl mælk", "optional": True}],
        },
        headers=env.member,
    )
    assert r.status_code == 201, r.text
    # what the old parser stored for the first line
    async with app.state.sessionmaker() as s, s.begin():
        rows = (
            (await s.execute(select(RecipeIngredient).order_by(RecipeIngredient.position)))
            .scalars()
            .all()
        )
        rows[0].quantity, rows[0].unit, rows[0].name = Decimal(5), "cup", "quinoa"
    return r.json()


async def test_dry_run_counts_and_changes_nothing(env, app):
    rec = await _stale_recipe(env, app)
    async with app.state.sessionmaker() as s:
        res = await reparse(s, env.household_id, dry_run=True)
        await s.commit()
    assert (res.checked, res.changed, res.recipes) == (2, 1, 1)
    assert res.samples[0]["raw"] == ".5 cup quinoa"
    assert res.samples[0]["new"][1] == Decimal("0.5")
    after = (await env.client.get(f"/api/recipes/{rec['id']}", headers=env.member)).json()
    assert after["ingredients"][0]["quantity"] == 5
    assert after["version"] == rec["version"]


async def test_reparse_updates_only_changed_rows(env, app):
    rec = await _stale_recipe(env, app)
    async with app.state.sessionmaker() as s:
        res = await reparse(s, env.household_id)
        await s.commit()
    assert (res.changed, res.recipes) == (1, 1)
    after = (await env.client.get(f"/api/recipes/{rec['id']}", headers=env.member)).json()
    assert [i["quantity"] for i in after["ingredients"]] == [0.5, 2]
    assert after["ingredients"][1]["optional"] is True  # set by hand, kept
    assert after["version"] == rec["version"] + 1
    async with app.state.sessionmaker() as s:
        again = await reparse(s, env.household_id)
    assert again.changed == 0  # idempotent


async def test_cli_reparse_dry_run(env, app, capsys):
    await _stale_recipe(env, app)
    assert await _run_cli("reparse-ingredients", "--dry-run") == 0
    out = capsys.readouterr().out
    assert "would update 1 in 1 recipes" in out and ".5 cup quinoa" in out
    async with app.state.sessionmaker() as s:
        r = (await s.execute(select(Recipe))).scalars().one()
        assert r.ingredients[0].quantity == 5


async def _run_cli(*argv):
    return await asyncio.to_thread(main, list(argv))
