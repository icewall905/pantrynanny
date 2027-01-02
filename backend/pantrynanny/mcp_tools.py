"""Tools served to outside agents over MCP (``POST /api/mcp``).

The read-only pantry tools of the in-app assistant (``ai.tools``) plus recipe tools: list and
read recipes, and two narrow writes: ``set_recipe_tags``, for agents that label recipes (e.g.
"high-protein"), and ``set_price_estimate``, for agents that look up normal supermarket prices
for shopping items. Writes need a full-scope token. Every result is household scoped and
wrapped as untrusted data, like the assistant's tools.
"""

import json
import uuid
from collections import Counter
from dataclasses import dataclass
from datetime import UTC, datetime
from decimal import Decimal
from typing import Any, Literal

from pydantic import Field, ValidationError, field_validator
from sqlalchemy import select

from .ai import tools as ai_tools
from .ai.tools import NoArgs, ToolContext, _Args, _strip_titles, clean, wrap_untrusted
from .errors import AppError
from .models import Recipe
from .schemas.recipes import _labels
from .services import prices as price_svc
from .services import recipe_find
from .services import recipes as recipe_svc
from .services.inventory import list_inventory as inventory_views

MAX_RECIPE_CHARS = 40_000
MAX_TAGS = 20


class ToolError(Exception):
    """Reported to the agent as an MCP tool error (``isError: true``)."""


@dataclass(slots=True)
class McpContext:
    tool: ToolContext
    read_only: bool


# --------------------------------------------------------------------------- argument schemas


class ListRecipesArgs(_Args):
    query: str | None = Field(default=None, max_length=100, description="Text in title/tags")
    tag: str | None = Field(default=None, max_length=40, description="Only recipes with this tag")
    without_tag: str | None = Field(
        default=None, max_length=40, description="Only recipes WITHOUT this tag"
    )
    category: str | None = Field(default=None, max_length=40, description="Only this category")
    offset: int = Field(default=0, ge=0, le=100_000)
    limit: int = Field(default=50, ge=1, le=100)


_Course = Literal[
    "breakfast", "lunch", "dinner", "side", "dessert", "baking", "drink", "snack", "condiment"
]


class FindRecipesArgs(_Args):
    text: str | None = Field(
        default=None, max_length=500, description="What they said; ingredients are read from it"
    )
    have: list[str] = Field(
        default_factory=list, max_length=20, description="Ingredients to use, Danish or English"
    )
    without: list[str] = Field(
        default_factory=list,
        max_length=40,
        description='Ingredients or groups never to include: "mushrooms", "shellfish", "pork"',
    )
    cuisine: list[str] = Field(default_factory=list, max_length=5, description='"italian", ...')
    not_cuisine: list[str] = Field(default_factory=list, max_length=10)
    diet: Literal["vegetarian", "vegan", "pescatarian"] | None = None
    words: list[str] = Field(
        default_factory=list, max_length=10, description='Kind of dish, any of: "soup", "suppe"'
    )
    prefer: list[str] = Field(
        default_factory=list,
        max_length=10,
        description='Ranked higher, not required: a tag, or "vegetarian" / "vegan"',
    )
    avoid: list[str] = Field(
        default_factory=list,
        max_length=20,
        description='Disliked, so ranked lower but not left out: "meat", "fish"',
    )
    courses: list[_Course] = Field(
        default_factory=list, max_length=9, description="Default: dinner and lunch"
    )
    max_minutes: int | None = Field(default=None, ge=1, le=1000)
    skip: list[uuid.UUID] = Field(
        default_factory=list, max_length=50, description="Recipe ids already suggested"
    )
    limit: int = Field(default=5, ge=1, le=15)


class ListInventoryArgs(_Args):
    category: str | None = Field(
        default=None, max_length=60, description='Category name, or "none" for uncategorised'
    )
    location: str | None = Field(default=None, max_length=60, description="Location name")
    query: str | None = Field(default=None, max_length=100, description="Name/brand search")
    sort: str = Field(default="name", pattern="^(name|quantity|expiry|updated|storage|category)$")
    offset: int = Field(default=0, ge=0, le=100_000)
    limit: int = Field(default=100, ge=1, le=200)


class RecipeIdArgs(_Args):
    recipe_id: uuid.UUID = Field(description="Recipe UUID from list_recipes")


class SetTagsArgs(_Args):
    recipe_id: uuid.UUID = Field(description="Recipe UUID from list_recipes")
    add: list[str] = Field(default_factory=list, max_length=MAX_TAGS, description="Tags to add")
    remove: list[str] = Field(
        default_factory=list, max_length=MAX_TAGS, description="Tags to remove (any case)"
    )

    _clean = field_validator("add", "remove")(_labels)


class SetPriceArgs(_Args):
    name: str = Field(
        min_length=1, max_length=200, description="Item name exactly as on the shopping list"
    )
    price: Decimal = Field(
        gt=0, le=10_000, max_digits=8, decimal_places=2, description="Normal price in DKK"
    )
    per: str | None = Field(
        default=None, max_length=40, description='Pack size the price is for, e.g. "1 kg", "6 stk"'
    )


# --------------------------------------------------------------------------- tools


def _wrap(name: str, payload: Any) -> str:
    text = json.dumps(payload, ensure_ascii=False, separators=(",", ":"), default=str)
    return wrap_untrusted(name, text[:MAX_RECIPE_CHARS])


async def list_recipes(ctx: McpContext, a: ListRecipesArgs) -> str:
    stmt = recipe_svc._search(
        select(Recipe.id, Recipe.title, Recipe.servings, Recipe.tags, Recipe.categories),
        ctx.tool.household_id,
        a.query,
    )
    rows = (await ctx.tool.session.execute(stmt.order_by(Recipe.title, Recipe.id))).all()
    rows = recipe_svc.filter_labels(
        rows, [a.tag] if a.tag else None, [a.category] if a.category else None
    )
    if a.without_tag:
        skip = a.without_tag.strip().lower()
        rows = [r for r in rows if skip not in {t.lower() for t in r.tags or []}]
    page = rows[a.offset : a.offset + a.limit]
    return _wrap(
        "list_recipes",
        {
            "total": len(rows),
            "offset": a.offset,
            "returned": len(page),
            "items": [
                {
                    "id": str(r.id),
                    "title": clean(r.title, 200),
                    "servings": r.servings,
                    "tags": [clean(t, 40) for t in r.tags or []],
                    "categories": [clean(c, 40) for c in r.categories or []],
                }
                for r in page
            ],
        },
    )


async def find_recipes(ctx: McpContext, a: FindRecipesArgs) -> str:
    """Saved recipes that fit what someone has and wants, best first."""
    t = ctx.tool
    args = a.model_dump(exclude={"skip", "text"}) | {"said": a.text, "skip": set(a.skip)}
    res = await recipe_find.find(t.session, t.household_id, today=t.today, **args)
    return _wrap(
        "find_recipes",
        {
            "understood": [clean(x, 60) for x in res.understood],
            "refused": [clean(x, 60) for x in res.refused],
            "fitting": res.total,
            "left_out": res.left_out,
            "items": [
                {
                    "id": str(f.row.id),
                    "title": clean(f.row.title, 200),
                    "minutes": f.row.minutes,
                    "servings": f.row.servings,
                    "tags": [clean(x, 40) for x in f.row.tags[:8]],
                    "uses": [clean(x, 60) for x in f.matched],
                    "ingredients": [clean(x, 80) for x in f.row.raws[:30]],
                    "not_in_house": [clean(x, 60) for x in f.missing],
                }
                for f in res.found
            ],
        },
    )


def _pick(names: dict[uuid.UUID, str], want: str, what: str) -> set[uuid.UUID]:
    w = ai_tools.norm(want)
    hit = {i for i, n in names.items() if ai_tools.norm(n) == w} or {
        i for i, n in names.items() if w in ai_tools.norm(n)
    }
    if not hit:
        valid = ", ".join(sorted(clean(n, 40) for n in names.values()))
        raise ToolError(f"Unknown {what} {clean(want, 60)!r}. Valid: {valid}")
    return hit


async def list_inventory(ctx: McpContext, a: ListInventoryArgs) -> str:
    """Everything in stock, compact and paged (one row per product)."""
    t = ctx.tool
    locs, cats = await ai_tools._names(t)
    views = await inventory_views(t.session, t.household_id, q=a.query, sort=a.sort)
    if a.category is not None:
        if ai_tools.norm(a.category) in ("none", "null", "uncategorised", "uncategorized", "-"):
            views = [v for v in views if v.product.category_id not in cats]
        else:
            ids = _pick(cats, a.category, "category")
            views = [v for v in views if v.product.category_id in ids]
    if a.location is not None:
        ids = _pick(locs, a.location, "location")
        views = [
            v for v in views if any(b.quantity > 0 and b.location_id in ids for b in v.batches)
        ]
    page = views[a.offset : a.offset + a.limit]
    items = [ai_tools._item(v, locs, cats, t.today) for v in page]
    while True:  # shrink the page rather than cut the JSON at MAX_RECIPE_CHARS
        end = a.offset + len(items)
        payload = {
            "total": len(views),
            "offset": a.offset,
            "returned": len(items),
            "next_offset": end if end < len(views) else None,
            "items": items,
        }
        text = json.dumps(payload, ensure_ascii=False, separators=(",", ":"), default=str)
        if len(text) <= MAX_RECIPE_CHARS - 200 or len(items) <= 1:
            return _wrap("list_inventory", payload)
        items = items[: max(1, len(items) * 3 // 4)]


async def list_categories_and_locations(ctx: McpContext, a: NoArgs) -> str:
    locs, cats = await ai_tools._names(ctx.tool)
    return _wrap(
        "list_categories_and_locations",
        {
            "categories": sorted(clean(n, 40) for n in cats.values()),
            "locations": sorted(clean(n, 40) for n in locs.values()),
        },
    )


async def _recipe(ctx: McpContext, rid: uuid.UUID) -> Recipe:
    try:
        return await recipe_svc.get_recipe(ctx.tool.session, ctx.tool.household_id, rid)
    except AppError as e:
        raise ToolError(e.detail) from e


async def get_recipe(ctx: McpContext, a: RecipeIdArgs) -> str:
    out = recipe_svc.recipe_out(await _recipe(ctx, a.recipe_id))
    return _wrap("get_recipe", out.model_dump(mode="json", exclude={"image_url"}))


async def list_recipe_tags(ctx: McpContext, a: NoArgs) -> str:
    rows = await ctx.tool.session.scalars(
        select(Recipe.tags).where(
            Recipe.household_id == ctx.tool.household_id, Recipe.deleted_at.is_(None)
        )
    )
    counts = Counter(t for tags in rows for t in tags or [])
    items = [{"tag": clean(t, 40), "count": n} for t, n in counts.most_common()]
    return _wrap("list_recipe_tags", {"items": items})


async def set_recipe_tags(ctx: McpContext, a: SetTagsArgs) -> str:
    if ctx.read_only:
        raise ToolError("This token can only read; set_recipe_tags needs a full-scope token")
    r = await _recipe(ctx, a.recipe_id)
    drop = {t.lower() for t in a.remove}
    tags = [t for t in r.tags or [] if t.lower() not in drop]
    have = {t.lower() for t in tags}
    for t in a.add:
        if t.lower() not in have:
            have.add(t.lower())
            tags.append(t)
    if len(tags) > MAX_TAGS:
        raise ToolError(f"A recipe can have at most {MAX_TAGS} tags")
    if tags != list(r.tags or []):
        r.tags = tags
        r.version += 1
        r.updated_at = datetime.now(UTC)
        await ctx.tool.session.commit()
    return _wrap("set_recipe_tags", {"id": str(r.id), "title": clean(r.title, 200), "tags": tags})


async def set_price_estimate(ctx: McpContext, a: SetPriceArgs) -> str:
    if ctx.read_only:
        raise ToolError("This token can only read; set_price_estimate needs a full-scope token")
    per = clean(a.per, 40) if a.per else None
    row = await price_svc.set_web_price(
        ctx.tool.session, ctx.tool.household_id, a.name, a.price, per or None
    )
    if row is None:
        raise ToolError("name is empty")
    await ctx.tool.session.commit()
    kept = row.source == "verified"
    return _wrap(
        "set_price_estimate",
        {
            "name": clean(a.name, 200),
            "stored": not kept,
            "price": float(row.price),
            "source": row.source,
            **({"note": "kept the household's verified price"} if kept else {}),
        },
    )


# --------------------------------------------------------------------------- registry


@dataclass(frozen=True, slots=True)
class McpTool:
    name: str
    description: str
    args: type[_Args]
    fn: Any  # async (McpContext, args) -> str
    read_only: bool = True


def _from_assistant(t: ai_tools.Tool) -> McpTool:
    async def fn(ctx: McpContext, a: _Args) -> str:
        return wrap_untrusted(t.name, ai_tools._cap(await t.fn(ctx.tool, a)))

    return McpTool(t.name, t.description, t.args, fn)


TOOLS: dict[str, McpTool] = {
    t.name: t
    for t in (
        *(_from_assistant(t) for n, t in ai_tools.TOOLS.items() if not n.startswith("propose_")),
        McpTool(
            "list_inventory",
            "Everything in stock, one compact row per product (name, quantity, unit, quantity "
            "per location, category, next expiry), paged with offset/limit (max 200). Filter by "
            'category or location NAME (category "none" = uncategorised) and/or a search query. '
            "Use this to see the whole pantry; follow next_offset until it is null.",
            ListInventoryArgs,
            list_inventory,
        ),
        McpTool(
            "list_categories_and_locations",
            "The household's product category names and storage location names.",
            NoArgs,
            list_categories_and_locations,
        ),
        McpTool(
            "list_recipes",
            "List saved recipes (id, title, servings, tags, categories), title order, paged "
            "with offset/limit. Filter by text, tag, category, or recipes missing a tag.",
            ListRecipesArgs,
            list_recipes,
        ),
        McpTool(
            "find_recipes",
            "Find saved recipes by what goes in them: ingredients to use (Danish or English), "
            "ingredients, food groups or cuisines to leave out, diet, kind of dish, time. Best "
            "first, with ingredient lines and what is not in the house. Use this for 'what can "
            "I make with ...' and for ideas.",
            FindRecipesArgs,
            find_recipes,
        ),
        McpTool(
            "get_recipe",
            "Full recipe: description, servings, ingredient lines with quantity/unit, steps, "
            "tags, categories.",
            RecipeIdArgs,
            get_recipe,
        ),
        McpTool(
            "list_recipe_tags",
            "All tags used on saved recipes, with how many recipes have each.",
            NoArgs,
            list_recipe_tags,
        ),
        McpTool(
            "set_recipe_tags",
            "Add and/or remove tags on one recipe (case-insensitive, keeps other tags). "
            "Needs a full-scope token.",
            SetTagsArgs,
            set_recipe_tags,
            read_only=False,
        ),
        McpTool(
            "set_price_estimate",
            "Save the normal (non-offer) supermarket price, in DKK, of one shopping-list item, "
            "as found on Danish supermarket sites. Shown as an estimate; never replaces a price "
            "the household verified. Needs a full-scope token.",
            SetPriceArgs,
            set_price_estimate,
            read_only=False,
        ),
    )
}


def tool_list() -> list[dict[str, Any]]:
    out = []
    for t in TOOLS.values():
        schema = _strip_titles(t.args.model_json_schema())
        schema.setdefault("properties", {})
        schema.pop("additionalProperties", None)
        out.append(
            {
                "name": t.name,
                "description": t.description,
                "inputSchema": schema,
                "annotations": {"readOnlyHint": t.read_only, "destructiveHint": False},
            }
        )
    return out


async def call_tool(ctx: McpContext, name: str, arguments: Any) -> tuple[str, bool]:
    """Run one tool; returns (text, is_error)."""
    tool = TOOLS.get(name)
    if tool is None:
        return f"Unknown tool: {clean(name, 60)}", True
    if arguments is None:
        arguments = {}
    if not isinstance(arguments, dict):
        return "arguments must be an object", True
    try:
        args = tool.args.model_validate(arguments)
    except ValidationError as e:
        msg = "; ".join(f"{'.'.join(map(str, x['loc']))}: {x['msg']}" for x in e.errors()[:3])
        return f"Invalid arguments: {clean(msg, 300)}", True
    try:
        return await tool.fn(ctx, args), False
    except ToolError as e:
        return str(e), True
