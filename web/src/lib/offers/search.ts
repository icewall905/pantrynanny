// Offer search: Danish/English synonyms, short-word rules and one-letter typo tolerance
// (port of the Android OfferUtils.kt / ListUtils.kt).

import type { Offer } from '../../api/offers'
import { isNonFoodAisle, offerAisle } from './aisles'
import { antiInflammatoryGroup } from './antiInflammatory'
import { offerValidity, todayDay, type Day } from './dates'
import { normalize, tokenize } from './normalize'

// English (and a few everyday) words mapped to the Danish words used in the catalogue.
// An empty list means "ignore this word" ("cheap", "deal").
const SYNONYMS: Record<string, string[]> = {
  coffee: ['kaffe'],
  tea: ['te'],
  chicken: ['kylling'],
  beef: ['okse'],
  pork: ['svin', 'gris', 'flæsk'],
  mince: ['hakket'],
  minced: ['hakket'],
  meat: ['kød'],
  fish: ['fisk'],
  salmon: ['laks'],
  shrimp: ['rejer'],
  prawns: ['rejer'],
  cod: ['torsk'],
  tuna: ['tun'],
  ham: ['skinke'],
  sausage: ['pølse'],
  sausages: ['pølse'],
  bacon: ['bacon'],
  turkey: ['kalkun'],
  lamb: ['lam'],
  cheese: ['ost'],
  milk: ['mælk'],
  butter: ['smør'],
  cream: ['fløde'],
  egg: ['æg'],
  eggs: ['æg'],
  yogurt: ['yoghurt'],
  yoghurt: ['yoghurt'],
  bread: ['brød'],
  rye: ['rugbrød'],
  flour: ['mel'],
  sugar: ['sukker'],
  rice: ['ris'],
  pasta: ['pasta'],
  noodles: ['nudler'],
  oil: ['olie'],
  salt: ['salt'],
  honey: ['honning'],
  jam: ['syltetøj', 'marmelade'],
  beer: ['øl'],
  wine: ['vin'],
  soda: ['sodavand'],
  water: ['vand'],
  juice: ['juice'],
  chocolate: ['chokolade'],
  candy: ['slik'],
  sweets: ['slik'],
  crisps: ['chips'],
  nuts: ['nødder'],
  cookies: ['kiks', 'småkager'],
  cake: ['kage'],
  icecream: ['is'],
  apple: ['æble'],
  apples: ['æble'],
  banana: ['banan'],
  bananas: ['banan'],
  orange: ['appelsin'],
  lemon: ['citron'],
  tomato: ['tomat'],
  tomatoes: ['tomat'],
  potato: ['kartof'],
  potatoes: ['kartof'],
  carrot: ['gulerod', 'gulerød'],
  carrots: ['gulerød'],
  onion: ['løg'],
  onions: ['løg'],
  garlic: ['hvidløg'],
  cucumber: ['agurk'],
  lettuce: ['salat'],
  salad: ['salat'],
  pepper: ['peber'],
  mushrooms: ['champignon', 'svampe'],
  berries: ['bær'],
  strawberries: ['jordbær'],
  grapes: ['vindruer', 'druer'],
  fruit: ['frugt'],
  vegetables: ['grønt', 'grøntsager'],
  frozen: ['frost', 'frossen'],
  pizza: ['pizza'],
  diapers: ['bleer'],
  nappies: ['bleer'],
  detergent: ['vaskemiddel'],
  toothpaste: ['tandpasta'],
  soap: ['sæbe'],
  shampoo: ['shampoo'],
  toilet: ['toiletpapir'],
  cat: ['kat'],
  dog: ['hund'],
  flowers: ['blomster', 'buket'],
  candles: ['lys'],
  breakfast: ['morgenmad', 'havregryn', 'müsli'],
  oatmeal: ['havregryn'],
  oats: ['havregryn'],
  cereal: ['müsli', 'cornflakes'],
  baby: ['baby'],
  organic: ['øko', 'økologisk'],
  cheap: [],
  deal: [],
  offer: [],
}
const SYNONYM_KEYS = Object.keys(SYNONYMS)

/** True when `a` and `b` differ by at most one insertion, deletion or substitution. */
export function levenshteinWithin1(a: string, b: string): boolean {
  if (a === b) return true
  const la = a.length
  const lb = b.length
  if (Math.abs(la - lb) > 1) return false
  let i = 0
  let j = 0
  let edits = 0
  while (i < la && j < lb) {
    if (a[i] === b[j]) {
      i++
      j++
      continue
    }
    if (++edits > 1) return false
    if (la > lb) i++
    else if (lb > la) j++
    else {
      i++
      j++
    }
  }
  return edits + (la - i) + (lb - j) <= 1
}

function expandToken(token: string, fuzzy: boolean): string[] {
  let syn = Object.hasOwn(SYNONYMS, token) ? SYNONYMS[token] : undefined
  if (syn === undefined && fuzzy && token.length >= 4) {
    const key = SYNONYM_KEYS.find((k) => k.length >= 4 && levenshteinWithin1(token, k))
    if (key) syn = SYNONYMS[key]
  }
  return syn && syn.length ? [token, ...syn.map(normalize)] : [token]
}

// Short words ("ost", "øl", "is") only count at the start or end of a word in the name.
function variantMatches(variant: string, haystack: string, nameWords: string[]): boolean {
  if (!haystack.includes(variant)) return false
  if (variant.length > 3) return true
  return nameWords.some((w) => w.startsWith(variant) || w.endsWith(variant))
}

export function buildSearchIndex(
  offer: Pick<Offer, 'product_name' | 'description' | 'store_name' | 'quantity'>,
): string {
  return normalize(`${offer.product_name} ${offer.description ?? ''} ${offer.store_name} ${offer.quantity ?? ''}`)
}

/**
 * Every query token must appear (directly or via synonym); product-name hits score higher. With
 * `fuzzy`, one-letter typos match and up to half the tokens may miss. 0 = no match.
 */
export function scoreOffer(tokens: string[], nameNorm: string, haystack: string, fuzzy = false): number {
  if (tokens.length === 0) return 1
  let score = 0
  let missed = 0
  const hayWords = nameNorm.split(' ')
  for (const token of tokens) {
    const syn = Object.hasOwn(SYNONYMS, token) ? SYNONYMS[token] : undefined
    if (syn && syn.length === 0) continue
    let best = 0
    for (const variant of expandToken(token, fuzzy)) {
      if (!variantMatches(variant, haystack, hayWords)) continue
      const s = nameNorm.startsWith(variant)
        ? 6
        : nameNorm.includes(` ${variant}`)
          ? 4
          : nameNorm.includes(variant)
            ? 2
            : 1
      if (s > best) best = s
    }
    if (best === 0 && fuzzy && token.length >= 4) {
      if (
        hayWords.some(
          (w) => w.length >= 4 && (levenshteinWithin1(token, w) || levenshteinWithin1(token, w.slice(0, token.length))),
        )
      )
        best = 1
    }
    if (best === 0) {
      if (!fuzzy) return 0
      missed++
      continue
    }
    score += best
  }
  if (missed * 2 > tokens.length) return 0
  return Math.max(score, 1)
}

/** An offer with its search text precomputed, so typing stays smooth over ~1000 offers. */
export interface IndexedOffer {
  offer: Offer
  nameNorm: string
  haystack: string
  /** Aisle id (see AISLES). */
  aisle: string
  /** Anti-inflammatory group id (see ANTI_INFLAM_GROUPS), or null when the offer isn't one. */
  antiInflam: string | null
  nonFood: boolean
}

export function indexOffer(offer: Offer): IndexedOffer {
  const aisle = offerAisle(offer)
  return {
    offer,
    nameNorm: normalize(offer.product_name),
    haystack: buildSearchIndex(offer),
    aisle,
    antiInflam: antiInflammatoryGroup(offer.product_name, offer.description, aisle)?.id ?? null,
    nonFood: isNonFoodAisle(aisle),
  }
}

export function indexOffers(offers: readonly Offer[]): IndexedOffer[] {
  return offers.map(indexOffer)
}

export const POPULAR_SEARCHES: readonly string[] = [
  'kaffe',
  'kylling',
  'hakket',
  'ost',
  'laks',
  'smør',
  'æg',
  'frugt',
  'chokolade',
  'øl',
  'vin',
  'pizza',
  'is',
  'bleer',
  'vaskemiddel',
  'blomster',
]

const STOP_WORDS = new Set([
  'eller',
  'med',
  'og',
  'til',
  'fra',
  'uden',
  'dansk',
  'danske',
  'flere',
  'varianter',
  'pr',
  'stk',
  'pcs',
  'ass',
  'the',
  'for',
  'per',
  'mini',
  'maxi',
  'stor',
  'store',
  'lille',
  'gram',
  'liter',
  'pakke',
])

/** Autocomplete vocabulary: product-name words with how many offers mention them, most common first. */
export function buildVocabulary(offers: readonly IndexedOffer[]): [string, number][] {
  const counts = new Map<string, number>()
  for (const o of offers) {
    for (const w of new Set(o.nameNorm.split(' '))) {
      if (w.length < 3 || /\d/.test(w) || STOP_WORDS.has(w)) continue
      counts.set(w, (counts.get(w) ?? 0) + 1)
    }
  }
  return [...counts.entries()].sort((a, b) => b[1] - a[1])
}

export interface SearchOptions {
  /** Offers from this store first. */
  store?: string | null
  limit?: number
  fuzzy?: boolean
  today?: Day
}

/** Live offer search: current offers only, the chosen store first, then best match, then cheapest. */
export function searchOffers(offers: readonly IndexedOffer[], query: string, opts: SearchOptions = {}): Offer[] {
  const { store = null, limit = 8, fuzzy = false, today = todayDay() } = opts
  const tokens = tokenize(query)
  if (tokens.length === 0 || offers.length === 0) return []
  const hits: { offer: Offer; score: number; atStore: boolean }[] = []
  for (const o of offers) {
    if (!offerValidity(o.offer, today).live) continue
    const s = scoreOffer(tokens, o.nameNorm, o.haystack, fuzzy)
    if (s > 0)
      hits.push({
        offer: o.offer,
        score: s,
        atStore: !!store && o.offer.store_name === store,
      })
  }
  hits.sort(
    (a, b) =>
      Number(b.atStore) - Number(a.atStore) ||
      b.score - a.score ||
      (a.offer.price ?? Number.MAX_VALUE) - (b.offer.price ?? Number.MAX_VALUE),
  )
  return hits.slice(0, limit).map((h) => h.offer)
}
