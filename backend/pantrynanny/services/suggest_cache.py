"""In-process cache for "what can we make" (GET /api/recipes/suggest and GET /api/recipes).

Matching every saved recipe against the pantry is the expensive part of those lists. The result
(one availability per recipe, in title order) is kept per household, keyed by a fingerprint of
everything it depends on: recipes and their ingredient lines, products, aliases, stock lots,
approved substitutes and the household settings (staples, "expiring soon" days). Any write to
those tables changes the fingerprint, so a stale list is never served; the old entry simply
ages out. Search, tag/category/course filters, ranking, `limit` and `include` are applied to
the cached rows on every request.

The cache lives in the process: with several uvicorn workers each keeps its own copy (each
worker computes the list once per change). That is fine for a household-sized app.
"""

import asyncio
import hashlib
import time
import uuid
from collections import OrderedDict
from collections.abc import Awaitable, Callable
from dataclasses import dataclass, field
from datetime import date

from sqlalchemy import text
from sqlalchemy.ext.asyncio import AsyncSession

from ..logging import get_logger
from ..models import Recipe
from ..schemas.recipes import Availability, RecipeOut, RecipeSummary
from . import recipes as svc

log = get_logger(__name__)

# count + sum of each row's xmin (the id of the transaction that last wrote it) per table: any
# insert or update raises the sum (a newer transaction id), a delete changes the count. Cheap:
# a household's rows are read through the household index, nothing is sorted or returned.
_FINGERPRINT = text("""
SELECT concat_ws('|',
  (SELECT count(*) || '.' || coalesce(sum(xmin::text::bigint), 0)
     FROM recipes WHERE household_id = :h),
  (SELECT count(*) || '.' || coalesce(sum(i.xmin::text::bigint), 0)
     FROM recipe_ingredients i JOIN recipes r ON r.id = i.recipe_id WHERE r.household_id = :h),
  (SELECT count(*) || '.' || coalesce(sum(xmin::text::bigint), 0)
     FROM products WHERE household_id = :h),
  (SELECT count(*) || '.' || coalesce(sum(xmin::text::bigint), 0)
     FROM product_aliases WHERE household_id = :h),
  (SELECT count(*) || '.' || coalesce(sum(xmin::text::bigint), 0)
     FROM stock_batches WHERE household_id = :h),
  (SELECT count(*) || '.' || coalesce(sum(xmin::text::bigint), 0)
     FROM ingredient_substitutes WHERE household_id = :h),
  (SELECT count(*) || '.' || coalesce(sum(xmin::text::bigint), 0)
     FROM household_settings WHERE household_id = :h))
""")


async def fingerprint(session: AsyncSession, household_id: uuid.UUID) -> str:
    """Changes whenever anything the pantry matching reads for this household changes."""
    return (await session.execute(_FINGERPRINT, {"h": household_id})).scalar_one()


@dataclass(frozen=True, slots=True)
class Line:
    name: str


@dataclass(frozen=True, slots=True)
class RecipeSnap:
    """What ranking, filters and the response rows read from a recipe (no ORM object is kept
    past the request that built it)."""

    id: uuid.UUID
    version: int
    title: str
    tags: list[str]
    categories: list[str]
    course: str | None
    servings: int
    prep_min: int | None
    cook_min: int | None
    source_url: str | None
    ingredients: tuple[Line, ...]
    out: RecipeOut

    @classmethod
    def of(cls, r: Recipe) -> "RecipeSnap":
        out = svc.recipe_out(r)
        return cls(
            id=r.id,
            version=r.version,
            title=r.title,
            tags=list(r.tags or []),
            categories=list(r.categories or []),
            course=out.course,
            servings=r.servings,
            prep_min=r.prep_min,
            cook_min=r.cook_min,
            source_url=r.source_url,
            ingredients=tuple(Line(i.name) for i in r.ingredients),
            out=out,
        )


Pair = tuple[RecipeSnap, Availability]


@dataclass
class Entry:
    rows: list[Pair]  # every recipe, in list_recipes order (title, then id)
    _json: dict[tuple[str, uuid.UUID], bytes] = field(default_factory=dict)

    def row_json(self, r: RecipeSnap, a: Availability, include: str) -> bytes:
        """One response row, serialised once per entry."""
        key = (include, r.id)
        out = self._json.get(key)
        if out is None:
            if include == "summary":
                out = svc.brief(r, a).model_dump_json().encode()  # type: ignore[arg-type]
            else:
                out = RecipeSummary(recipe=r.out, availability=a).model_dump_json().encode()
            self._json[key] = out
        return out

    def body(self, pairs: list[Pair], include: str) -> bytes:
        return b"[" + b",".join(self.row_json(r, a, include) for r, a in pairs) + b"]"


# (household, fingerprint, servings, today, soon_days)
Key = tuple[uuid.UUID, str, int | None, date, int]


def etag(key: Key, params: list[tuple[str, str]]) -> str:
    """Strong validator for one response: the cache key plus every query parameter."""
    raw = repr((key, sorted(params))).encode()
    return '"' + hashlib.sha256(raw).hexdigest()[:32] + '"'


def matches(if_none_match: str | None, tag: str) -> bool:
    if not if_none_match:
        return False
    for t in if_none_match.split(","):
        t = t.strip()
        if t == "*" or t.removeprefix("W/") == tag:
            return True
    return False


class SuggestCache:
    """LRU of computed lists, one builder per key at a time (no stampede)."""

    def __init__(self, max_entries: int = 64):
        self.max_entries = max_entries
        self._entries: OrderedDict[Key, Entry] = OrderedDict()
        self._locks: dict[Key, asyncio.Lock] = {}
        self.hits = self.misses = 0

    def clear(self) -> None:
        self._entries.clear()
        self.hits = self.misses = 0

    def _get(self, key: Key) -> Entry | None:
        e = self._entries.get(key)
        if e is not None:
            self._entries.move_to_end(key)
        return e

    def _put(self, key: Key, entry: Entry) -> None:
        # entries of the same household for an older state can never be asked for again
        stale = [k for k in self._entries if k[0] == key[0] and (k[1], k[3]) != (key[1], key[3])]
        for k in stale:
            del self._entries[k]
        self._entries[key] = entry
        while len(self._entries) > self.max_entries:
            self._entries.popitem(last=False)

    async def get(self, key: Key, build: Callable[[], Awaitable[Entry]]) -> Entry:
        if (e := self._get(key)) is not None:
            self.hits += 1
            return e
        lock = self._locks.setdefault(key, asyncio.Lock())
        try:
            async with lock:
                if (e := self._get(key)) is not None:  # built while we waited
                    self.hits += 1
                    return e
                self.misses += 1
                e = await build()
                self._put(key, e)
                return e
        finally:
            if self._locks.get(key) is lock:
                del self._locks[key]


CACHE = SuggestCache()


def builder(
    session: AsyncSession,
    household_id: uuid.UUID,
    *,
    servings: int | None,
    today: date,
    soon_days: int,
) -> Callable[[], Awaitable[Entry]]:
    """Computes the entry for one key: every recipe with its availability, in title order."""

    async def build() -> Entry:
        start = time.perf_counter()
        recipes = await svc.list_recipes(session, household_id)
        products = await svc.pantry(session, household_id)
        pairs = [
            (
                RecipeSnap.of(r),
                svc.availability(r, products, servings=servings, today=today, soon_days=soon_days),
            )
            for r in recipes
        ]
        log.info(
            "suggest_cache_build",
            recipes=len(pairs),
            ms=round((time.perf_counter() - start) * 1000),
        )
        return Entry(pairs)

    return build
