import { describe, expect, it } from 'vitest'
import type { Offer } from '../../api/offers'
import { dayOf } from './dates'
import {
  ANY_STORE_KEY,
  ANY_STORE_VALUE,
  SameProductIndex,
  cheaperLabel,
  cheaperShort,
  enrichItems,
  findDeal,
  groupEntries,
  groupTitle,
  indexOffers,
  listProgress,
  offerItemName,
  offerListKey,
  offersOnList,
  parseItemName,
  planTrip,
  searchOffers,
  type ListItem,
  type SortBy,
} from './index'

let n = 0
function mkOffer(p: Partial<Offer> = {}): Offer {
  return {
    id: `x${n++}`,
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
const offer = (id: string, store: string, name: string, price: number, end = '2026-11-14', start = '2026-11-02') =>
  mkOffer({ id, store_name: store, product_name: name, price, validity_start: start, validity_end: end })
const item = (id: string, name: string, p: Partial<ListItem> = {}): ListItem => ({ id, name, checked: false, ...p })

const agurkNetto = offer('o1', 'Netto', 'Agurk', 5)
const agurkRema = offer('o2', 'REMA 1000', 'Agurk', 4)
const skyr = offer('o3', 'Lidl', 'MADVÆRKET Skyr naturel', 12.5, '2026-11-09')
const oldKaffe = offer('o4', 'Netto', 'Kaffe', 30, '2026-11-07')
const offers = indexOffers([agurkNetto, agurkRema, skyr, oldKaffe])
const enrich = (items: ListItem[], atStore?: string) => enrichItems(items, offers, atStore, today)

describe('item names', () => {
  it('parses LifeHub tagged names', () => {
    const p = parseItemName('MAMMEN Hytteost (Lidl - 14.95kr)')
    expect(p).toEqual({ title: 'MAMMEN Hytteost', store: 'Lidl', price: 14.95, tagged: true })
    expect(parseItemName('agurk')).toEqual({ title: 'Agurk', store: null, price: null, tagged: false })
    expect(parseItemName('Skyr (Netto - 12,50kr)').price).toBe(12.5)
  })

  it('builds the LifeHub label', () => {
    const o = mkOffer({ product_name: 'Baguette', store_name: 'Lidl', price: 5 })
    expect(offerItemName(o)).toBe('Baguette (Lidl - 5kr)')
    expect(offerItemName({ ...o, price: 12.5 })).toBe('Baguette (Lidl - 12.50kr)')
    expect(offerListKey(offerItemName(o))).toBe('baguette')
  })
})

describe('enrichItems', () => {
  it('links by offer id', () => {
    const [e] = enrich([item('1', 'MADVÆRKET Skyr naturel', { store: 'Lidl', price: 12.5, offer_id: 'o3' })])
    expect(e.offer).toBe(skyr)
    expect(e.deal).toBeNull()
    expect(e.store).toBe('Lidl')
    expect(e.aisle).toBe('dairy')
    expect(e.endsSoon).toBe(true)
    expect(e.ended).toBe(false)
    expect(e.validityLabel).toEqual({ kind: 'endsTomorrow' })
  })

  it('takes store and price from the linked offer; item price wins', () => {
    const [e] = enrich([item('1', 'Skyr', { offer_id: 'o3' })])
    expect(e.store).toBe('Lidl')
    expect(e.price).toBe(12.5)
    expect(enrich([item('1', 'Skyr', { price: 10, offer_id: 'o3' })])[0].price).toBe(10)
  })

  it('flags ended offers', () => {
    const [e] = enrich([item('1', 'Kaffe', { store: 'Netto', offer_id: 'o4' })])
    expect(e.ended).toBe(true)
    expect(e.endsSoon).toBe(false)
  })

  it('vanished offers use offer_valid_until (Copenhagen day) or count as ended', () => {
    const [withDate] = enrich([
      item('1', 'Mælk', { store: 'Netto', offer_id: 'gone', offer_valid_until: '2026-11-10T00:00:00Z' }),
    ])
    expect(withDate.offer).toBeNull()
    expect(withDate.ended).toBe(false)
    expect(withDate.endsSoon).toBe(true)
    expect(enrich([item('2', 'Mælk', { store: 'Netto', offer_id: 'gone' })])[0].ended).toBe(true)
    // offers not loaded yet: claim nothing
    expect(enrichItems([item('3', 'Mælk', { offer_id: 'gone' })], [], null, today)[0].ended).toBe(false)
    // ends Dec 5, sent as UTC the evening before
    const [dec5] = enrichItems(
      [item('4', 'Mælk', { store: 'Netto', offer_id: 'gone', offer_valid_until: '2026-12-04T23:00:00+00:00' })],
      [],
      null,
      '2026-12-05',
    )
    expect(dec5.ended).toBe(false)
    expect(dec5.endsSoon).toBe(true)
    expect(dec5.validityLabel).toEqual({ kind: 'lastDay' })
  })

  it('gives plain items the cheapest deal, optionally at a store', () => {
    const [e] = enrich([item('1', 'agurk')])
    expect(e.title).toBe('Agurk')
    expect(e.deal).toBe(agurkRema)
    expect(e.store).toBeNull()
    expect(e.storeKey).toBe(ANY_STORE_KEY)
    expect(enrich([item('1', 'agurk')], 'Netto')[0].deal).toBe(agurkNetto)
  })

  it('deal rules', () => {
    expect(enrich([item('1', 'Agurk', { store: 'Lidl' })])[0].deal).toBeNull()
    expect(enrich([item('1', 'Agurk snack')])[0].deal).toBeNull()
    expect(enrich([item('1', 'agurk agurk agurk agurk')])[0].deal).toBeNull()
    expect(enrich([item('1', 'kaffe')])[0].deal).toBeNull()
    expect(findDeal('Agurk', offers, null, today)).toBe(agurkRema)
    expect(findDeal('skyr naturel', offers, null, today)).toBe(skyr)
  })

  it('legacy tagged names still link; "*" overrides the tag store', () => {
    const [e] = enrich([item('1', 'MADVÆRKET Skyr naturel (Lidl - 12.50kr)')])
    expect(e.offer).toBe(skyr)
    expect(e.title).toBe('MADVÆRKET Skyr naturel')
    expect(e.store).toBe('Lidl')
    expect(e.price).toBe(12.5)
    expect(enrich([item('2', 'Agurk (Netto - 5kr)', { store: ANY_STORE_VALUE })])[0].store).toBeNull()
  })

  it('an icon fixes the aisle', () => {
    expect(enrich([item('1', 'Agurk', { icon: '🧊' })])[0].aisle).toBe('frozen')
    expect(enrich([item('1', 'Agurk', { icon: '❓' })])[0].aisle).toBe('produce')
  })

  it('keeps the full item type', () => {
    const [e] = enrichItems([{ ...item('1', 'Agurk'), extra: 42 }], offers, null, today)
    expect(e.item.extra).toBe(42)
  })
})

describe('groupEntries', () => {
  it('groups by store: any store first, ticked last, totals', () => {
    const entries = enrich([
      item('1', 'Skyr', { store: 'Lidl', price: 12 }),
      item('2', 'Æbler', { store: 'Lidl', price: 20, checked: true }),
      item('3', 'Agurk'),
      item('4', 'Brød', { store: 'Netto', price: 15 }),
      item('5', 'Mel', { store: 'Netto', price: 8 }),
    ])
    const groups = groupEntries(entries, 'store', 'az')
    expect(groups.map((g) => g.key)).toEqual([ANY_STORE_KEY, 'Netto', 'Lidl'])
    expect(groups[0].isAnyStore).toBe(true)
    const lidl = groups[2]
    expect(lidl.entries.map((e) => e.title)).toEqual(['Skyr', 'Æbler'])
    expect([lidl.open, lidl.total, lidl.done, lidl.progress, lidl.sum]).toEqual([1, 2, 1, 0.5, 12])
    expect(groups[1].sum).toBe(23)
    expect(groupTitle(groups[0], 'store', 'da')).toEqual({ key: 'offerText.anyStore' })
    expect(groupTitle(groups[1], 'store', 'en')).toEqual({ text: 'Netto' })
    expect(listProgress(entries)).toEqual({ done: 1, total: 5 })
  })

  it('groups by aisle in walking order', () => {
    const entries = enrich([item('1', 'Mælk'), item('2', 'Rugbrød'), item('3', 'Bananer'), item('4', 'Rystekugle')])
    const groups = groupEntries(entries, 'aisle', 'aisle')
    expect(groups.map((g) => g.key)).toEqual(['produce', 'bakery', 'dairy', 'other'])
    expect(groupTitle(groups[1], 'aisle', 'da')).toEqual({ text: 'Brød & bagning' })
    expect(groupTitle(groups[1], 'none', 'da')).toBeNull()
  })

  it('sort modes (Danish collation, ticked last)', () => {
    const entries = enrich([
      item('1', 'Æbler', { price: 20, created_at: '2026-11-01T10:00:00Z' }),
      item('2', 'Agurk', { price: 5, created_at: '2026-11-03T10:00:00Z' }),
      item('3', 'Mælk', { created_at: '2026-11-02T10:00:00Z' }),
      item('4', 'Brød', { price: 30, created_at: '2026-11-04T10:00:00Z', checked: true }),
    ])
    const order = (s: SortBy) => groupEntries(entries, 'none', s)[0].entries.map((e) => e.title)
    expect(order('az')).toEqual(['Agurk', 'Mælk', 'Æbler', 'Brød'])
    expect(order('newest')).toEqual(['Agurk', 'Mælk', 'Æbler', 'Brød'])
    expect(order('price')).toEqual(['Æbler', 'Agurk', 'Mælk', 'Brød'])
    expect(order('aisle')).toEqual(['Agurk', 'Æbler', 'Mælk', 'Brød'])
  })
})

describe('offersOnList / searchOffers', () => {
  it('matches by id, name+store or tag; ticked items ignored', () => {
    const items = [
      item('1', 'Skyr', { offer_id: 'o3' }),
      item('2', 'agurk', { store: 'Netto' }),
      item('3', 'Agurk (REMA 1000 - 4kr)', { checked: true }),
    ]
    expect(offersOnList(items, offers)).toEqual(new Set(['o3', 'o1']))
    expect(offersOnList([item('4', 'Agurk (REMA 1000 - 4kr)')], offers)).toEqual(new Set(['o2']))
  })

  it('skips ended offers and prefers the store', () => {
    expect(searchOffers(offers, 'agurk', { today })).toEqual([agurkRema, agurkNetto])
    expect(searchOffers(offers, 'agurk', { store: 'Netto', today })).toEqual([agurkNetto, agurkRema])
    expect(searchOffers(offers, 'kaffe', { today })).toEqual([])
    expect(searchOffers(offers, 'cucumber', { today })).toEqual([agurkRema, agurkNetto])
  })
})

describe('price compare', () => {
  const o = (store: string, name: string, price: number, p: Partial<Offer> = {}) =>
    mkOffer({ store_name: store, product_name: name, price, ...p })

  it('finds a cheaper same product', () => {
    const lidl = o('Lidl', 'KIMS Chips', 25, { price_per_kg: 159.33 })
    const netto = o('Netto', 'KiMs chips', 16, { price_per_kg: 96 })
    const idx = new SameProductIndex([lidl, netto])
    const c = idx.cheaperElsewhere(lidl)
    expect(c?.offer.store_name).toBe('Netto')
    expect(c && cheaperLabel(c)).toEqual({
      key: 'offerText.cheaperLabel',
      values: { store: 'Netto', price: '96', unit: '/kg' },
    })
    expect(c && cheaperShort(c).key).toBe('offerText.cheaperShort')
    expect(idx.cheaperElsewhere(netto)).toBeNull()
  })

  it('ignores different products and pack sizes', () => {
    const milk = o('REMA 1000', 'Arla mælk', 15, { price_per_l: 15 })
    const lacto = o('Netto', 'Arla Lactofree mælk', 14, { price_per_l: 14 })
    expect(new SameProductIndex([milk, lacto]).cheaperElsewhere(milk)).toBeNull()
    const a = o('Netto', 'Kleenex', 12, { quantity: '8 pk' })
    const b = o('Lidl', 'Kleenex', 8, { quantity: '4 pk' })
    expect(new SameProductIndex([a, b]).cheaperElsewhere(a)).toBeNull()
  })

  it('bundles match a subset; store brands are ignored', () => {
    const rema = o('REMA 1000', 'KiMs Chips eller snacks', 20, { price_per_kg: 100 })
    const netto = o('Netto', 'KiMs chips', 16, { price_per_kg: 96 })
    expect(new SameProductIndex([rema, netto]).cheaperElsewhere(rema)?.offer.store_name).toBe('Netto')
    const lidl = o('Lidl', 'MADVÆRKET Kyllingebrystfilet', 50, { price_per_kg: 111, quantity: '450 g' })
    const netto2 = o('Netto', 'Kyllingebrystfilet', 25, { price_per_kg: 62.5, quantity: '400 g' })
    expect(new SameProductIndex([lidl, netto2]).cheaperElsewhere(lidl)?.offer.store_name).toBe('Netto')
  })

  it('bundle variants: only one variant, two-way shares brand and product word', () => {
    const bundle = o('Netto', 'Peter Larsen Kaffe eller Café Noir formalet kaffe', 45, {
      price_per_kg: 112.5,
      quantity: '400 g',
    })
    const bellarom = o('Lidl', 'BELLAROM Formalet kaffe', 40, { price_per_kg: 99.88, quantity: '400 g' })
    expect(new SameProductIndex([bundle, bellarom]).cheaperElsewhere(bundle)).toBeNull()
    const cheasy = o('Lidl', 'CHEASY/PUCK Skyr eller græsk-inspireret yoghurt', 20, { quantity: '1 kg' })
    const plain = o('Netto', 'Cheasy yoghurt', 8, { quantity: '1 l' })
    expect(new SameProductIndex([cheasy, plain]).cheaperElsewhere(cheasy)).toBeNull()
    const rema = o('REMA 1000', 'Pågen eller Signatur brød', 15, { price_per_kg: 37.5, quantity: '400 g' })
    const lidlBread = o('Lidl', 'PÅGEN Brød', 12, { price_per_kg: 30, quantity: '400 g' })
    expect(new SameProductIndex([rema, lidlBread]).cheaperElsewhere(rema)?.offer.store_name).toBe('Lidl')
  })

  it('2x pack rule for bundles', () => {
    const bundle = o('REMA 1000', 'KiMs Chips eller snacks', 20, { quantity: '100 g' })
    const big = o('Netto', 'KiMs chips', 16, { quantity: '250 g' })
    expect(new SameProductIndex([bundle, big]).matches(bundle)).toEqual([])
    const ok = o('Netto', 'KiMs chips', 16, { quantity: '175 g' })
    expect(new SameProductIndex([bundle, ok]).matches(bundle)).toEqual([ok])
  })

  it('same pack written differently; non-food never compared', () => {
    const a = o('REMA 1000', 'Coca-Cola', 10, { quantity: '33 cl' })
    const b = o('Lidl', 'COCA-COLA', 6, { quantity: '330 ml' })
    expect(new SameProductIndex([a, b]).cheaperElsewhere(a)).not.toBeNull()
    const s1 = o('Netto', 'Hjemmesko', 79)
    const s2 = o('Lidl', 'LUPILU Hjemmesko', 50)
    expect(new SameProductIndex([s1, s2]).cheaperElsewhere(s1)).toBeNull()
  })

  it('plans the cheapest trip', () => {
    const list = [
      o('Netto', 'Agurk', 5),
      o('REMA 1000', 'Agurk', 7),
      o('Netto', 'Kaffe', 40, { price_per_kg: 80 }),
      o('REMA 1000', 'Kaffe', 30, { price_per_kg: 60 }),
      o('Lidl', 'Bananer', 2),
    ]
    const indexed = indexOffers(list)
    const entries = enrichItems([item('1', 'Agurk'), item('2', 'Kaffe'), item('3', 'Bananer')], indexed, null, today)
    const plan = planTrip(entries, indexed, today)!
    expect(plan.pricedItems).toBe(3)
    expect(plan.stores[0].store).toBe('REMA 1000')
    expect(plan.stores[0].total).toBeCloseTo(37)
    expect(plan.stores[0].missing).toEqual(['Bananer'])
    expect(plan.splitTotal).toBeCloseTo(37)
    expect(plan.splitStores).toBe(3)
  })
})

describe('store offer beats the set price', () => {
  it('shows the offer price and strikes the set price', () => {
    const [e] = enrichItems(
      [{ id: 'i', name: 'Netto hakket oksekød 8-12%', checked: false, store: 'Netto', price: 55, store_offer_price: 35, store_offer_until: '2026-12-04T00:00:00+01:00' }],
      [],
      null,
      dayOf('2026-12-02')!,
    )
    expect(e.price).toBe(35)
    expect(e.oldSalePrice).toBe(55)
    expect(e.validity?.daysLeft).toBe(2)
  })
})
