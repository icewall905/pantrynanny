"""Meal plan. Planning a meal never changes stock: ingredients are only deducted when the user
cooks it and confirms the amounts (see the recipe "cook" flow)."""

import hashlib
import uuid
from datetime import UTC, date, datetime, timedelta
from decimal import Decimal

from fastapi import APIRouter, Depends, Query, Request, Response
from sqlalchemy import select
from sqlalchemy.dialects.postgresql import insert as pg_insert
from sqlalchemy.ext.asyncio import AsyncSession

from ..ai import service as ai_service
from ..ai.client import AIClient
from ..ai.schemas import MealCombinedOut, MealCombineIn
from ..db import get_session
from ..errors import AppError, not_found
from ..models import MealCombined, MealPlanEntry, Recipe
from ..schemas.recipes import MealIn, MealOut, MealPatch, PlanShoppingIn, ShoppingFromOut
from ..security import Principal, get_principal
from ..services import recipes as rsvc
from ..services.shopping import add_need, shopping_amount, sum_amounts
from .ai import member_ai

router = APIRouter(tags=["meal-plan"])


def _out(
    e: MealPlanEntry,
    recipe: Recipe | None,
    missing: int | None,
    missing_items: list[str] | None = None,
) -> MealOut:
    return MealOut(
        id=e.id,
        day=e.day,
        slot=e.slot,
        recipe_id=e.recipe_id,
        recipe_title=recipe.title if recipe else None,
        title=e.title,
        servings=e.servings,
        note=e.note,
        cooked_at=e.cooked_at,
        missing=missing,
        missing_items=missing_items,
    )


async def _entries(
    session: AsyncSession, household_id: uuid.UUID, start: date, days: int
) -> list[MealPlanEntry]:
    return list(
        (
            await session.execute(
                select(MealPlanEntry)
                .where(
                    MealPlanEntry.household_id == household_id,
                    MealPlanEntry.day >= start,
                    MealPlanEntry.day < start + timedelta(days=days),
                )
                .order_by(MealPlanEntry.day, MealPlanEntry.slot, MealPlanEntry.created_at)
            )
        )
        .scalars()
        .all()
    )


async def _recipes(session: AsyncSession, household_id: uuid.UUID, ids: set) -> dict:
    ids = {i for i in ids if i}
    if not ids:
        return {}
    rows = (
        await session.execute(
            select(Recipe).where(Recipe.id.in_(ids), Recipe.household_id == household_id)
        )
    ).scalars()
    return {r.id: r for r in rows}


async def _get(session: AsyncSession, household_id: uuid.UUID, eid: uuid.UUID) -> MealPlanEntry:
    e = (
        await session.execute(
            select(MealPlanEntry).where(
                MealPlanEntry.id == eid, MealPlanEntry.household_id == household_id
            )
        )
    ).scalar_one_or_none()
    if e is None:
        raise not_found("Meal not found")
    return e


async def _outs(
    session: AsyncSession, household_id: uuid.UUID, entries: list[MealPlanEntry]
) -> list[MealOut]:
    """Entries with what each planned recipe still lacks (count and ingredient names)."""
    recipes = await _recipes(session, household_id, {e.recipe_id for e in entries})
    products = await rsvc.pantry(session, household_id) if recipes else []
    out = []
    for e in entries:
        r = recipes.get(e.recipe_id)
        if r and not r.deleted_at:
            a = rsvc.availability(r, products, servings=e.servings)
            names = [i.ingredient.name for i in a.items if i.status == "missing"]
            out.append(_out(e, r, a.missing, names))
        else:
            out.append(_out(e, r, None))
    return out


@router.get("/meal-plan", response_model=list[MealOut])
async def list_plan(
    start: date,
    days: int = Query(default=7, ge=1, le=62),
    principal: Principal = Depends(get_principal),
    session: AsyncSession = Depends(get_session),
):
    entries = await _entries(session, principal.household_id, start, days)
    return await _outs(session, principal.household_id, entries)


@router.post("/meal-plan", response_model=MealOut, status_code=201)
async def add_meal(
    body: MealIn,
    principal: Principal = Depends(get_principal),
    session: AsyncSession = Depends(get_session),
):
    if body.recipe_id:
        await rsvc.get_recipe(session, principal.household_id, body.recipe_id)
    elif not (body.title and body.title.strip()):
        raise AppError(422, "validation_error", "recipe_id or title is required")
    e = MealPlanEntry(household_id=principal.household_id, **body.model_dump())
    session.add(e)
    await session.commit()
    return (await _outs(session, principal.household_id, [e]))[0]


@router.patch("/meal-plan/{eid}", response_model=MealOut)
async def patch_meal(
    eid: uuid.UUID,
    body: MealPatch,
    principal: Principal = Depends(get_principal),
    session: AsyncSession = Depends(get_session),
):
    e = await _get(session, principal.household_id, eid)
    sent = body.model_fields_set
    for f in ("day", "slot", "servings", "note", "title"):
        if f in sent and (getattr(body, f) is not None or f in ("note", "servings", "title")):
            setattr(e, f, getattr(body, f))
    if "recipe_id" in sent:
        if body.recipe_id is not None:
            await rsvc.get_recipe(session, principal.household_id, body.recipe_id)
        elif not ((body.title if "title" in sent else e.title) or "").strip():
            raise AppError(422, "validation_error", "recipe_id or title is required")
        e.recipe_id = body.recipe_id
    if "cooked" in sent and body.cooked is not None:
        e.cooked_at = datetime.now(UTC) if body.cooked else None
    e.updated_at = datetime.now(UTC)
    await session.commit()
    return (await _outs(session, principal.household_id, [e]))[0]


@router.delete("/meal-plan/{eid}", status_code=204)
async def delete_meal(
    eid: uuid.UUID,
    principal: Principal = Depends(get_principal),
    session: AsyncSession = Depends(get_session),
):
    e = await _get(session, principal.household_id, eid)
    await session.delete(e)
    await session.commit()
    return Response(status_code=204)


@router.post("/meal-plan/shopping", response_model=ShoppingFromOut)
async def plan_to_shopping(
    body: PlanShoppingIn,
    request: Request,
    principal: Principal = Depends(get_principal),
    session: AsyncSession = Depends(get_session),
):
    """Put everything the planned (not yet cooked) recipes need but the house lacks on the list.
    Needs are summed per product across meals before comparing with stock."""
    hh = principal.household_id
    entries = [e for e in await _entries(session, hh, body.start, body.days) if not e.cooked_at]
    recipes = await _recipes(session, hh, {e.recipe_id for e in entries})
    products = await rsvc.pantry(session, hh)
    by_product: dict = {}
    by_name: list[tuple[str, tuple | None, str]] = []  # (name, amount, recipe title)
    for e in entries:
        r = recipes.get(e.recipe_id)
        if not r or r.deleted_at:
            continue
        a = rsvc.availability(r, products, servings=e.servings)
        for it in a.items:
            if it.status in ("staple", "optional") or it.ingredient.optional:
                continue
            if it.product:
                need = it.need if it.need is not None else Decimal(1)
                cur = by_product.setdefault(it.product.id, [it.product, Decimal(0), []])
                cur[1] += need
                cur[2].append(r.title)
            elif it.status == "missing":
                ing = it.ingredient
                qty = (
                    ing.quantity * Decimal(a.servings) / Decimal(r.servings or 1)
                    if ing.quantity is not None
                    else None
                )
                by_name.append((ing.name, shopping_amount(qty, ing.unit), r.title))
    added: list[str] = []
    skipped: list[str] = []
    for pid, (p, need, titles) in by_product.items():
        short = need - p.total_quantity
        if short <= 0:
            skipped.append(p.name)
            continue
        qty = max(Decimal(1), short.to_integral_value(rounding="ROUND_UP"))
        _, how = await add_need(
            session,
            hh,
            name=p.name,
            product_id=pid,
            amount=(qty, p.stock_unit),
            note=", ".join(dict.fromkeys(titles))[:500],
        )
        (skipped if how == "already" else added).append(p.name)
    # same-named lines (also across recipes) become one item with the amounts summed
    grouped: dict[str, list] = {}
    for name, amount, title in by_name:
        g = grouped.setdefault(name.lower(), [name, [], []])
        g[1].append(amount)
        g[2].append(title)
    for name, amounts, titles in grouped.values():
        note = ", ".join(dict.fromkeys(titles))[:500]
        hows = [
            (await add_need(session, hh, name=name, amount=amt, note=note))[1]
            for amt in sum_amounts(amounts)
        ]
        (skipped if hows and all(h == "already" for h in hows) else added).append(name)
    await session.commit()
    return ShoppingFromOut(added=added, skipped=skipped)


def _dish(r: Recipe, servings: int | None) -> ai_service.Dish:
    """The recipe with ingredient amounts scaled to the planned servings."""
    servings = servings or r.servings or 1
    factor = Decimal(servings) / Decimal(r.servings or 1)
    return ai_service.Dish(
        title=r.title,
        servings=servings,
        prep_min=r.prep_min,
        cook_min=r.cook_min,
        ingredients=[
            (
                i.name,
                float(i.quantity * factor) if i.quantity is not None else None,
                i.unit,
                i.note,
                i.optional,
            )
            for i in r.ingredients
        ],
        steps=list(r.instructions or []),
    )


COMBINE_PROMPT_VERSION = 1  # bump when the combine prompt changes: invalidates cached plans


def _combine_hash(pairs: list[tuple[MealPlanEntry, Recipe]], locale: str) -> str:
    parts = sorted(
        f"{r.id}:{e.servings or r.servings}:{r.updated_at.isoformat() if r.updated_at else ''}"
        for e, r in pairs
    )
    raw = "|".join(parts) + f"|{locale}|v{COMBINE_PROMPT_VERSION}"
    return hashlib.sha256(raw.encode()).hexdigest()


def _combined_out(row: MealCombined, cached: bool) -> MealCombinedOut:
    return MealCombinedOut(
        day=row.day,
        slot=row.slot,
        model=row.model,
        cached=cached,
        created_at=row.created_at,
        **row.payload,
    )


@router.post("/meal-plan/combine", response_model=MealCombinedOut)
async def combine_meal(
    body: MealCombineIn,
    dep: tuple[Principal, AIClient] = Depends(member_ai("recipes")),
    session: AsyncSession = Depends(get_session),
):
    """One coordinated cooking plan (merged ingredients, shared timeline) for the recipes
    planned in one slot. Cached per slot; regenerated when the recipes or servings change."""
    principal, ai = dep
    hh = principal.household_id
    entries = [e for e in await _entries(session, hh, body.day, 1) if e.slot == body.slot]
    recipes = await _recipes(session, hh, {e.recipe_id for e in entries})
    pairs = [
        (e, recipes[e.recipe_id])
        for e in entries
        if e.recipe_id in recipes and not recipes[e.recipe_id].deleted_at
    ]
    if len(pairs) < 2:
        raise AppError(400, "not_enough_recipes", "The meal needs at least two recipes to combine")
    pairs = pairs[: ai_service.COMBINE_MAX_DISHES]
    digest = _combine_hash(pairs, body.locale)
    row = (
        await session.execute(
            select(MealCombined).where(
                MealCombined.household_id == hh,
                MealCombined.day == body.day,
                MealCombined.slot == body.slot,
            )
        )
    ).scalar_one_or_none()
    if row is not None and row.input_hash == digest and not body.refresh:
        return _combined_out(row, cached=True)
    payload, model = await ai_service.combine_meal(
        ai, [_dish(r, e.servings) for e, r in pairs], body.locale
    )
    values = {
        "input_hash": digest,
        "payload": payload,
        "model": model,
        "created_at": datetime.now(UTC),
    }
    await session.execute(
        pg_insert(MealCombined)
        .values(household_id=hh, day=body.day, slot=body.slot, **values)
        .on_conflict_do_update(constraint="uq_meal_combined_slot", set_=values)
    )
    await session.commit()
    return MealCombinedOut(
        day=body.day,
        slot=body.slot,
        model=model,
        cached=False,
        created_at=values["created_at"],
        **payload,
    )
