import { describe, expect, it } from 'vitest'
import type { Offer } from '../../api/offers'
import { dealAsOffer, toNumber } from '../../api/offers'
import {
  AISLE_BY_ID,
  AISLES_WALKING_ORDER,
  ALL_AISLES,
  ANTI_INFLAM_BY_ID,
  ANTI_INFLAM_GROUPS,
  ICONS,
  aisleName,
  aisleRank,
  bestUnitPrice,
  classifyAisle,
  dateWindow,
  dayOf,
  filterOffers,
  DEFAULT_BROWSE_FILTERS,
  formatDay,
  formatKr,
  hiddenKey,
  hsvToHex,
  iconAisle,
  indexOffers,
  isHidden,
  isNewOffer,
  langOf,
  levenshteinWithin1,
  normalize,
  offerAisle,
  parseInstant,
  relativeAge,
  relativeAgeText,
  scoreOffer,
  storeColor,
  todayDay,
  tokenize,
  validity,
  validityText,
} from './index'

let n = 0
function mkOffer(p: Partial<Offer> = {}): Offer {
  return {
    id: `o${n++}`,
    offer_id: null,
    store_name: '',
    product_name: '',
    description: null,
    price: null,
    quantity: null,
    validity_start: null,
    validity_end: null,
    created_at: null,
    image_url: null,
    logo_url: null,
    price_per_kg: null,
    price_per_l: null,
    price_per_can: null,
    price_per_item: null,
    ai_aisle: null,
    ...p,
  }
}

const today = '2026-11-08'

describe('normalize / search', () => {
  it('keeps Danish letters and strips accents', () => {
    expect(normalize('ØKOLOGISKE Æg, Crème!')).toBe('økologiske æg creme')
    expect(normalize('Café')).toBe('cafe')
    expect(normalize('Blåbær')).toBe('blåbær')
  })

  it('uses synonyms and the short-word rule', () => {
    const idx = indexOffers([
      mkOffer({ product_name: 'BKI Extra kaffe', store_name: 'Lidl' }),
      mkOffer({ product_name: 'Postej', store_name: 'Netto' }),
    ])
    expect(scoreOffer(tokenize('coffee'), idx[0].nameNorm, idx[0].haystack)).toBeGreaterThan(0)
    expect(scoreOffer(tokenize('ost'), idx[1].nameNorm, idx[1].haystack)).toBe(0)
  })

  it('tolerates typos when fuzzy', () => {
    const [idx] = indexOffers([mkOffer({ product_name: 'Kyllingebryst', store_name: 'Netto' })])
    expect(scoreOffer(tokenize('kyllimg'), idx.nameNorm, idx.haystack)).toBe(0)
    expect(scoreOffer(tokenize('kyllimg'), idx.nameNorm, idx.haystack, true)).toBeGreaterThan(0)
    const [coffee] = indexOffers([mkOffer({ product_name: 'Kaffe', store_name: 'Lidl' })])
    expect(scoreOffer(tokenize('cofee'), coffee.nameNorm, coffee.haystack, true)).toBeGreaterThan(0)
    expect(levenshteinWithin1('mælk', 'mæk')).toBe(true)
    expect(levenshteinWithin1('mælk', 'mk')).toBe(false)
  })
})

describe('dates', () => {
  it('reads offer days in Copenhagen time', () => {
    expect(dayOf('2026-12-04T23:00:00+00:00')).toBe('2026-12-05')
    expect(dayOf('2026-12-05T00:00:00+01:00')).toBe('2026-12-05')
    expect(dayOf('2026-12-04 23:00:00+00')).toBe('2026-12-05')
    expect(dayOf('2026-12-05')).toBe('2026-12-05')
    expect(dayOf('2026-12-05T00:00:00.000Z')).toBe('2026-12-05')
    expect(dayOf('2026-07-04T22:00:00+00:00')).toBe('2026-07-05')
    expect(dayOf('2026-12-04T23:00:00+00:00', 'UTC')).toBe('2026-12-04')
    expect(dayOf('2026-12-04T23:00:00')).toBe('2026-12-04')
    expect(dayOf('nonsense-date')).toBeNull()
    expect(dayOf('2026-02-30')).toBeNull()
    expect(dayOf(null)).toBeNull()
  })

  it('treats an offer ending Dec 5 (sent as UTC the evening before) as live on Dec 5', () => {
    const v = validity(null, '2026-12-04T23:00:00+00:00', '2026-12-05')
    expect(v.label).toEqual({ kind: 'lastDay' })
    expect(v.ended).toBe(false)
    expect(validity(null, '2026-12-04T23:00:00+00:00', '2026-12-06').ended).toBe(true)
  })

  it('today is the Copenhagen day', () => {
    expect(todayDay(new Date('2026-12-04T23:30:00Z'))).toBe('2026-12-05')
    expect(todayDay(new Date('2026-07-04T21:30:00Z'))).toBe('2026-07-04')
  })

  it('labels validity', () => {
    expect(validity('2026-11-01T00:00:00.000Z', '2026-11-08T00:00:00.000Z', today).label).toEqual({ kind: 'lastDay' })
    expect(validity('2026-11-09T00:00:00.000Z', '2026-11-15T00:00:00.000Z', today).label).toEqual({
      kind: 'startsTomorrow',
    })
    expect(validity(null, '2026-11-07T00:00:00.000Z', today).daysLeft).toBeLessThan(0)
    expect(validity(null, '2026-11-11', today).label).toEqual({ kind: 'daysLeft', days: 3 })
    expect(validity('2026-11-11', null, today).label).toEqual({ kind: 'startsOn', date: '2026-11-11' })
    expect(validity('2026-11-20', null, today).label).toEqual({ kind: 'startsDate', date: '2026-11-20' })
    expect(validity(null, '2026-11-20', today).label).toEqual({ kind: 'until', date: '2026-11-20' })
    expect(validity(null, '2027-02-01', today).label).toEqual({ kind: 'longRunning' })
    expect(validity(null, '2026-11-09', today).tone).toBe('urgent')
    expect(validity(null, '2026-11-10', today).endsSoon).toBe(true)
    expect(validity('2026-11-09', '2026-11-10', today).endsSoon).toBe(false)
  })

  it('date windows run Monday–Sunday', () => {
    // 2026-11-08 is a Sunday
    expect(dateWindow('week', today)).toEqual([today, '2026-11-08'])
    expect(dateWindow('next', today)).toEqual(['2026-11-09', '2026-11-15'])
    expect(dateWindow('week', '2026-11-04')).toEqual(['2026-11-04', '2026-11-08'])
    expect(dateWindow('any', today)).toBeNull()
  })

  it('parses offsets and relative ages', () => {
    const now = Date.parse('2026-11-08T12:00:00Z')
    expect(relativeAge('2026-11-08T10:00:00+00:00', now)).toEqual({ kind: 'hours', n: 2 })
    expect(relativeAge('2026-11-08T11:00:00+01:00', now)).toEqual({ kind: 'hours', n: 2 })
    expect(relativeAge('2026-11-08T11:55:00Z', now)).toEqual({ kind: 'minutes', n: 5 })
    expect(relativeAge('2026-11-05T12:00:00Z', now)).toEqual({ kind: 'days', n: 3 })
    expect(relativeAge('garbage', now)).toBeNull()
    expect(isNewOffer({ created_at: '2026-11-08T01:00:00+01:00' }, 48, now)).toBe(true)
    expect(isNewOffer({ created_at: '2026-11-01T00:00:00+01:00' }, 48, now)).toBe(false)
    expect(parseInstant('2026-11-08T01:00:00.123+01:00')).toBe(Date.parse('2026-11-08T00:00:00.123Z'))
    expect(parseInstant('2026-11-08T01:00:00+0100')).toBe(Date.parse('2026-11-08T00:00:00Z'))
    expect(relativeAgeText({ kind: 'hours', n: 2 })).toEqual({ key: 'offerText.age.hours', values: { count: 2 } })
  })

  it('turns labels into i18n keys with formatted dates', () => {
    expect(validityText({ kind: 'none' }, 'da')).toBeNull()
    expect(validityText({ kind: 'lastDay' }, 'en')).toEqual({ key: 'offerText.validity.lastDay' })
    expect(validityText({ kind: 'daysLeft', days: 3 }, 'da')).toEqual({
      key: 'offerText.validity.daysLeft',
      values: { count: 3 },
    })
    expect(validityText({ kind: 'until', date: '2026-11-20' }, 'en')?.values?.date).toBe('20 Nov')
    expect(formatDay('2026-11-20', 'da')).toMatch(/^20\. nov/)
    expect(validityText({ kind: 'startsOn', date: '2026-11-12' }, 'en')?.values?.day).toBe('Thu')
    expect(langOf('en-GB')).toBe('en')
    expect(langOf('de')).toBe('da')
  })
})

describe('aisles, icons, stores', () => {
  it('classifies aisles', () => {
    expect(classifyAisle('Skæreost 45+')).toBe('dairy')
    expect(classifyAisle('Hakket oksekød')).toBe('meat')
    expect(classifyAisle('Rystekugle')).toBe('other')
    expect(classifyAisle('Rystekugle', 'fish')).toBe('fish')
    expect(classifyAisle('Rystekugle', 'nonsense')).toBe('other')
    expect(offerAisle(mkOffer({ product_name: 'Toiletpapir' }))).toBe('household')
  })

  it('has a walking order and both languages', () => {
    expect(new Set(ALL_AISLES.map((a) => a.order)).size).toBe(ALL_AISLES.length)
    expect(AISLES_WALKING_ORDER.slice(0, 3).map((a) => a.id)).toEqual(['produce', 'bakery', 'meat'])
    expect(AISLES_WALKING_ORDER.at(-1)?.id).toBe('other')
    expect(aisleName('dairy', 'da')).toBe('Mejeri & æg')
    expect(aisleName(AISLE_BY_ID.dairy, 'en')).toBe('Dairy & eggs')
    expect(aisleRank('produce')).toBe(0)
    expect(aisleRank('produce')).toBeLessThan(aisleRank('frozen'))
    expect(aisleRank('nope')).toBe(99)
    expect(aisleRank(null)).toBe(99)
  })

  it('maps icons to aisles', () => {
    expect(ICONS.length).toBe(64)
    expect(iconAisle('🧊')).toBe('frozen')
    expect(iconAisle('🗑️')).toBe('household')
    expect(iconAisle('❓')).toBeNull()
    expect(iconAisle(null)).toBeNull()
    for (const i of ICONS) expect(AISLE_BY_ID[i.aisle]).toBeDefined()
  })

  it('colours stores', () => {
    expect(storeColor('Netto')).toBe('#facc15')
    expect(storeColor('Some Shop')).toBe(storeColor('some shop '))
    expect(storeColor('Some Shop')).toMatch(/^#[0-9a-f]{6}$/)
    expect(hsvToHex(0, 1, 1)).toBe('#ff0000')
    expect(hsvToHex(240, 1, 1)).toBe('#0000ff')
  })

  it('unit price and kroner', () => {
    expect(bestUnitPrice(mkOffer({ price: 16, price_per_kg: 96 }))).toEqual({ value: 96, unit: 'kg' })
    expect(bestUnitPrice(mkOffer({ price: 20, price_per_item: 5 }))).toEqual({ value: 5, unit: 'stk' })
    expect(bestUnitPrice(mkOffer({ price: 20, price_per_item: 20 }))).toBeNull()
    expect(formatKr(12.5)).toBe('12,50')
    expect(formatKr(12)).toBe('12')
    expect(formatKr(null)).toBe('–')
  })

  it('non-food and anti-inflammatory flags on indexed offers', () => {
    const [paper, water, salmon, bacon] = indexOffers(
      ['Toiletpapir', 'Kildevand', 'Laksefileter', 'Bacon i skiver'].map((product_name) => mkOffer({ product_name })),
    )
    expect(paper.nonFood).toBe(true)
    expect(water.nonFood).toBe(false)
    expect(salmon.antiInflam).toBe('fish')
    expect(bacon.antiInflam).toBeNull()
    expect(ANTI_INFLAM_BY_ID.fish.nameDa).toBe('Fisk & skaldyr')
    expect(ANTI_INFLAM_GROUPS.every((g) => g.whyDa !== g.whyEn)).toBe(true)
  })
})

describe('api helpers', () => {
  it('reads LifeHub numerics and deals', () => {
    expect(toNumber('39.95')).toBe(39.95)
    expect(toNumber('12,50')).toBe(12.5)
    expect(toNumber(5)).toBe(5)
    expect(toNumber('x')).toBeNull()
    const o = dealAsOffer({
      id: 12,
      monitor_id: 3,
      offer_id: 'abc',
      store_name: 'Netto',
      product_name: 'Kaffe',
      raw_price_dkk: '39.95',
      alert_price_dkk: null,
      unit: null,
      quantity: null,
      validity_start: null,
      validity_end: null,
      first_seen_at: null,
      ai_reason: null,
      image_url: null,
      logo_url: null,
    })
    expect(o.id).toBe('12')
    expect(o.price).toBe(39.95)
  })
})

describe('browse filtering', () => {
  const offers = indexOffers([
    mkOffer({
      product_name: 'Agurk',
      store_name: 'Netto',
      price: 5,
      validity_end: '2026-11-14',
      created_at: '2026-11-01T00:00:00Z',
    }),
    mkOffer({
      product_name: 'Agurk',
      store_name: 'Lidl',
      price: 4,
      validity_end: '2026-11-14',
      created_at: '2026-11-07T00:00:00Z',
    }),
    mkOffer({ product_name: 'Kaffe', store_name: 'Netto', price: 30, validity_end: '2026-11-07' }),
    mkOffer({ product_name: 'Toiletpapir', store_name: 'Lidl', price: 40, validity_end: '2026-11-14' }),
  ])
  const ctx = {
    hidden: new Set<string>(),
    favourites: new Set<string>(),
    today,
    now: Date.parse('2026-11-08T12:00:00Z'),
  }

  it('skips ended and hidden offers, newest first', () => {
    const r = filterOffers(offers, DEFAULT_BROWSE_FILTERS, ctx)
    expect(r.map((o) => o.offer.product_name)).toEqual(['Agurk', 'Agurk', 'Toiletpapir'])
    expect(r[0].offer.store_name).toBe('Lidl')
    const hidden = new Set([hiddenKey('agurk', null)])
    expect(isHidden(offers[0].offer, hidden)).toBe(true)
    expect(filterOffers(offers, DEFAULT_BROWSE_FILTERS, { ...ctx, hidden }).map((o) => o.offer.product_name)).toEqual([
      'Toiletpapir',
    ])
  })

  it('searches, filters and sorts', () => {
    const f = { ...DEFAULT_BROWSE_FILTERS, query: 'cucumber', sort: 'price' as const }
    expect(filterOffers(offers, f, ctx).map((o) => o.offer.store_name)).toEqual(['Lidl', 'Netto'])
    expect(filterOffers(offers, { ...DEFAULT_BROWSE_FILTERS, nonFood: true }, ctx).length).toBe(1)
    expect(filterOffers(offers, { ...DEFAULT_BROWSE_FILTERS, quick: new Set(['new' as const]) }, ctx).length).toBe(1)
    expect(filterOffers(offers, { ...DEFAULT_BROWSE_FILTERS, stores: new Set(['Netto']) }, ctx).length).toBe(1)
    // typo: strict finds nothing, fuzzy fallback does
    expect(filterOffers(offers, { ...DEFAULT_BROWSE_FILTERS, query: 'agrk' }, ctx).length).toBe(2)
  })
})
