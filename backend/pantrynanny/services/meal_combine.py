"""Meal plan "Komplet opskrift": the recipes planned in one meal combined into one cooking plan.

Used by the API (on request) and by the worker, which prepares the plan for every upcoming meal
with two or more recipes so it is ready when someone opens it."""

import hashlib
import time
import uuid
from datetime import UTC, date, datetime, timedelta
from decimal import Decimal
from zoneinfo import ZoneInfo

from sqlalchemy import func, select
from sqlalchemy.dialects.postgresql import insert as pg_insert
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker

from ..ai import service as ai_service
from ..ai.client import AIClient
from ..logging import get_logger
from ..models import HouseholdSettings, MealCombined, MealPlanEntry, Recipe

log = get_logger(__name__)

COMBINE_PROMPT_VERSION = 1  # bump when the combine prompt changes: invalidates cached plans
AHEAD_DAYS = 14  # the worker prepares plans for meals from today up to this many days ahead
FAILED_RETRY_S = 6 * 3600
LOCALES = ("da", "en")  # a meal the model could not combine is retried after this long

# (household, day, slot, input hash) -> monotonic time of the last failure, so a meal the model
# keeps failing on is not retried every cycle.
_failed: dict[tuple[uuid.UUID, date, str, str], float] = {}


def dish(r: Recipe, servings: int | None) -> ai_service.Dish:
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


def input_hash(pairs: list[tuple[MealPlanEntry, Recipe]], locale: str) -> str:
    parts = sorted(
        f"{r.id}:{e.servings or r.servings}:{r.updated_at.isoformat() if r.updated_at else ''}"
        for e, r in pairs
    )
    raw = "|".join(parts) + f"|{locale}|v{COMBINE_PROMPT_VERSION}"
    return hashlib.sha256(raw.encode()).hexdigest()


async def slot_pairs(
    session: AsyncSession, household_id: uuid.UUID, day: date, slot: str
) -> list[tuple[MealPlanEntry, Recipe]]:
    """The live recipes planned in one meal, in planning order (at most COMBINE_MAX_DISHES)."""
    entries = (
        (
            await session.execute(
                select(MealPlanEntry)
                .where(
                    MealPlanEntry.household_id == household_id,
                    MealPlanEntry.day == day,
                    MealPlanEntry.slot == slot,
                    MealPlanEntry.recipe_id.is_not(None),
                )
                .order_by(MealPlanEntry.created_at)
            )
        )
        .scalars()
        .all()
    )
    ids = {e.recipe_id for e in entries}
    recipes = {}
    if ids:
        rows = await session.execute(
            select(Recipe).where(
                Recipe.id.in_(ids),
                Recipe.household_id == household_id,
                Recipe.deleted_at.is_(None),
            )
        )
        recipes = {r.id: r for r in rows.scalars()}
    pairs = [(e, recipes[e.recipe_id]) for e in entries if e.recipe_id in recipes]
    return pairs[: ai_service.COMBINE_MAX_DISHES]


async def cached(
    session: AsyncSession, household_id: uuid.UUID, day: date, slot: str
) -> MealCombined | None:
    return (
        await session.execute(
            select(MealCombined).where(
                MealCombined.household_id == household_id,
                MealCombined.day == day,
                MealCombined.slot == slot,
            )
        )
    ).scalar_one_or_none()


async def generate(
    session: AsyncSession,
    ai: AIClient,
    household_id: uuid.UUID,
    day: date,
    slot: str,
    pairs: list[tuple[MealPlanEntry, Recipe]],
    locale: str,
    digest: str,
) -> tuple[dict, str | None, datetime]:
    """Ask the model, store the plan (one row per meal) and commit."""
    payload, model = await ai_service.combine_meal(
        ai, [dish(r, e.servings) for e, r in pairs], locale
    )
    values = {
        "input_hash": digest,
        "payload": payload,
        "model": model,
        "created_at": datetime.now(UTC),
    }
    await session.execute(
        pg_insert(MealCombined)
        .values(household_id=household_id, day=day, slot=slot, **values)
        .on_conflict_do_update(constraint="uq_meal_combined_slot", set_=values)
    )
    await session.commit()
    return payload, model, values["created_at"]


async def pending_meals(
    session: AsyncSession, today: date, days: int = AHEAD_DAYS
) -> list[tuple[uuid.UUID, date, str]]:
    """Meals from today on with at least two planned recipes, soonest first."""
    rows = await session.execute(
        select(MealPlanEntry.household_id, MealPlanEntry.day, MealPlanEntry.slot)
        .join(Recipe, Recipe.id == MealPlanEntry.recipe_id)
        .where(
            MealPlanEntry.day >= today,
            MealPlanEntry.day < today + timedelta(days=days),
            MealPlanEntry.cooked_at.is_(None),
            Recipe.deleted_at.is_(None),
        )
        .group_by(MealPlanEntry.household_id, MealPlanEntry.day, MealPlanEntry.slot)
        .having(func.count(func.distinct(MealPlanEntry.id)) >= 2)
        .order_by(MealPlanEntry.day, MealPlanEntry.slot)
    )
    return [(hh, d, s) for hh, d, s in rows.all()]


async def household_locale(session: AsyncSession, household_id: uuid.UUID) -> str:
    loc = await session.scalar(
        select(HouseholdSettings.locale).where(HouseholdSettings.household_id == household_id)
    )
    return loc if loc in ("da", "en") else "da"


async def prepare_upcoming(
    sm: async_sessionmaker[AsyncSession],
    ai: AIClient,
    tz: str,
    *,
    limit: int = 3,
    stop=None,
) -> int:
    """Generate missing or outdated plans for upcoming meals; at most `limit` per call (the
    model is slow, so the worker spreads the work over its cycles). Returns how many were made."""
    await ai.refresh(sm)
    if not ai.enabled or not ai.feature("recipes"):
        return 0
    today = datetime.now(ZoneInfo(tz)).date()
    async with sm() as session:
        meals = await pending_meals(session, today)
    made = attempts = 0
    now = time.monotonic()
    for key in [k for k, at in _failed.items() if now - at >= FAILED_RETRY_S]:
        del _failed[key]
    for hh, day, slot in meals:
        if attempts >= limit or (stop is not None and stop.is_set()):
            break
        async with sm() as session:
            pairs = await slot_pairs(session, hh, day, slot)
            if len(pairs) < 2:
                continue
            locale = await household_locale(session, hh)
            digest = input_hash(pairs, locale)
            row = await cached(session, hh, day, slot)
            # Up to date in any language counts: someone may have opened it in English in a
            # Danish household, and the worker must not flip it back and forth.
            if row is not None and row.input_hash in {input_hash(pairs, x) for x in LOCALES}:
                continue
            key = (hh, day, slot, digest)
            if now - _failed.get(key, -FAILED_RETRY_S) < FAILED_RETRY_S:
                continue
            attempts += 1  # failures count too: each can take minutes
            started = time.monotonic()
            try:
                await generate(session, ai, hh, day, slot, pairs, locale, digest)
            except Exception as e:  # the model failing must never stop the worker
                _failed[key] = time.monotonic()
                log.warning("meal_combine_failed", day=str(day), slot=slot, error=str(e)[:200])
                continue
            made += 1
            _failed.pop(key, None)
            log.info(
                "meal_combine_prepared",
                day=str(day),
                slot=slot,
                dishes=len(pairs),
                ms=int((time.monotonic() - started) * 1000),
            )
    return made
