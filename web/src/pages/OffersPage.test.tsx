import { beforeEach, describe, expect, it } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router-dom'
import { mockFetch, renderApp } from '../test/utils'
import OffersPage from './OffersPage'

const day = (n: number) => new Date(Date.now() + n * 86_400_000).toISOString()

const offer = (id: string, name: string, store: string, price: number, extra: Record<string, unknown> = {}) => ({
  id,
  offer_id: `src-${id}`,
  store_name: store,
  product_name: name,
  description: null,
  price,
  quantity: '500 g',
  validity_start: day(-1),
  validity_end: day(6),
  created_at: day(-5),
  image_url: `/api/offers/image?url=${id}`,
  logo_url: null,
  price_per_kg: price * 2,
  price_per_l: null,
  price_per_can: null,
  price_per_item: null,
  ai_aisle: null,
  ...extra,
})

const OFFERS = [
  offer('o1', 'Hakket oksekød', 'Netto', 40, { created_at: day(0) }),
  offer('o2', 'Hakket oksekød', 'Føtex', 55),
  offer('o3', 'Gulerødder', 'Netto', 10, { validity_end: day(0) }),
  offer('o4', 'Kaffe', 'Lidl', 35),
]

const browse = (offers = OFFERS) => ({ offers, freshness: { Netto: day(0) }, fetchedAt: new Date(Date.now() - 12 * 60_000).toISOString() })

function render(route = '/offers') {
  return renderApp(
    <Routes>
      <Route path="/offers" element={<OffersPage />} />
    </Routes>,
    route,
  )
}

let calls: ReturnType<typeof mockFetch>
beforeEach(() => {
  localStorage.clear()
  calls = mockFetch({
    'GET /offers/browse': browse(),
    'GET /offers/actions': [],
    'GET /shopping': [],
    'POST /shopping/from-offer': { status: 'added', item: { id: 'i1' } },
    'POST /shopping/remove-offer': {},
    'POST /offers/actions': { id: 'a1', product_name: 'x', store_name: 'x', action: 'favorite', created_at: day(0) },
    'GET /offers/deals': [
      {
        id: 1,
        monitor_id: 7,
        offer_id: 'src-o1',
        store_name: 'Netto',
        product_name: 'Hakket oksekød',
        raw_price_dkk: '40.00',
        alert_price_dkk: '75.00',
        unit: 'kg',
        quantity: '500 g',
        validity_start: day(-1),
        validity_end: day(6),
        first_seen_at: day(0),
        ai_reason: 'Billig oksekød under grænsen.',
        image_url: null,
        logo_url: null,
      },
    ],
    'GET /offers/monitors': [{ id: 7, name: 'Hakket okse', enabled: true, maxPriceDkk: '100', targetUnit: 'kg' }],
    'PUT /offers/monitors/7': { id: 7, name: 'Hakket okse', enabled: false },
  })
})

describe('OffersPage', () => {
  it('shows freshness, aisle tiles and offer cards', async () => {
    render()
    expect(await screen.findByText(/Opdateret for 12 min/)).toBeInTheDocument()
    expect(screen.getAllByRole('article')).toHaveLength(4)
    expect(screen.getByRole('heading', { name: 'Afdelinger' })).toBeInTheDocument()
    // cheaper elsewhere on the Føtex card
    const foetex = screen.getAllByRole('article').find((a) => within(a).queryByText('Føtex'))!
    expect(within(foetex).getByText(/Billigere i Netto/)).toBeInTheDocument()
    // last day is urgent
    expect(screen.getByText('Sidste dag')).toBeInTheDocument()
  })

  it('adds to the list from the card, with undo', async () => {
    render()
    const add = (await screen.findAllByRole('button', { name: 'Sæt Kaffe på indkøbslisten' }))[0]
    await userEvent.click(add)
    await waitFor(() => expect(calls.some((c) => c.method === 'POST' && c.path === '/shopping/from-offer')).toBe(true))
    expect(calls.find((c) => c.path === '/shopping/from-offer')!.body).toEqual({ offer_id: 'o4' })
    await userEvent.click(await screen.findByRole('button', { name: 'Fortryd' }))
    await waitFor(() => expect(calls.find((c) => c.path === '/shopping/remove-offer')?.body).toEqual({ offer_id: 'o4' }))
  })

  it('two quick taps on different cards both finish with their own toast', async () => {
    mockFetch({
      'GET /offers/browse': browse(),
      'GET /offers/actions': [],
      'GET /shopping': [],
      'POST /shopping/from-offer': () =>
        new Promise((r) => setTimeout(() => r({ status: 'added', item: { id: 'i' } }), 50)),
    })
    render()
    const user = userEvent.setup()
    await user.click((await screen.findAllByRole('button', { name: 'Sæt Kaffe på indkøbslisten' }))[0])
    await user.click(screen.getByRole('button', { name: 'Sæt Gulerødder på indkøbslisten' }))
    expect(await screen.findByText('Kaffe er sat på indkøbslisten')).toBeInTheDocument()
    expect(await screen.findByText('Gulerødder er sat på indkøbslisten')).toBeInTheDocument()
    // pending state cleared for both: the (still empty) server list wins again
    await waitFor(() =>
      expect(screen.getByRole('button', { name: 'Sæt Kaffe på indkøbslisten' })).toHaveAttribute('aria-pressed', 'false'),
    )
    expect(screen.getByRole('button', { name: 'Sæt Gulerødder på indkøbslisten' })).toHaveAttribute('aria-pressed', 'false')
  })

  it('"all stores" in the store menu keeps the menu open and focused', async () => {
    render()
    await screen.findAllByRole('article')
    const user = userEvent.setup()
    await user.click(screen.getByRole('button', { name: 'Alle butikker' }))
    await user.click(screen.getByRole('menuitemcheckbox', { name: 'Netto' }))
    const all = screen.getByRole('menu').querySelector('button:not([role])') as HTMLButtonElement
    expect(all).toHaveAttribute('aria-disabled', 'false')
    await user.click(all)
    expect(screen.getByRole('menu')).toBeInTheDocument()
    expect(all).toHaveAttribute('aria-disabled', 'true')
    expect(all).toHaveFocus()
    expect(JSON.parse(localStorage.getItem('pn.offers.stores')!)).toEqual([])
  })

  it('search narrows the grid and is remembered', async () => {
    render()
    await screen.findAllByRole('article')
    const box = screen.getByRole('searchbox', { name: 'Søg i tilbud' })
    await userEvent.type(box, 'kaffe{Enter}')
    await waitFor(() => expect(screen.getAllByRole('article')).toHaveLength(1))
    expect(JSON.parse(localStorage.getItem('pn.offers.recent')!)).toEqual(['kaffe'])
  })

  it('opens the detail dialog, saves and hides', async () => {
    render()
    await userEvent.click((await screen.findAllByText('Kaffe'))[0])
    const dialog = await screen.findByRole('dialog', { name: 'Kaffe' })
    await userEvent.click(within(dialog).getByRole('button', { name: 'Gem' }))
    await waitFor(() =>
      expect(calls.find((c) => c.method === 'POST' && c.path === '/offers/actions')?.body).toEqual({
        product_name: 'Kaffe',
        store_name: 'Lidl',
        action: 'favorite',
      }),
    )
    expect(within(dialog).getByRole('link', { name: 'Åbn indkøbslisten' })).toHaveAttribute('href', '/shopping')
  })

  it('filters out hidden offers', async () => {
    mockFetch({
      'GET /offers/browse': browse(),
      'GET /offers/actions': [{ id: 'h', product_name: 'Kaffe', store_name: 'Lidl', action: 'blacklist', created_at: day(0) }],
      'GET /shopping': [],
    })
    render()
    await waitFor(() => expect(screen.getAllByRole('article')).toHaveLength(3))
    expect(screen.queryByText('Kaffe', { selector: 'h3' })).toBeNull()
  })

  it('deals tab shows how far under the limit, the reason and monitor switches', async () => {
    render('/offers?tab=deals')
    expect(await screen.findByText(/25 % under grænsen på 100 kr/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Hvorfor?' }))
    expect(screen.getByText('Billig oksekød under grænsen.')).toBeInTheDocument()
    const sw = screen.getByRole('switch', { name: 'Overvåg Hakket okse' })
    await userEvent.click(sw)
    await waitFor(() => expect(calls.find((c) => c.method === 'PUT')?.body).toEqual({ enabled: false }))
  })

  it('saved tab lists favourites on offer and the ones that are not', async () => {
    mockFetch({
      'GET /offers/browse': browse(),
      'GET /offers/actions': [
        { id: 'f1', product_name: 'Kaffe', store_name: 'Lidl', action: 'favorite', created_at: day(0) },
        { id: 'f2', product_name: 'Rugbrød', store_name: 'Rema 1000', action: 'favorite', created_at: day(0) },
      ],
      'GET /shopping': [],
    })
    render('/offers?tab=saved')
    expect(await screen.findByRole('heading', { name: 'Ikke på tilbud denne uge' })).toBeInTheDocument()
    expect(screen.getAllByRole('article')).toHaveLength(1)
    expect(screen.getByText('Rugbrød')).toBeInTheDocument()
  })

  it('explains when offers are not set up on the server', async () => {
    mockFetch({
      'GET /offers/browse': { offers: [], freshness: {}, fetchedAt: null },
      'GET /offers/monitors': () =>
        new Response(JSON.stringify({ detail: 'not configured', code: 'offers_unconfigured' }), { status: 503, headers: { 'content-type': 'application/json' } }),
      'GET /offers/actions': [],
      'GET /shopping': [],
    })
    render()
    expect(await screen.findByText('Tilbud er ikke sat op')).toBeInTheDocument()
  })
})
