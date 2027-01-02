"""Find saved recipes by what goes in them: "potato, tomato and ginger, but nothing Indian".

Deterministic, no AI. The asked-for ingredients are matched to recipe lines with the same rules as
the pantry (recipes.match), so English words find Danish recipes and the other way round. A rare
ingredient counts for more than garlic or onion. What to leave out (ingredients, groups such as
"shellfish", cuisines) is left out before anything is ranked. Only then is the stock looked at, for
the few best candidates.
"""

import asyncio
import math
import random
import re
import uuid
from collections import Counter, OrderedDict
from dataclasses import dataclass, field
from datetime import date, timedelta
from functools import lru_cache

from sqlalchemy import select, text
from sqlalchemy.ext.asyncio import AsyncSession

from ..models import MealPlanEntry, Recipe, RecipeIngredient
from ..recipes import match
from ..recipes.course import classify
from . import recipes as svc
from . import suggest_cache

CANDIDATES = 40  # recipes whose stock is checked when ingredients were named
SAMPLE = 120  # ... and when none were: a different handful each day
RECENT_DAYS = 10  # a dish on the plan this recently is not suggested again
MEALS = ("dinner", "lunch")
# Filed as a main course by its ingredients, but nobody means it by "dinner".
PORRIDGE = re.compile(r"grød\b|\bporridge\b|\boatmeal\b", re.I)
# A page that lists recipes, saved as if it were one.
ROUNDUP = re.compile(r"^\d+\s.*\b(?:recipes|ideas|ways|alternatives|opskrifter|ideer)\b", re.I)

# What a word for a group of foods covers. Matched as whole words or compound ends/starts.
# fmt: off
MEAT = ["kød", "oksekød", "kylling", "chicken", "beef", "pork", "svinekød", "svin", "gris", "lam",
        "lamb", "kalv", "veal", "and", "andebryst", "duck", "kalkun", "turkey", "bacon", "skinke",
        "ham", "chorizo", "pølse", "pølser", "sausage", "sausages", "pancetta", "prosciutto",
        "salami", "pepperoni", "spegepølse", "flæsk", "mørbrad", "steak", "bøf", "fars", "meat",
        "mince", "meatballs", "frikadeller", "hønsekød", "høne", "leverpostej", "lever",
        "serrano", "parmaskinke", "gelatine", "husblas"]
SHELLFISH = ["rejer", "reje", "shrimp", "shrimps", "prawn", "prawns", "musling", "muslinger",
             "mussel", "mussels", "clam", "clams", "krabbe", "crab", "hummer", "lobster",
             "jomfruhummer", "østers", "oyster", "oysters", "scallop", "scallops", "kammusling",
             "kammuslinger", "blæksprutte", "squid", "calamari", "octopus", "krebs", "krebsehaler",
             "skaldyr", "shellfish", "seafood", "rejepasta"]
FISH = ["fisk", "fish", "laks", "salmon", "torsk", "cod", "tun", "tuna", "makrel", "mackerel",
        "sild", "herring", "ørred", "trout", "rødspætte", "sej", "kuller", "haddock", "tilapia",
        "halibut", "helleflynder", "ansjos", "ansjoser", "anchovy", "anchovies", "sardin",
        "sardiner", "sardines", "mahi", "fiskesauce", "fiskesovs"]
DAIRY = ["mælk", "milk", "fløde", "cream", "ost", "cheese", "smør", "butter", "yoghurt", "yogurt",
         "skyr", "parmesan", "feta", "mozzarella", "ricotta", "mascarpone", "kærnemælk", "creme",
         "halloumi", "paneer", "ghee"]
GLUTEN = ["hvedemel", "mel", "flour", "wheat", "pasta", "spaghetti", "penne", "fusilli", "macaroni",
          "makaroni", "lasagne", "lasagneplader", "lasagna", "gnocchi", "tagliatelle", "brød",
          "bread", "baguette", "ciabatta", "toast", "bun", "buns", "bolle", "boller", "pita",
          "burgerboller", "pitabrød",
          "naan", "tortilla", "tortillas", "wraps", "fladbrød", "bulgur",
          "couscous", "rasp", "breadcrumbs", "panko", "croutoner", "croutons", "nudler", "noodles",
          "ramen", "udon", "byg", "perlebyg", "barley", "rug", "rugbrød", "rye", "seitan",
          "speltmel", "spelt", "durum", "pizzadej", "tærtedej", "butterdej", "filodej", "dough"]
GROUPS: dict[str, list[str]] = {
    "shellfish": SHELLFISH, "skaldyr": SHELLFISH, "seafood": SHELLFISH + FISH,
    "fish": FISH, "fisk": FISH, "meat": MEAT, "kød": MEAT,
    "pork": ["svinekød", "svin", "gris", "pork", "bacon", "skinke", "ham", "chorizo", "pancetta",
             "prosciutto", "salami", "pepperoni", "spegepølse", "flæsk", "medister", "serrano",
             "parmaskinke", "svinemørbrad", "nakkefilet", "ribs", "ribbensteg", "pulled pork"],
    "nuts": ["nødder", "nuts", "nut", "mandel", "mandler", "almond", "almonds", "cashew",
             "cashews", "cashewnødder", "valnød", "valnødder", "walnut", "walnuts", "hasselnød",
             "hasselnødder", "hazelnut", "hazelnuts", "pekannødder", "pecan", "pecans",
             "pistacie", "pistacienødder", "pistachio", "pistachios", "macadamia", "marcipan"],
    "peanuts": ["peanut", "peanuts", "jordnød", "jordnødder", "peanutbutter", "jordnøddesmør",
                "satay"],
    "dairy": DAIRY, "mejeriprodukter": DAIRY,
    "mushrooms": ["champignon", "champignoner", "svampe", "svamp", "mushroom", "mushrooms",
                  "portobello", "shiitake", "kantareller", "østershatte", "karl johan", "porcini"],
    "eggs": ["æg", "egg", "eggs", "æggeblomme", "æggehvide", "mayonnaise"],
    "gluten": GLUTEN,
}
GROUP_ALIAS = {
    "svinekød": "pork", "svin": "pork", "gris": "pork", "nødder": "nuts", "nut": "nuts",
    "peanut": "peanuts", "jordnødder": "peanuts", "jordnød": "peanuts", "svampe": "mushrooms",
    "champignon": "mushrooms", "champignons": "mushrooms", "mushroom": "mushrooms",
    "egg": "eggs", "æg": "eggs", "milk": "dairy", "mælk": "dairy", "lactose": "dairy",
    "laktose": "dairy",
}
DIETS = {
    "vegetarian": MEAT + FISH + SHELLFISH,
    "vegan": MEAT + FISH + SHELLFISH + DAIRY + ["æg", "egg", "eggs", "honning", "honey"],
    "pescatarian": MEAT,
}
# Asked for by its plain name, a meat or fish is any cut of it in either language: "chicken" is
# kyllingefilet and chicken thighs too. Stock, sauce and plant versions are not the food itself.
CUTS = [
    re.compile(rf"(?<!\w)(?:{words})(?!\w)")
    for words in (
        r"kylling\w*|chicken", r"okse\w*|beef", r"svin|svine\w+|pork", r"lam|lamm\w+|lamb",
        r"kalkun\w*|turkey", r"laks\w*|salmon", r"torsk\w*|cod", r"tun|tunfisk\w*|tuna",
        r"reje\w*|shrimps?|prawns?",
    )
]
NOT_A_CUT = re.compile(
    r"bouillon|stock|broth|fond|sauce|sovs|suppe|krydderi|seasoning|powder|pulver|fedt|(?<!\w)fat(?!\w)"
    r"|lever|liver|(?<!\w)(?:vegan|vegansk|plant|plante\w*|mock)(?!\w)|-?fri(?!\w)|-style"
)
# Plant versions of an animal food: "vegan butter" is not dairy, "coconut milk" is not milk.
PLANT = ("vegan", "vegansk", "veganske", "plant", "plante", "coconut", "kokos", "almond", "mandel",
         "oat", "havre", "soy", "soja", "peanut", "cashew", "cocoa", "kakao", "tofu", "rice", "ris",
         "nut", "butternut", "cream of tartar")
# ... and what makes flour, pasta or a tortilla one without gluten.
NO_GLUTEN = ("glutenfri", "glutenfrit", "glutenfrie", "gluten-free", "gluten free", "corn", "majs",
             "rice", "ris", "almond", "mandel", "coconut", "kokos", "chickpea", "kikærte", "oat",
             "havre", "buckwheat", "boghvede", "tapioca", "cassava", "quinoa", "lentil", "glass")
# How a cuisine shows: a tag or a title word, or an ingredient that settles it.
CUISINES: dict[str, tuple[list[str], list[str]]] = {
    "indian": (["indian", "indisk", "curry", "karry", "masala", "dal", "daal", "dahl", "dhal",
                "tikka", "korma", "biryani", "tandoori", "paneer", "rajma", "chana", "raita",
                "naan", "samosa", "samosas", "vindaloo", "jalfrezi", "aloo", "gobi", "chutney",
                "pakora", "kitchari", "lassi"],
               ["garam masala", "curry powder", "karry", "curry", "ghee", "tikka", "madras"]),
    "italian": (["italian", "italiensk", "pasta", "risotto", "lasagne", "lasagna", "gnocchi",
                 "pizza", "minestrone", "bolognese", "carbonara", "pesto"], []),
    "mexican": (["mexican", "mexicansk", "tex-mex", "taco", "tacos", "burrito", "burritos",
                 "enchilada", "enchiladas", "quesadilla", "quesadillas", "fajita", "fajitas",
                 "nachos", "chili con carne"], []),
    "thai": (["thai", "thailandsk", "pad thai", "tom kha", "tom yum"], ["thai curry"]),
    "chinese": (["chinese", "kinesisk", "chow mein", "kung pao", "szechuan", "sichuan"], []),
    "japanese": (["japanese", "japansk", "sushi", "ramen", "teriyaki", "miso", "udon"], []),
    "korean": (["korean", "koreansk", "kimchi", "bibimbap", "bulgogi", "jjigae", "tteokbokki"],
               ["gochujang", "gochugaru"]),
    "vietnamese": (["vietnamese", "vietnamesisk", "pho", "banh"], []),
    "greek": (["greek", "græsk", "moussaka", "souvlaki", "tzatziki", "gyro", "gyros"], []),
    "spanish": (["spanish", "spansk", "tapas", "paella", "tortilla de", "gazpacho"], []),
    "french": (["french", "fransk", "franske", "ratatouille", "quiche", "coq au vin"], []),
    "middle eastern": (["middle eastern", "middle-eastern", "mellemøstens", "mellemøstlig",
                        "lebanese", "moroccan", "marokkansk", "shakshuka", "falafel", "hummus",
                        "tagine", "mujadara"], []),
    "danish": (["danish", "dansk", "mormormad", "frikadeller", "smørrebrød", "stegt flæsk"], []),
    "american": (["american", "amerikansk", "burger", "burgers", "bbq"], []),
}
CUISINES["asian"] = (
    ["asian", "asiatisk", "stir-fry", "stir fry", "wok"]
    + [w for c in ("thai", "chinese", "japanese", "korean", "vietnamese") for w in CUISINES[c][0]],
    ["gochujang", "gochugaru"],
)
CUISINES["mediterranean"] = (
    ["mediterranean", "middelhavs", "middelhavsmad"]
    + [w for c in ("italian", "greek", "spanish", "middle eastern") for w in CUISINES[c][0]], [])
# Words of a request that are never an ingredient in it, though some recipe line says them.
NOT_FOOD = frozenset(
    """
    i a an and or the of to in on for with we you my me it is that this some stuff thing things put
    make cook eat want have got need like should could would can what which how when not no dont
    don t ve ll re s dinner lunch breakfast meal food dish recipe recipes tonight today quick easy
    good nice something anything else only use using left leftover leftovers fridge pantry kids
    family people minutes hour time more less add fresh small large big hot cold warm
    jeg du vi en et og eller til med på af er det den der har kan skal vil hvad noget nogle lidt
    mad ret opskrift aftensmad frokost morgenmad lave spise hurtig nem god bruge køleskab i dag
    aften ikke uden mere indian italian mexican thai asian chinese greek spanish french danish
    japanese korean indisk italiensk mexicansk
    """.split()  # noqa: SIM905
)
# fmt: on


@dataclass(frozen=True, slots=True)
class Row:
    id: uuid.UUID
    title: str
    tags: list[str]
    categories: list[str]
    servings: int
    minutes: int | None
    course: str | None
    names: list[str]  # the ingredient of each line, read
    raws: list[str]  # ... and as written


@dataclass(slots=True)
class Found:
    place: int
    row: Row
    matched: list[str]
    weight: float
    missing: list[str] = field(default_factory=list)
    in_house: int = 0
    liked: float = 0.0
    disliked: int = 0


@dataclass(slots=True)
class Result:
    understood: list[str]
    refused: list[str]  # asked for, but among what is never to be served
    left_out: int
    total: int
    found: list[Found]


@lru_cache(maxsize=50_000)
def _variants(name: str) -> tuple[tuple[str, ...], ...]:
    return tuple(tuple(v) for v in match._variants(name))


def _near(a: str, b: str) -> bool:
    """Cheap first look: two head words that can never agree share no beginning."""
    return a[:3] in b or b[:3] in a


@lru_cache(maxsize=200_000)
def _is(line: str, asked: str) -> bool:
    """Whether a recipe line's ingredient is the asked-for one."""
    return any(
        _near(a[-1], b[-1]) and match._token_score(list(a), list(b)) >= 0.5
        for a in _variants(line)
        for b in _variants(asked)
    )


@lru_cache(maxsize=500)
def _cut(asked: str) -> re.Pattern[str] | None:
    """The cuts of a meat or fish asked for by its plain name; None for "chicken breast"."""
    return next((cut for cut in CUTS if cut.fullmatch(match.norm(asked))), None)


@lru_cache(maxsize=100_000)
def _is_cut(line: str, asked: str) -> bool:
    cut = _cut(asked)
    line = re.sub(r"\(.*?\)", " ", match.norm(line))
    return bool(cut and cut.search(line) and not NOT_A_CUT.search(line))


def _has(text: str, word: str) -> bool:
    """A whole word, or the start or end of a Danish compound for words long enough to be safe."""
    if re.search(rf"(?<!\w){re.escape(word)}(?!\w)", text):
        return True
    if len(word) < 4 or " " in word:
        return False
    return any(t.startswith(word) or t.endswith(word) for t in re.findall(r"\w+", text))


@lru_cache(maxsize=100_000)
def _contains(line: str, word: str) -> bool:
    text = match.norm(line)
    if not _has(text, word):
        return False
    excused = PLANT if word in _ANIMAL else NO_GLUTEN if word in _GLUTEN else ()
    text = re.sub(r"\(.*?\)", " ", text)  # "ramen noodles (rice noodles also work)"
    return not any(_has(text, p) for p in excused if p not in word)


_ANIMAL = frozenset(DAIRY + MEAT + FISH)
_GLUTEN = frozenset(["gluten", *GLUTEN])


def expand(word: str) -> list[str]:
    """ "shellfish" → every shellfish; "mushrooms" → champignon, ...; else the word itself."""
    word = match.norm(word)
    word = GROUP_ALIAS.get(word, word)
    return [*dict.fromkeys([word, *GROUPS.get(word, [])])]


@lru_cache(maxsize=50_000)
def _named(name: str) -> frozenset[tuple[str, ...]]:
    """What a line names, without "fresh" or "chopped", also by its stem: onions, onion."""
    keys = {tuple(t for t in v if t not in match.FILLER) or v for v in _variants(name)}
    return frozenset(keys | {(*k[:-1], match._stem(k[-1])) for k in keys})


class Book:
    """A household's recipes, read once and kept until one of them changes."""

    def __init__(self, rows: list[Row]):
        self.rows = rows
        self.names: dict[str, list[int]] = {}
        self.words: dict[str, set[int]] = {}
        self.foods: dict[str, frozenset[int]] = {}
        known: Counter[tuple[str, ...]] = Counter()
        for i, row in enumerate(rows):
            for name in dict.fromkeys(row.names):
                self.names.setdefault(name, []).append(i)
            known.update({k for n in row.names for k in _named(n) if len(k) <= 3})
            for word in set(re.findall(r"\w+", match.norm(" ".join([row.title, *row.raws])))):
                self.words.setdefault(word, set()).add(i)
        self.common = {key for key, count in known.items() if count >= 3}

    def using(self, asked: str) -> set[int]:
        found = {i for name, where in self.names.items() if _is(name, asked) for i in where}
        if _cut(asked):  # the lines too: "boneless, skinless chicken thighs" is read as "boneless"
            found |= {
                i for i, row in enumerate(self.rows) if any(_is_cut(raw, asked) for raw in row.raws)
            }
        return found

    def holding(self, barred: str) -> set[int]:
        """Recipes that name a word to leave out, in the title or a line."""
        first = barred.split()[0]
        part = len(first) >= 4 and " " not in barred
        maybe: set[int] = set()
        for word, where in self.words.items():
            if word == first or (part and (word.startswith(first) or word.endswith(first))):
                maybe |= where
        # "Pasta pesto" may be made with gluten-free pasta: there the lines decide, not the title
        titled = barred not in _GLUTEN
        return {
            i
            for i in maybe
            if any(_contains(raw, barred) for raw in self.rows[i].raws)
            or (titled and _contains(self.rows[i].title, barred))
        }

    def naming(self, word: str) -> frozenset[int]:
        """Recipes with a food or a group of foods in them, whatever language they are in."""
        word = match.norm(word)
        if word not in self.foods:
            named = [self.holding(w) for w in expand(word)]
            if GROUP_ALIAS.get(word, word) not in GROUPS:  # a group's list has both languages
                named.append(self.using(word))
            self.foods[word] = frozenset().union(*named)
        return self.foods[word]


_BOOKS: OrderedDict[uuid.UUID, tuple[str, Book]] = OrderedDict()
_VERSION = text("""
SELECT concat_ws('|',
  (SELECT count(*) || '.' || coalesce(sum(xmin::text::bigint), 0)
     FROM recipes WHERE household_id = :h),
  (SELECT count(*) || '.' || coalesce(sum(i.xmin::text::bigint), 0)
     FROM recipe_ingredients i JOIN recipes r ON r.id = i.recipe_id WHERE r.household_id = :h))
""")


async def book(session: AsyncSession, household_id: uuid.UUID) -> Book:
    version = (await session.execute(_VERSION, {"h": household_id})).scalar_one()
    kept = _BOOKS.get(household_id)
    if kept is None or kept[0] != version:
        kept = (version, await asyncio.to_thread(Book, await rows(session, household_id)))
        _BOOKS[household_id] = kept
        while len(_BOOKS) > 8:
            _BOOKS.popitem(last=False)
    _BOOKS.move_to_end(household_id)
    return kept[1]


def ingredients_in(said: str, common: set[tuple[str, ...]]) -> list[str]:
    """The ingredients a free sentence names, longest phrase first: those the saved recipes use."""
    words = [w for w in re.findall(r"[^\W\d_]+", match.norm(said))]
    out: list[str] = []
    i = 0
    while i < len(words):
        for n in (3, 2, 1):
            part = words[i : i + n]
            if len(part) < n or any(w in NOT_FOOD for w in part):
                continue
            phrase = " ".join(part)
            if _named(phrase) & common:
                if phrase not in out:
                    out.append(phrase)
                i += n
                break
        else:
            i += 1
    return out[:12]


async def rows(session: AsyncSession, household_id: uuid.UUID) -> list[Row]:
    recipes = (
        await session.execute(
            select(
                Recipe.id, Recipe.title, Recipe.tags, Recipe.categories, Recipe.servings,
                Recipe.prep_min, Recipe.cook_min,
            ).where(Recipe.household_id == household_id, Recipe.deleted_at.is_(None))
        )
    ).all()  # fmt: skip
    lines: dict[uuid.UUID, list[tuple[str, str]]] = {}
    for rid, name, raw in (
        await session.execute(
            select(RecipeIngredient.recipe_id, RecipeIngredient.name, RecipeIngredient.raw)
            .join(Recipe, Recipe.id == RecipeIngredient.recipe_id)
            .where(Recipe.household_id == household_id, Recipe.deleted_at.is_(None))
            .order_by(RecipeIngredient.recipe_id, RecipeIngredient.position)
        )
    ).all():
        lines.setdefault(rid, []).append((name, raw))
    return [
        Row(
            id=r.id,
            title=r.title,
            tags=list(r.tags or []),
            categories=list(r.categories or []),
            servings=r.servings,
            minutes=(r.prep_min or 0) + (r.cook_min or 0) or None,
            course=_course(r.title, tuple(r.tags or ()), tuple(n for n, _ in lines.get(r.id, ()))),
            names=[n for n, _ in lines.get(r.id, ())],
            raws=[raw for _, raw in lines.get(r.id, ())],
        )
        for r in recipes
    ]


@lru_cache(maxsize=20_000)
def _course(title: str, tags: tuple[str, ...], names: tuple[str, ...]) -> str | None:
    return classify(title, list(tags), list(names))


def _label(row: Row) -> str:
    return match.norm(" | ".join([row.title, *row.tags, *row.categories]))


def _cuisine(row: Row, name: str) -> bool:
    titles, settling = CUISINES.get(match.norm(name), ([match.norm(name)], []))
    label = _label(row)
    return any(re.search(rf"(?<!\w){re.escape(w)}", label) for w in titles) or any(
        _contains(line, w) for line in row.names for w in settling
    )


async def find(
    session: AsyncSession,
    household_id: uuid.UUID,
    *,
    today: date,
    said: str | None = None,
    have: list[str] | None = None,
    without: list[str] | None = None,
    cuisine: list[str] | None = None,
    not_cuisine: list[str] | None = None,
    diet: str | None = None,
    words: list[str] | None = None,
    prefer: list[str] | None = None,
    avoid: list[str] | None = None,
    courses: list[str] | None = None,
    max_minutes: int | None = None,
    skip: set[uuid.UUID] | None = None,
    limit: int = 5,
) -> Result:
    kept = await book(session, household_id)
    asked = [*(have or []), *(ingredients_in(said, kept.common) if said else [])]
    asked = list(dict.fromkeys(asked))
    barred = {w for x in without or [] for w in expand(x)} | set(DIETS.get(diet or "", []))
    refused = [
        a for a in asked
        if any(_contains(a, w) for w in barred) or any(_is(a, match.norm(x)) for x in without or [])
    ]  # fmt: skip
    asked = [a for a in asked if a not in refused]
    banned = set().union(*(kept.naming(x) for x in without or []))
    banned |= set().union(*(kept.holding(w) for w in DIETS.get(diet or "", [])))
    recent = set(
        (
            await session.execute(
                select(MealPlanEntry.recipe_id).where(
                    MealPlanEntry.household_id == household_id,
                    MealPlanEntry.recipe_id.is_not(None),
                    MealPlanEntry.day > today - timedelta(days=RECENT_DAYS),
                    MealPlanEntry.day < today,
                )
            )
        ).scalars()
    )
    wanted = [match.norm(w) for w in words or []]
    pool: list[int] = []
    left_out = 0
    for i, row in enumerate(kept.rows):
        if not row.names or row.id in recent or row.id in (skip or ()):
            continue
        if row.course not in (courses or MEALS) or ROUNDUP.search(row.title):
            continue
        if not courses and not wanted and PORRIDGE.search(row.title):
            continue
        if max_minutes and row.minutes and row.minutes > max_minutes:
            continue
        if cuisine and not any(_cuisine(row, c) for c in cuisine):
            continue
        if wanted and not any(_has(_label(row), w) for w in wanted):
            continue
        if i in banned or any(_cuisine(row, c) for c in not_cuisine or []):
            left_out += 1
            continue
        pool.append(i)
    # asked for by name, a food is welcome: "chicken and rice" in a house with little meat
    unwelcome = [
        kept.naming(x)
        for x in avoid or []
        if not any(_contains(a, w) for a in asked for w in expand(x))
    ]
    candidates = _by_ingredients(kept, pool, asked)
    if not asked and not refused:
        daily = random.Random(f"{household_id}{today}")  # noqa: S311 - variety, not secrecy
        picked = sorted(pool, key=lambda i: str(kept.rows[i].id))
        candidates = [
            Found(i, kept.rows[i], [], 0.0) for i in daily.sample(picked, min(SAMPLE, len(picked)))
        ]
    for f in candidates:
        f.liked = sum(_likes(f.row, p) for p in prefer or []) / (len(prefer or []) or 1)
        f.disliked = sum(f.place in where for where in unwelcome)
    await _stock(session, household_id, candidates)
    candidates.sort(
        key=lambda f: (-_worth(f), len(f.missing), f.row.minutes or 999, f.row.title.lower(),
                       str(f.row.id))
    )  # fmt: skip
    return Result(asked, refused, left_out, len(pool), _varied(candidates, limit))


def _worth(f: Found) -> float:
    """Using what was asked for decides; then what they like, and little to buy.

    Without ingredients the share of it in the house leads, with the same prior of two unknown
    ingredients as recipes.rank, so a roast with one line does not win for being short.
    """
    need = f.in_house + len(f.missing)
    taste = 0.15 * f.liked - 0.25 * min(f.disliked, 2)
    if f.matched:
        return f.weight + taste - 0.06 * len(f.missing)
    return f.in_house / (need + 2) + taste


def _likes(row: Row, wish: str) -> bool:
    if wish in DIETS:  # recipes are seldom tagged vegetarian; what is in them tells
        return not any(_contains(t, w) for t in (row.title, *row.raws) for w in DIETS[wish])
    return _has(_label(row), match.norm(wish))


def _by_ingredients(kept: Book, pool: list[int], asked: list[str]) -> list[Found]:
    using = {a: kept.using(a).intersection(pool) for a in asked}
    worth = {a: math.log(1 + len(pool) / (1 + len(using[a]))) for a in asked}
    whole = sum(worth.values()) or 1.0
    found = []
    for i in pool:
        if hit := [a for a in asked if i in using[a]]:
            found.append(Found(i, kept.rows[i], hit, sum(worth[a] for a in hit) / whole))
    found.sort(key=lambda f: (-f.weight, len(f.row.names), f.row.title.lower(), str(f.row.id)))
    return found[:CANDIDATES]


_PANTRIES: OrderedDict[uuid.UUID, tuple[str, match.Pantry]] = OrderedDict()


async def _pantry(session: AsyncSession, household_id: uuid.UUID) -> match.Pantry:
    """The products with what they were matched to, kept until the stock changes."""
    version = await suggest_cache.fingerprint(session, household_id)
    kept = _PANTRIES.get(household_id)
    if kept is None or kept[0] != version:
        kept = (version, await svc.pantry(session, household_id))
        _PANTRIES[household_id] = kept
        while len(_PANTRIES) > 8:
            _PANTRIES.popitem(last=False)
    _PANTRIES.move_to_end(household_id)
    return kept[1]


async def _stock(session: AsyncSession, household_id: uuid.UUID, found: list[Found]) -> None:
    """What each recipe still needs. Simpler than recipes.availability: amounts and substitutes
    are left to the recipe itself, which is opened once someone picks it."""
    pantry = await _pantry(session, household_id)
    for f in found:
        f.in_house, f.missing = 0, []
        for name in dict.fromkeys(f.row.names):
            product = pantry.best(name)
            if product is None and pantry.is_staple(name):
                continue
            # what they say they have is there, scanned or not
            if (product and product.total > 0) or any(
                _is(name, m) or _is_cut(name, m) for m in f.matched
            ):
                f.in_house += 1
            else:
                f.missing.append(name)


def _varied(found: list[Found], limit: int) -> list[Found]:
    """The best, without the same dish twice under two names ("Chili sin carne", "... (1)")."""
    out: list[Found] = []
    seen: set[str] = set()
    for f in found:
        key = re.sub(r"\W*\(?\d*\)?\W*$", "", match.norm(f.row.title))
        if key not in seen:
            seen.add(key)
            out.append(f)
        if len(out) == limit:
            break
    return out
