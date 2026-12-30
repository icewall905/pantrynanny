// Shopping-list writes for the Indkøb page (behaviour of the Android ShoppingViewModel): optimistic
// cache updates (rolled back on failure), debounced quantity taps, in-place offer links and delete
// with undo.

import { useRef } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { ApiError, del, isNetworkError, patch, post } from '../../api/client'
import { keys } from '../../api/queries'
import type { ShoppingItem } from '../../api/types'
import { useAddOfferToList, useLinkShoppingItemToOffer, type Offer } from '../../api/offers'
import { ANY_STORE_VALUE, formatKr, ownPrice, offerListKey, parseItemName, unlinkPatch, type Entry } from '../../lib/offers'
import { stepWhole } from '../../lib/format'
import { useToast } from '../Toast'

/** Same item for duplicate detection: tag stripped, case and spacing ignored. */
export const nameKey = (name: string) => offerListKey(parseItemName(name).title)

const offerLabel = (o: Offer) => `${o.store_name} · ${formatKr(o.price)} kr`

const QUANTITY_DEBOUNCE_MS = 400

export interface EditChanges {
  name: string
  /** null = any store */
  store: string | null
  icon: string | null
  note: string | null
  /** left out = unchanged; null = clear the price */
  price?: number | null
  /** with a price: also keep it as the item's normal price */
  saveAsNormal?: boolean
}

/** The server's copy of the item from a 409 version_conflict body ({detail, code, item}), if any. */
function conflictItem(e: unknown): ShoppingItem | null {
  if (!(e instanceof ApiError) || e.status !== 409) return null
  const item = (e.body as { item?: unknown } | null)?.item as ShoppingItem | undefined
  return item && typeof item.version === 'number' ? item : null
}

export function useShoppingActions() {
  const qc = useQueryClient()
  const toast = useToast()
  const { t } = useTranslation()
  const addOffer = useAddOfferToList()
  const link = useLinkShoppingItemToOffer()

  // Quantity bursts: debounce timers, the item as it was before the burst, the newest version a
  // quantity PATCH returned, and how many quantity PATCHes are in flight.
  const qtyTimers = useRef(new Map<string, ReturnType<typeof setTimeout>>())
  const qtyBase = useRef(new Map<string, ShoppingItem>())
  const qtyVersions = useRef(new Map<string, number>())
  const qtyChain = useRef<Promise<unknown>>(Promise.resolve())
  const qtyInFlight = useRef(0)

  const refresh = () => {
    // A reload now would overwrite quantity taps that are still waiting to be sent.
    if (qtyTimers.current.size > 0 || qtyInFlight.current > 0) return
    void qc.invalidateQueries({ queryKey: keys.shopping })
    void qc.invalidateQueries({ queryKey: keys.suggestions })
    void qc.invalidateQueries({ queryKey: keys.dashboard })
  }
  const current = () => qc.getQueryData<ShoppingItem[]>(keys.shopping) ?? []
  const find = (id: string) => current().find((i) => i.id === id)
  const setItems = (change: (list: ShoppingItem[]) => ShoppingItem[]) =>
    qc.setQueryData<ShoppingItem[]>(keys.shopping, (old) => (old ? change(old) : old))
  /** Apply a change at once; returns the item as it was (undefined = it was not on the list). */
  const optimistic = async (id: string, change: (list: ShoppingItem[]) => ShoppingItem[]) => {
    await qc.cancelQueries({ queryKey: keys.shopping })
    const prev = find(id)
    setItems(change)
    return prev
  }
  /** Put one item back as it was before an optimistic change (other items are left alone). */
  const rollback = (id: string, prev: ShoppingItem | undefined) =>
    setItems((l) =>
      prev ? (l.some((i) => i.id === id) ? l.map((i) => (i.id === id ? prev : i)) : [...l, prev]) : l.filter((i) => i.id !== id),
    )
  const fail = (e: unknown) =>
    toast.push(
      isNetworkError(e)
        ? t('shopping.offline')
        : e instanceof ApiError && (e.status === 409 || e.status === 412)
          ? t('shopping.conflict')
          : t('common.saveFailed'),
      'error',
    )
  /**
   * Run a write. On failure the optimistic change to `undo.id` is rolled back first, then the toast.
   * Whatever happens, reload so the list settles (also after a 409/412).
   */
  const perform = async <T>(block: () => Promise<T>, undo?: { id: string; prev: ShoppingItem | undefined }): Promise<T | undefined> => {
    try {
      return await block()
    } catch (e) {
      if (undo) rollback(undo.id, undo.prev)
      fail(e)
      return undefined
    } finally {
      refresh()
    }
  }

  const patchChecked = (id: string, checked: boolean) =>
    // check/uncheck is last-write-wins (contract §7.7): no If-Match.
    patch<ShoppingItem>(`/shopping/${id}`, { checked })

  const setChecked = async (item: ShoppingItem, checked: boolean) => {
    const prev = await optimistic(item.id, (l) => l.map((i) => (i.id === item.id ? { ...i, checked } : i)))
    return perform(() => patchChecked(item.id, checked), { id: item.id, prev })
  }

  /** Plain add. An open item with the same name stays as it is; a ticked one is put back instead. */
  const addText = async (raw: string) => {
    const name = raw.trim()
    if (!name) return
    const same = current().filter((i) => nameKey(i.name) === nameKey(name))
    if (same.some((i) => !i.checked)) {
      toast.push(t('shopping.already', { name: parseItemName(name).title }), 'info')
      return
    }
    if (same.length) {
      const back = same[0]
      const r = await setChecked(back, false)
      if (r) toast.push(t('shopping.restored', { name: parseItemName(back.name).title }), 'success')
      return
    }
    await perform(() => post<ShoppingItem>('/shopping', { name: parseItemName(name).title, quantity: 1 }))
  }

  /** A known product (low-stock suggestion or product search hit). */
  const addProduct = (p: { id: string; name: string; category_id: string | null }) =>
    perform(() => post<ShoppingItem>('/shopping', { product_id: p.id, name: p.name, quantity: 1, category_id: p.category_id }))

  /** One tap from an offer; the server says when it is already on the list. */
  const addFromOffer = async (o: Offer) => {
    try {
      const r = await addOffer.mutateAsync(o.id)
      if (r.status === 'exists') toast.push(t('shopping.already', { name: o.product_name }), 'info')
      else toast.push(t('shopping.addedOffer', { label: offerLabel(o) }), 'success')
    } catch (e) {
      fail(e)
    }
  }

  const toggle = (item: ShoppingItem) => setChecked(item, !item.checked)

  /** Send the item's quantity as it is in the cache now (the end of the burst). */
  const flushQuantity = (id: string) => {
    qtyChain.current = qtyChain.current.then(async () => {
      const cached = find(id)
      const base = qtyBase.current.get(id)
      qtyBase.current.delete(id)
      if (!cached) return
      const quantity = cached.quantity
      const send = (version: number) =>
        patch<ShoppingItem>(`/shopping/${id}`, { quantity }, { headers: { 'If-Match': String(version) } })
      qtyInFlight.current++
      try {
        let r: ShoppingItem
        try {
          r = await send(Math.max(cached.version, qtyVersions.current.get(id) ?? 0))
        } catch (e) {
          // Someone else changed it: retry once on the server's version, when the 409 tells it.
          const server = conflictItem(e)
          if (!server) throw e
          r = await send(server.version)
        }
        qtyVersions.current.set(id, r.version)
        setItems((l) => l.map((i) => (i.id === id ? { ...i, version: Math.max(i.version, r.version) } : i)))
      } catch (e) {
        // Undo the burst unless a newer one has started meanwhile.
        if (!qtyTimers.current.has(id)) rollback(id, base)
        fail(e)
      } finally {
        qtyInFlight.current--
        refresh()
      }
    })
  }

  /** −/+ shows at once (from the current cache value); quick taps coalesce into one PATCH. */
  const stepQuantity = (id: string, direction: 1 | -1) => {
    const item = find(id)
    if (!item) return
    const quantity = stepWhole(item.quantity, direction)
    if (!(quantity > 0)) return
    void qc.cancelQueries({ queryKey: keys.shopping })
    if (!qtyBase.current.has(id)) qtyBase.current.set(id, item)
    setItems((l) => l.map((i) => (i.id === id ? { ...i, quantity, line_total: null } : i)))
    const timers = qtyTimers.current
    const pending = timers.get(id)
    if (pending) clearTimeout(pending)
    timers.set(
      id,
      setTimeout(() => {
        timers.delete(id)
        flushQuantity(id)
      }, QUANTITY_DEBOUNCE_MS),
    )
  }

  /**
   * Name / store / icon / note from the edit dialog; only changed fields are sent (null clears).
   * `shownStore` is the store the dialog started with (the item's own, its tag's or its offer's).
   * "Any store" on an item whose offer or tagged name implies a store is stored as "*".
   */
  const update = async (item: ShoppingItem, shownStore: string | null, c: EditChanges) => {
    const parsed = parseItemName(item.name)
    const impliesStore = !!item.offer_id || parsed.tagged
    const body: Record<string, unknown> = {}
    const name = c.name.trim()
    if (name && name !== parsed.title) {
      body.name = name
      // A tagged name ("Skyr (Lidl - 12kr)") carries store and price: keep them when the tag goes.
      if (parsed.tagged) {
        body.store = c.store ?? ANY_STORE_VALUE
        if (ownPrice(item) == null && !item.sale_ended && parsed.price != null) body.price = parsed.price
      }
    }
    if (c.store !== shownStore) body.store = c.store ?? (impliesStore ? ANY_STORE_VALUE : null)
    if ((c.icon ?? '') !== (item.icon ?? '')) body.icon = c.icon
    if ((c.note ?? '') !== (item.note ?? '')) body.note = c.note
    if (c.price !== undefined && (c.price !== ownPrice(item) || (c.price != null && c.saveAsNormal))) {
      body.price = c.price
      if (c.price != null && c.saveAsNormal) body.save_as_normal = true
    }
    if (!Object.keys(body).length) return
    const { save_as_normal: _normal, ...local } = body // eslint-disable-line @typescript-eslint/no-unused-vars
    const prev = await optimistic(item.id, (l) => l.map((i) => (i.id === item.id ? { ...i, ...local, ...('price' in local ? { line_total: null } : {}) } : i)))
    await perform(
      () => patch<ShoppingItem>(`/shopping/${item.id}`, body, { headers: { 'If-Match': String(item.version) } }),
      { id: item.id, prev },
    )
  }

  /** Set (or clear) the price from the row; `saveAsNormal` also keeps it as the verified normal price. */
  const setPrice = async (item: ShoppingItem, price: number | null, saveAsNormal: boolean) => {
    if (price === ownPrice(item)) {
      if (!(saveAsNormal && price != null)) return
    }
    const body: Record<string, unknown> = { price }
    if (price != null && saveAsNormal) body.save_as_normal = true
    const prev = await optimistic(item.id, (l) => l.map((i) => (i.id === item.id ? { ...i, price, line_total: null } : i)))
    await perform(
      () => patch<ShoppingItem>(`/shopping/${item.id}`, body, { headers: { 'If-Match': String(item.version) } }),
      { id: item.id, prev },
    )
  }

  /** Link the item to an offer in place: it keeps quantity, note, icon and product; the server fills store and price. */
  const linkOffer = async (item: ShoppingItem, o: Offer) => {
    try {
      await link.mutateAsync({ item, offerId: o.id })
      toast.push(t('shopping.linkedOffer', { label: offerLabel(o) }), 'success')
    } catch (e) {
      fail(e)
    }
  }

  /** Undo a link to an offer: the item goes back to a plain one, without the offer's store and price. */
  const unlinkOffer = async (entry: Entry<ShoppingItem>) => {
    const { item } = entry
    const body = unlinkPatch(entry)
    const prev = await optimistic(item.id, (l) =>
      l.map((i) =>
        i.id === item.id
          ? { ...i, ...body, line_total: null, store_offer_id: null, store_offer_price: null, store_offer_until: null, ...('price' in body ? { price_is_sale: false, sale_ended: false } : {}) }
          : i,
      ),
    )
    const saved = await perform(
      () => patch<ShoppingItem>(`/shopping/${item.id}`, body, { headers: { 'If-Match': String(item.version) } }),
      { id: item.id, prev },
    )
    if (saved) toast.push(t('shopping.unlinked', { name: entry.title }), 'success')
  }

  // Deletes by item id, resolving to whether the delete landed, so an Undo can wait for it.
  const deletes = useRef(new Map<string, Promise<boolean>>())

  /** Undo a delete: once the delete has landed, re-create the item with its fields, offer link and tick. */
  const restore = async (i: ShoppingItem) => {
    const pending = deletes.current.get(i.id)
    deletes.current.delete(i.id)
    if (pending && !(await pending)) {
      // The delete failed and was rolled back: the item is still there.
      refresh()
      return
    }
    const prev = await optimistic(i.id, (l) => (l.some((x) => x.id === i.id) ? l : [...l, i]))
    await perform(
      async () => {
        const body: Record<string, unknown> = { name: i.name, quantity: i.quantity }
        if (i.product_id) body.product_id = i.product_id
        if (i.unit) body.unit = i.unit
        if (i.category_id) body.category_id = i.category_id
        if (i.note) body.note = i.note
        if (i.store) body.store = i.store
        if (i.icon) body.icon = i.icon
        if (i.price != null) body.price = i.price
        const created = await post<ShoppingItem>('/shopping', body)
        if (!i.offer_id && !i.checked) return created
        // A product item merged into an open one for the same product: leave that one alone.
        if (i.product_id && created.quantity !== i.quantity) return created
        const fix: Record<string, unknown> = {}
        if (i.offer_id) {
          fix.offer_id = i.offer_id
          // keep the item's own store and price, not the offer's
          fix.store = i.store ?? null
          fix.price = i.price ?? null
        }
        if (i.checked) fix.checked = true
        try {
          return await patch<ShoppingItem>(`/shopping/${created.id}`, fix, {
            headers: { 'If-Match': String(created.version) },
          })
        } catch (e) {
          // A vanished offer (404) just leaves the item unlinked, without an error; keep the tick.
          if (e instanceof ApiError && e.status === 404) return i.checked ? patchChecked(created.id, true) : created
          throw e
        }
      },
      { id: i.id, prev },
    )
  }

  const remove = async (item: ShoppingItem) => {
    const prev = await optimistic(item.id, (l) => l.filter((i) => i.id !== item.id))
    const job = perform(() => del(`/shopping/${item.id}`).then(() => true), { id: item.id, prev }).then((ok) => ok === true)
    deletes.current.set(item.id, job)
    toast.push(t('shopping.deleted', { name: parseItemName(item.name).title }), 'info', {
      label: t('shopping.undo'),
      onClick: () => void restore(item),
    })
  }

  const clearChecked = () => perform(() => post('/shopping/clear-checked'))
  const reset = () => perform(() => post('/shopping/clear'))

  return { addText, addProduct, addFromOffer, toggle, stepQuantity, update, setPrice, linkOffer, unlinkOffer, remove, restore, clearChecked, reset }
}
