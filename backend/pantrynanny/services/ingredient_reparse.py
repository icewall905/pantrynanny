"""Read stored ingredient lines again with the current parser.

Each ingredient keeps the line as typed or imported (``raw``); quantity, unit, name and note are
derived from it when the recipe is saved. When the parser improves, recipes saved earlier keep
the old reading. Admin-triggered (``pantrynanny-admin reparse-ingredients``), never automatic:
only rows whose reading changed are written, and ``optional`` / ``product_id`` (which the
household can set by hand) are never touched.
"""

import uuid
from dataclasses import dataclass, field
from datetime import UTC, datetime

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from ..models import Recipe, RecipeIngredient
from ..recipes.parse import parse_line

FIELDS = ("name", "quantity", "unit", "note")


@dataclass
class ReparseResult:
    checked: int = 0
    changed: int = 0
    recipes: int = 0
    samples: list[dict] = field(default_factory=list)


def _reading(i: RecipeIngredient) -> tuple:
    return tuple(getattr(i, f) for f in FIELDS)


async def reparse(
    session: AsyncSession, household_id: uuid.UUID, *, dry_run: bool = False, samples: int = 20
) -> ReparseResult:
    """Re-parse every ingredient's ``raw``; write (unless ``dry_run``) the rows that differ."""
    out = ReparseResult()
    stmt = (
        select(Recipe)
        .where(Recipe.household_id == household_id, Recipe.deleted_at.is_(None))
        .order_by(Recipe.created_at, Recipe.id)
    )
    for r in (await session.execute(stmt)).scalars().all():
        touched = False
        for i in r.ingredients:
            out.checked += 1
            p = parse_line(i.raw)
            new = (p.name, p.quantity, p.unit, p.note)
            if new == _reading(i):  # Decimal("1.000") == Decimal("1"): only real changes
                continue
            out.changed += 1
            touched = True
            if len(out.samples) < samples:
                out.samples.append(
                    {"recipe": r.title, "raw": i.raw, "old": _reading(i), "new": new}
                )
            if not dry_run:
                i.name, i.quantity, i.unit, i.note = new
        if touched:
            out.recipes += 1
            if not dry_run:
                r.version = (r.version or 0) + 1
                r.updated_at = datetime.now(UTC)
    if not dry_run:
        await session.flush()
    return out
