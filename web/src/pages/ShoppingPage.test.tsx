import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { jsonError, mockFetch, renderApp } from '../test/utils'
const enqueueOp = vi.fn(async (op: Record<string, unknown>) => ({ ...op, client_op_id: 'x' }))
vi.mock('../offline', () => ({ enqueueOp: (op: Record<string, unknown>) => enqueueOp(op) }))

import ShoppingPage from './ShoppingPage'

const base = { version: 1, product_id: null, unit: null, note: null, checked_at: null, source: 'manual', created_at: '', updated_at: '' }

const offer = {
  id: 'o1',
  offer_id: 'src-1',
  store_name: 'Netto',
  product_name: 'Arla mælk 1 l',
  description: null,
  price: 12.5,
  quantity: null,
  validity_start: '2020-01-01T00:00:00+00:00',
  validity_end: '2099-01-01T00:00:00+00:00',
  created_at: null,
  image_url: '/api/offers/image?url=x',
  logo_url: null,
  price_per_kg: null,
  price_per_l: null,
  price_per_can: null,
  price_per_item: null,
  ai_aisle: null,
}

const routes = {
  'PATCH /shopping/s1': { ...base, id: 's1', name: 'Mælk', quantity: 3, category_id: 'c1', checked: false },
  'PATCH /shopping/s3': { ...base, id: 's3', name: 'Smør', quantity: 2, category_id: 'c1', checked: false },
  'DELETE /shopping/s2': new Response(null, { status: 204 }),
  'POST /shopping': { ...base, id: 's9', name: 'x', quantity: 1, category_id: null, checked: false },
  'GET /categories': [{ id: 'c1', name: 'Mejeri', icon: null, color: null, sort_order: 1, deleted_at: null }],
  'GET /shopping': [
    { ...base, id: 's1', name: 'Mælk', quantity: 2, category_id: 'c1', checked: false },
    { ...base, id: 's2', name: 'Batterier', quantity: 1, category_id: null, checked: false, store: 'Netto' },
    { ...base, id: 's3', name: 'Smør', quantity: 2, category_id: 'c1', checked: true, product_id: 'p-smor', unit: 'pcs', store: 'Netto' },
    { ...base, id: 's4', name: 'Skyr', quantity: 1, category_id: 'c1', checked: false, store: 'Lidl' },
  ],
  'GET /shopping/suggestions': [],
  'POST /shopping/clear-checked': { removed: 1 },
  'POST /shopping/clear': { removed: 3 },
}
const withOffers = { ...routes, 'GET /offers/browse': { offers: [offer], freshness: {}, fetchedAt: '2026-11-30T00:00:00Z' } }

let calls: ReturnType<typeof mockFetch>
beforeEach(() => {
  localStorage.clear()
  enqueueOp.mockClear()
  calls = mockFetch(routes)
})

const patches = (path: string) => calls.filter((c) => c.method === 'PATCH' && c.path === path)

describe('ShoppingPage', () => {
  it('shows what is left, groups by aisle and copies the open items as plain text', async () => {
    const user = userEvent.setup()
    const write = vi.spyOn(navigator.clipboard, 'writeText').mockResolvedValue()
    renderApp(<ShoppingPage />)
    expect(await screen.findByText('3 mangler')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: /Afdeling/ }))
    expect(screen.getByRole('heading', { name: 'Mejeri & æg' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Elektronik & værktøj' })).toBeInTheDocument()
    expect(localStorage.getItem('pn.shopping.groupBy')).toBe('aisle')
    expect(screen.getByRole('button', { name: /Fjern afkrydsede \(1\)/ })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: /Kopiér liste/ }))
    await waitFor(() => expect(write).toHaveBeenCalledWith('Mejeri:\n- 2 x Mælk\n- Skyr\n\nAndet:\n- Batterier'))
  })

  it('keeps If-Match for quantity edits (debounced into one PATCH), omits it when only toggling checked', async () => {
    // no inter-click delay: both taps must land inside the 400 ms debounce even on a loaded machine
    const user = userEvent.setup({ delay: null })
    renderApp(<ShoppingPage />)
    await user.click(await screen.findByRole('button', { name: 'Flere Mælk' }))
    await user.click(screen.getByRole('button', { name: 'Flere Mælk' }))
    await waitFor(() => expect(patches('/shopping/s1').length).toBe(1))
    expect(patches('/shopping/s1')[0].body).toEqual({ quantity: 4 })
    expect(patches('/shopping/s1')[0].headers['If-Match']).toBe('1')
    await user.click(screen.getByRole('checkbox', { name: 'Afkryds Mælk' }))
    await waitFor(() => expect(patches('/shopping/s1').length).toBe(2))
    expect(patches('/shopping/s1')[1].body).toEqual({ checked: true })
    expect(patches('/shopping/s1')[1].headers['If-Match']).toBeUndefined()
  })

  it.each([
    ['Flere Mælk', 2],
    ['Færre Mælk', 1],
  ])('steps a fractional quantity (1.5) to a whole number: %s', async (button, quantity) => {
    calls = mockFetch({ ...routes, 'GET /shopping': [{ ...base, id: 's1', name: 'Mælk', quantity: 1.5, category_id: 'c1', checked: false }] })
    const user = userEvent.setup()
    renderApp(<ShoppingPage />)
    await user.click(await screen.findByRole('button', { name: button }))
    await waitFor(() => expect(patches('/shopping/s1').length).toBe(1))
    expect(patches('/shopping/s1')[0].body).toEqual({ quantity })
  })

  it('puts ticked items into stock after confirming, then clears them', async () => {
    const user = userEvent.setup()
    renderApp(<ShoppingPage />)
    await user.click(await screen.findByTestId('put-away'))
    expect(enqueueOp).not.toHaveBeenCalled()
    await user.click(screen.getByTestId('put-away-confirm'))
    await waitFor(() => expect(enqueueOp).toHaveBeenCalledWith({ type: 'add', product_id: 'p-smor', quantity: 2 }))
    await waitFor(() => expect(calls.some((c) => c.method === 'POST' && c.path === '/shopping/clear-checked')).toBe(true))
  })

  it('resets the whole list only after confirming', async () => {
    const user = userEvent.setup()
    const ask = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValueOnce(true)
    renderApp(<ShoppingPage />)
    await user.click(await screen.findByTestId('shopping-reset'))
    expect(calls.some((c) => c.path === '/shopping/clear')).toBe(false)
    await user.click(screen.getByTestId('shopping-reset'))
    await waitFor(() => expect(calls.some((c) => c.method === 'POST' && c.path === '/shopping/clear')).toBe(true))
    expect(ask).toHaveBeenCalledTimes(2)
    ask.mockRestore()
  })

  it('groups by shop by default, any-store group first', async () => {
    renderApp(<ShoppingPage />)
    const headings = await screen.findAllByRole('heading', { level: 2 })
    const names = headings.map((h) => h.textContent)
    expect(names).toEqual(expect.arrayContaining(['Alle butikker', 'Netto', 'Lidl']))
    expect(names.indexOf('Alle butikker')).toBeLessThan(names.indexOf('Netto'))
  })

  it('adds typed text, but restores a ticked duplicate and skips an open one', async () => {
    const user = userEvent.setup()
    renderApp(<ShoppingPage />)
    const field = await screen.findByRole('combobox', { name: /Tilføj vare/ })
    await screen.findByText('Mælk')
    await user.type(field, 'smør{Enter}')
    await waitFor(() => expect(patches('/shopping/s3').length).toBe(1))
    expect(patches('/shopping/s3')[0].body).toEqual({ checked: false })
    await user.type(field, 'mælk{Enter}')
    expect(await screen.findByText('Mælk er allerede på listen')).toBeInTheDocument()
    await user.type(field, 'æbler{Enter}')
    await waitFor(() => expect(calls.some((c) => c.method === 'POST' && c.path === '/shopping')).toBe(true))
    const posts = calls.filter((c) => c.method === 'POST' && c.path === '/shopping')
    expect(posts).toHaveLength(1)
    expect(posts[0].body).toEqual({ name: 'Æbler', quantity: 1 })
  })

  it('suggests offers while typing and adds one via from-offer', async () => {
    calls = mockFetch({ ...withOffers, 'POST /shopping/from-offer': { status: 'added', item: { ...base, id: 's10', name: 'Arla mælk 1 l', quantity: 1, category_id: null, checked: false } } })
    const user = userEvent.setup()
    renderApp(<ShoppingPage />)
    await screen.findByText('Mælk')
    await user.type(screen.getByRole('combobox'), 'arla')
    const option = await screen.findByRole('option', { name: /Arla mælk 1 l/ })
    expect(within(option).getByText('12,50 kr')).toBeInTheDocument()
    await user.click(option)
    await waitFor(() => expect(calls.some((c) => c.method === 'POST' && c.path === '/shopping/from-offer')).toBe(true))
    expect(calls.find((c) => c.path === '/shopping/from-offer')!.body).toEqual({ offer_id: 'o1' })
  })

  it('shows a deal hint for plain items; clicking opens the offer and only "Køb her" links it', async () => {
    calls = mockFetch(withOffers)
    const user = userEvent.setup()
    renderApp(<ShoppingPage />)
    const hint = await screen.findByRole('button', { name: 'Se tilbuddet på Mælk i Netto til 12,50 kr' })
    expect(hint).toHaveTextContent('På tilbud i Netto 12,50 kr')
    await user.click(hint)
    const dialog = await screen.findByRole('dialog', { name: 'Arla mælk 1 l' })
    expect(within(dialog).getByText('12,50 kr')).toBeInTheDocument()
    await user.click(within(dialog).getByRole('button', { name: 'Annuller' }))
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(patches('/shopping/s1')).toHaveLength(0)

    await user.click(hint)
    await user.click(within(await screen.findByRole('dialog')).getByRole('button', { name: 'Køb her' }))
    await waitFor(() => expect(patches('/shopping/s1').length).toBe(1))
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(patches('/shopping/s1')[0].body).toEqual({ offer_id: 'o1' })
    expect(patches('/shopping/s1')[0].headers['If-Match']).toBe('1')
  })

  it('deletes with an undo that re-creates the item after the delete lands', async () => {
    const user = userEvent.setup()
    renderApp(<ShoppingPage />)
    await user.click(await screen.findByRole('button', { name: 'Slet Batterier' }))
    await waitFor(() => expect(calls.some((c) => c.method === 'DELETE' && c.path === '/shopping/s2')).toBe(true))
    await user.click(await screen.findByRole('button', { name: 'Fortryd' }))
    await waitFor(() => expect(calls.some((c) => c.method === 'POST' && c.path === '/shopping')).toBe(true))
    expect(calls.find((c) => c.method === 'POST' && c.path === '/shopping')!.body).toEqual({ name: 'Batterier', quantity: 1, store: 'Netto' })
  })

  it('shopping at a store hides other stores’ items until "show all"', async () => {
    const user = userEvent.setup()
    renderApp(<ShoppingPage />)
    await user.click(await screen.findByRole('button', { name: /Handler i: Alle butikker/ }))
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: /Netto/ }))
    expect(screen.queryByText('Skyr')).not.toBeInTheDocument()
    expect(screen.getByText('Batterier')).toBeInTheDocument()
    expect(screen.getByText('2 mangler · Handler i Netto')).toBeInTheDocument()
    expect(localStorage.getItem('pn.shopping.atStore')).toBe('Netto')
    await user.click(screen.getByRole('button', { name: '1 skjult · Vis alle' }))
    expect(screen.getByText('Skyr')).toBeInTheDocument()
  })

  it('edits store and icon with If-Match, sending only what changed', async () => {
    const user = userEvent.setup()
    renderApp(<ShoppingPage />)
    await user.click(await screen.findByRole('button', { name: 'Ret Mælk' }))
    const dialog = screen.getByRole('dialog')
    await user.click(within(dialog).getByRole('button', { name: 'Vælg ikon 🥛' }))
    await user.type(within(dialog).getByLabelText('Note'), 'let')
    await user.click(within(dialog).getByRole('button', { name: 'Gem' }))
    await waitFor(() => expect(patches('/shopping/s1').length).toBe(1))
    expect(patches('/shopping/s1')[0].body).toEqual({ icon: '🥛', note: 'let' })
    expect(patches('/shopping/s1')[0].headers['If-Match']).toBe('1')
  })

  it.each([
    ['linked by id', { name: 'Arla mælk 1 l', store: 'Netto', offer_id: 'o1', price: 12.5, price_is_sale: true }, { offer_id: null, store: null, price: null }],
    ['with a store of its own', { name: 'Arla mælk 1 l', store: 'Lidl', offer_id: 'o1', price: 12.5, price_is_sale: true }, { offer_id: null, price: null }],
    ['with LifeHub’s tag', { name: 'Arla mælk 1 l (Netto - 12.50kr)' }, { offer_id: null, name: 'Arla mælk 1 l', store: null, price: null }],
    ['offer gone', { name: 'Arla mælk 1 l', store: 'Netto', offer_id: 'gone', price: 12.5, price_is_sale: true, sale_ended: true }, { offer_id: null, store: null, price: null }],
  ])('unlinks an item from its offer: %s', async (_case, item, body) => {
    calls = mockFetch({ ...withOffers, 'GET /shopping': [{ ...base, id: 's1', quantity: 1, category_id: null, checked: false, ...item }] })
    const user = userEvent.setup()
    renderApp(<ShoppingPage />)
    await user.click(await screen.findByRole('button', { name: /^Ret Arla mælk 1 l/ }))
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Fjern kobling' }))
    await waitFor(() => expect(patches('/shopping/s1').length).toBe(1))
    expect(patches('/shopping/s1')[0].body).toEqual(body)
    expect(patches('/shopping/s1')[0].headers['If-Match']).toBe('1')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  it('has no unlink on a plain item', async () => {
    calls = mockFetch(withOffers)
    const user = userEvent.setup()
    renderApp(<ShoppingPage />)
    await user.click(await screen.findByRole('button', { name: 'Ret Mælk' }))
    expect(within(screen.getByRole('dialog')).queryByRole('button', { name: 'Fjern kobling' })).not.toBeInTheDocument()
  })

  it('enlarges offer pictures; Escape closes only the picture', async () => {
    const pictured = { ...offer, image_url: '/api/offers/image?url=x' }
    calls = mockFetch({ ...withOffers, 'GET /offers/browse': { offers: [pictured], freshness: {}, fetchedAt: '2026-11-30T00:00:00Z' } })
    const user = userEvent.setup()
    renderApp(<ShoppingPage />)
    await user.click(await screen.findByRole('button', { name: /Se tilbuddet på Mælk/ }))
    await user.click(screen.getByRole('button', { name: 'Forstør billedet af Arla mælk 1 l' }))
    expect(screen.getByRole('img', { name: 'Arla mælk 1 l' })).toBeInTheDocument()
    await user.keyboard('{Escape}')
    expect(screen.queryByRole('img', { name: 'Arla mælk 1 l' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Køb her' })).toBeInTheDocument()
    await user.keyboard('{Escape}')

    // a suggestion's picture opens without adding the offer
    await user.type(screen.getByRole('combobox'), 'arla')
    await user.click(await screen.findByTestId('zoom-suggestion'))
    expect(screen.getByRole('img', { name: 'Arla mælk 1 l' })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Luk' }))
    expect(screen.queryByRole('img', { name: 'Arla mælk 1 l' })).not.toBeInTheDocument()
    expect(calls.some((c) => c.method === 'POST')).toBe(false)
  })

  it('stores "any store" as "*" on an item whose offer implies a store', async () => {
    calls = mockFetch({
      ...withOffers,
      'GET /shopping': [{ ...base, id: 's1', name: 'Arla mælk 1 l', quantity: 1, category_id: null, checked: false, offer_id: 'o1', price: 12.5 }],
    })
    const user = userEvent.setup()
    renderApp(<ShoppingPage />)
    await user.click(await screen.findByRole('button', { name: 'Ret Arla mælk 1 l' }))
    const dialog = screen.getByRole('dialog')
    await user.click(within(dialog).getByRole('button', { name: /Alle butikker/ }))
    await user.click(within(dialog).getByRole('button', { name: 'Gem' }))
    await waitFor(() => expect(patches('/shopping/s1').length).toBe(1))
    expect(patches('/shopping/s1')[0].body).toEqual({ store: '*' })
  })

  it('remembers the sort order', async () => {
    const user = userEvent.setup()
    renderApp(<ShoppingPage />)
    await user.click(await screen.findByRole('button', { name: /Sortering/ }))
    await user.click(screen.getByRole('menuitemradio', { name: 'A–Å' }))
    expect(localStorage.getItem('pn.shopping.sort')).toBe('az')
  })
  it('rolls a failed tick back and says so', async () => {
    let gets = 0
    calls = mockFetch({
      ...routes,
      // later reloads fail too, so only the rollback can put the item back
      'GET /shopping': () => (gets++ === 0 ? routes['GET /shopping'] : jsonError(500)),
      'PATCH /shopping/s1': () => jsonError(500),
    })
    const user = userEvent.setup()
    renderApp(<ShoppingPage />)
    await user.click(await screen.findByRole('checkbox', { name: 'Afkryds Mælk' }))
    expect(await screen.findByText(/Kunne ikke gemme/)).toBeInTheDocument()
    expect(screen.getByRole('checkbox', { name: 'Afkryds Mælk' })).toHaveAttribute('aria-checked', 'false')
  })

  it('retries a quantity change once on the server version after a 409', async () => {
    calls = mockFetch({
      ...routes,
      'PATCH /shopping/s1': (_u: URL, init: RequestInit) =>
        (init.headers as Record<string, string>)['If-Match'] === '1'
          ? new Response(
              JSON.stringify({ detail: 'Item was modified by someone else', code: 'version_conflict', item: { ...base, id: 's1', name: 'Mælk', quantity: 2, category_id: 'c1', checked: false, version: 5 } }),
              { status: 409, headers: { 'content-type': 'application/json' } },
            )
          : { ...base, id: 's1', name: 'Mælk', quantity: 3, category_id: 'c1', checked: false, version: 6 },
    })
    const user = userEvent.setup()
    renderApp(<ShoppingPage />)
    await user.click(await screen.findByRole('button', { name: 'Flere Mælk' }))
    await waitFor(() => expect(patches('/shopping/s1').length).toBe(2))
    expect(patches('/shopping/s1').map((c) => c.headers['If-Match'])).toEqual(['1', '5'])
    expect(patches('/shopping/s1')[1].body).toEqual({ quantity: 3 })
    expect(screen.queryByText(/ændret et andet sted/)).not.toBeInTheDocument()
  })

  it('undo after a failed delete does not re-create the item', async () => {
    calls = mockFetch({ ...routes, 'DELETE /shopping/s2': () => jsonError(500) })
    const user = userEvent.setup()
    renderApp(<ShoppingPage />)
    await user.click(await screen.findByRole('button', { name: 'Slet Batterier' }))
    expect(await screen.findByText(/Kunne ikke gemme/)).toBeInTheDocument()
    expect(screen.getByText('Batterier')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Fortryd' }))
    await new Promise((r) => setTimeout(r, 50))
    expect(calls.some((c) => c.method === 'POST' && c.path === '/shopping')).toBe(false)
  })
})
