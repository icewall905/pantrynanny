import type { RecipeSummary } from "../api/recipes";

const fold = (s: string) =>
  s.toLowerCase().normalize("NFD").replace(/[̀-ͯ]/g, "");

/** Every word of the query must appear somewhere: title, tags, course, ingredients, description,
 * source or what it uses up. `#tag` is the same as `tag`. `extra` adds e.g. translated labels. */
export function matchesRecipe(
  s: RecipeSummary,
  query: string,
  extra: string[] = [],
): boolean {
  const words = fold(query)
    .split(/\s+/)
    .map((w) => w.replace(/^#/, ""))
    .filter(Boolean);
  if (words.length === 0) return true;
  const r = s.recipe;
  const hay = fold(
    [
      r.title,
      r.description ?? "",
      r.source_name ?? "",
      r.course ?? "",
      ...r.tags,
      ...(r.categories ?? []),
      ...r.ingredients.map((i) => i.name || i.raw),
      ...s.availability.uses_expiring,
      ...extra,
    ].join("\n"),
  );
  return words.every((w) => hay.includes(w));
}

/** Distinct categories of the loaded recipes, sorted. */
export function categoriesOf(list: RecipeSummary[]): string[] {
  const seen = new Map<string, string>()
  for (const s of list) for (const c of s.recipe.categories ?? []) if (!seen.has(c.toLowerCase())) seen.set(c.toLowerCase(), c)
  return [...seen.values()].sort((a, b) => a.localeCompare(b))
}

export const inCategory = (s: RecipeSummary, cat: string | null) =>
  !cat || (s.recipe.categories ?? []).some((c) => c.toLowerCase() === cat.toLowerCase())

/** Pro-inflammatory ingredients that disqualify a recipe even when Mealie tags it anti-inflammatory:
 * cream, added sugar/syrup, processed meat, white flour, margarine. Matched on folded ingredient names
 * and the title; "sukkerærter", "sugar snap" and similar are not sugar. Keep in sync with Android RecipeFilter. */
const NOT_ANTI_INFLAMMATORY = new RegExp(
  [
    'fløde', 'cream', 'creme fraiche', 'smetana', 'mascarpone',
    'sukker(?!ært|fri|majs)', '(?<![a-zæøå])sugar(?! ?snap|-free| free)', 'flormelis', '(?<![a-zæøå])farin(?![a-zæøå])',
    'sirup', 'syrup', 'karamel', 'caramel', 'glukose', 'marshmallow',
    'bacon', 'pølse', 'sausage', 'salami', 'pepperoni', 'chorizo', 'flæsk', 'hot ?dog',
    'hvedemel', '(?<![a-zæøå])mel(?![a-zæøå])', '(?:all-purpose|plain|white|wheat) flour',
    'margarine',
  ].join('|'),
)

/** Tagged anti-inflammatory (Mealie's "Anti-Inflammatory"; spelling and dashes do not matter) and
 * free of the clearly pro-inflammatory ingredients above. */
export const isAntiInflammatory = (s: RecipeSummary) =>
  s.recipe.tags.some((t) => ['antiinflammatory', 'antiinflammatorisk'].includes(fold(t).replace(/[^a-z]/g, ''))) &&
  ![s.recipe.title, ...s.recipe.ingredients.map((i) => i.name || i.raw)].some((x) => NOT_ANTI_INFLAMMATORY.test(fold(x)))

/** Tagged high-protein ("high-protein", set by the protein agent over MCP; "Proteinrig" too). */
export const isHighProtein = (s: RecipeSummary) =>
  s.recipe.tags.some((t) => ['highprotein', 'proteinrig', 'proteinrich'].includes(fold(t).replace(/[^a-z]/g, '')))

export const PAGE_SIZE = 24;

/** Clamp `page` (0-based) and slice. */
export function pageOf<T>(items: T[], page: number, size = PAGE_SIZE) {
  const pages = Math.max(1, Math.ceil(items.length / size));
  const p = Math.min(Math.max(0, page), pages - 1);
  return { page: p, pages, items: items.slice(p * size, (p + 1) * size) };
}
