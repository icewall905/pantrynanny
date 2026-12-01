import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { ClientOp, OpResult, Product } from '../api/types'
import { OfflineStore } from './store'

let n = 0
const stores: OfflineStore[] = []
function mk(name?: string) {
  const s = new OfflineStore({ dbName: name ?? `t${++n}-${Math.random()}`, autoSync: false })
  stores.push(s)
  return s
}

function product(id: string, code: string, name = 'Mælk'): Product {
  return {
    id, version: 1, name, brand: null, category_id: null, default_location_id: null, image_url: null,
    package_size: null, package_unit: null, stock_unit: 'pcs', min_stock: null, ingredients: null,
    allergens: [], nutrition: null, description: null, countries: [],
    barcodes: [{ code, raw: code, symbology: 'ean_13' }], aliases: [], status: 'known', source: 'user',
    source_attribution: null, lookup_confidence: null, locked_fields: [], created_at: '', updated_at: '', deleted_at: null,
  }
}

/** Minimal in-memory server implementing the idempotent /sync/ops contract. */
function fakeServer() {
  const seen = new Map<string, OpResult>()
  const requests: ClientOp[][] = []
  const totals = new Map<string, number>()
  const state = { all500: false, dbDown: false, fail500: new Set<string>(), down: false, dropAfterApply: false, unauth: false, rejectIds: new Set<string>() }
  const P = product('p1', '05701234567899')
  const handler = async (url: string, init?: RequestInit) => {
    if (state.down) throw new TypeError('Failed to fetch')
    if (state.unauth) return new Response('{"detail":"no"}', { status: 401, headers: { 'content-type': 'application/json' } })
    const json = (b: unknown, status = 200) =>
      new Response(JSON.stringify(b), { status, headers: { 'content-type': 'application/json' } })
    if (url.endsWith('/api/health'))
      return state.dbDown ? json({ status: 'error', db: 'down' }, 503) : json({ status: 'ok', db: 'ok' })
    if (url.endsWith('/api/sync/ops')) {
      const body = JSON.parse(String(init!.body)) as { ops: ClientOp[] }
      requests.push(body.ops)
      if (state.all500 || body.ops.some((o) => state.fail500.has(o.client_op_id))) return json({ detail: 'boom' }, 500)
      const results: OpResult[] = body.ops.map((op) => {
        const prev = seen.get(op.client_op_id)
        if (prev) return { ...prev, status: 'duplicate' }
        if (state.rejectIds.has(op.client_op_id))
          return { client_op_id: op.client_op_id, status: 'rejected', error: 'nope', error_code: 'invalid_quantity', transaction_id: null, product: null, total_quantity: null }
        const d = op.type === 'remove' ? -(op.quantity ?? 0) : op.type === 'undo' ? -1 : (op.quantity ?? 0)
        totals.set('p1', (totals.get('p1') ?? 0) + d)
        const r: OpResult = { client_op_id: op.client_op_id, status: 'applied', error: null, transaction_id: 't', product: P, total_quantity: totals.get('p1')! }
        seen.set(op.client_op_id, r)
        return r
      })
      if (state.dropAfterApply) {
        state.dropAfterApply = false
        throw new TypeError('timeout') // applied on the server, response lost
      }
      return json({ results, server_time: '' })
    }
    if (url.includes('/api/sync/snapshot'))
      return json({ cursor: 'c1', products: [P], inventory: [{ product_id: 'p1', total_quantity: totals.get('p1') ?? 0, batches: [] }], locations: [], categories: [], settings: { scan_rearm_ms: 600 } })
    if (url.includes('/api/sync/changes'))
      return json({ cursor: 'c2', products: [], inventory: [], locations: [], categories: [], full_resync_required: false })
    return json({}, 404)
  }
  return { state, requests, totals, seen, handler }
}

let srv: ReturnType<typeof fakeServer>
beforeEach(() => {
  srv = fakeServer()
  vi.stubGlobal('fetch', vi.fn((u: string, i?: RequestInit) => srv.handler(String(u), i)))
})
afterEach(async () => {
  for (const s of stores.splice(0)) await s.close()
  vi.unstubAllGlobals()
})

const add = (s: OfflineStore, over: Partial<ClientOp> = {}) =>
  s.enqueueOp({ type: 'add', barcode: '5701234567899', symbology: 'ean_13', quantity: 1, ...over })

describe('offline queue', () => {
  it('persists ops and survives a restart', async () => {
    srv.state.down = true
    const a = mk('restart-db')
    const op = await add(a)
    await a.close()
    const b = mk('restart-db')
    const pend = await b.getPending()
    expect(pend.map((p) => p.client_op_id)).toEqual([op.client_op_id])
    await b.refreshStatus()
    expect(b.getStatus().pending).toBe(1)
  })

  it('keeps ops while backend is down and uploads exactly once after reconnect', async () => {
    const s = mk()
    srv.state.down = true
    await add(s)
    await add(s)
    await s.syncNow()
    expect(s.getStatus().error).toBe('offline')
    expect(s.getStatus().online).toBe(false)
    expect((await s.getPending()).length).toBe(2)
    srv.state.down = false
    await s.syncNow()
    expect((await s.getPending()).length).toBe(0)
    expect(srv.seen.size).toBe(2)
    expect(srv.totals.get('p1')).toBe(2)
    await s.syncNow()
    expect(srv.requests.length).toBe(1) // nothing re-sent
  })

  it('handles a lost response: replay returns duplicate, applied once', async () => {
    const s = mk()
    const op = await add(s)
    // server applied it but the client never saw the response
    await srv.handler('/api/sync/ops', { method: 'POST', body: JSON.stringify({ ops: [op] }) })
    await s.syncNow()
    expect((await s.getPending()).length).toBe(0)
    expect(srv.totals.get('p1')).toBe(1)
    expect(s.getStatus().error).toBeNull()
  })

  it('moves rejected ops to failedOps, never drops them', async () => {
    const s = mk()
    const bad = await add(s)
    const good = await add(s)
    srv.state.rejectIds.add(bad.client_op_id)
    await s.syncNow()
    const failed = await s.getFailedOps()
    expect(failed.map((f) => f.client_op_id)).toEqual([bad.client_op_id])
    expect(failed[0].error).toBe('nope')
    expect((await s.getPending()).length).toBe(0)
    expect(srv.seen.has(good.client_op_id)).toBe(true)
    expect(s.getStatus().failed).toBe(1)
    await s.dismissFailedOp(bad.client_op_id)
    expect((await s.getFailedOps()).length).toBe(0)
  })

  it('uploads in order and in batches of at most 100', async () => {
    const s = mk()
    const ids: string[] = []
    for (let i = 0; i < 230; i++) ids.push((await add(s)).client_op_id)
    await s.syncNow()
    expect(srv.requests.map((r) => r.length)).toEqual([100, 100, 30])
    expect(srv.requests.flat().map((o) => o.client_op_id)).toEqual(ids)
  })

  it('computes displayed quantity = server total + pending deltas', async () => {
    const s = mk()
    const p = product('p1', '05701234567899')
    await s.cacheProduct(p)
    srv.state.down = true
    await add(s, { product_id: 'p1' })
    await add(s, { product_id: 'p1' })
    await s.enqueueOp({ type: 'remove', barcode: '5701234567899', quantity: 1 }) // resolved via barcodeIndex
    expect(await s.displayedQuantity(p)).toBe(1)
    srv.state.down = false
    srv.totals.set('p1', 5)
    await s.syncNow({ pull: true })
    // after sync: server has 5+1+1-1 = 6, nothing pending
    expect(await s.displayedQuantity(p)).toBe(6)
    srv.state.down = true
    await add(s)
    expect(await s.displayedQuantity(p)).toBe(7)
  })

  it('a packs add counts pieces_per_package pieces locally and is sent as packs', async () => {
    const s = mk()
    const p = { ...product('p1', '05701234567899'), pieces_per_package: 5 }
    await s.cacheProduct(p)
    srv.state.down = true
    await s.enqueueOp({ type: 'add', barcode: '5701234567899', symbology: 'ean_13', product_id: 'p1', packs: 1 })
    expect(await s.displayedQuantity(p)).toBe(5)
    const [rec] = await s.getPending()
    expect(rec.op.packs).toBe(1)
    expect(rec.op.quantity).toBeUndefined()
  })

  it('tracks pending quantity for barcodes unknown locally', async () => {
    const s = mk()
    await add(s, { barcode: '4000000000000' }) // not a valid ean → local:
    await add(s, { barcode: '4000000000000' })
    const { norm, product: p } = await s.lookupBarcode('4000000000000')
    expect(p).toBeNull()
    expect(await s.displayedQuantity(null, norm)).toBe(2)
  })

  it('undo of a pending op removes it from the queue and reverts quantity', async () => {
    const s = mk()
    const p = product('p1', '05701234567899')
    await s.cacheProduct(p)
    const op = await add(s)
    expect(await s.displayedQuantity(p)).toBe(1)
    expect(await s.undoScan(op.client_op_id)).toBe('removed')
    expect(await s.displayedQuantity(p)).toBe(0)
    expect((await s.getPending()).length).toBe(0)
    expect((await s.getHistory())[0].undone).toBe(true)
    expect(await s.undoScan(op.client_op_id)).toBe('noop')
  })

  it('undo of a synced op enqueues an undo op referencing the original', async () => {
    const s = mk()
    const p = product('p1', '05701234567899')
    const op = await add(s)
    await s.syncNow()
    expect(await s.undoScan(op.client_op_id)).toBe('enqueued')
    const [u] = await s.getPending()
    expect(u.op.type).toBe('undo')
    expect(u.op.undoes_client_op_id).toBe(op.client_op_id)
    expect(await s.displayedQuantity(p)).toBe(0) // server 1 + pending -1
  })

  it('pull: snapshot first, then changes; caches products by barcode', async () => {
    const s = mk()
    await s.syncNow({ pull: true })
    const r = await s.lookupBarcode('5701234567899', 'ean_13')
    expect(r.product?.id).toBe('p1')
    expect(await s.getMeta('cursor')).toBe('c1')
    await s.syncNow({ pull: true })
    expect(await s.getMeta('cursor')).toBe('c2')
  })

  it('keeps history to the last 50 scans', async () => {
    const s = mk()
    for (let i = 0; i < 55; i++) await add(s)
    expect((await s.getHistory(100)).length).toBe(50)
  })

  it('undo after an upload whose response was lost (server applied it) compensates instead of deleting', async () => {
    const s = mk()
    const p = product('p1', '05701234567899')
    await s.cacheProduct(p)
    const op = await add(s)
    srv.state.dropAfterApply = true
    await s.syncNow() // server applied, client saw a timeout
    expect(srv.totals.get('p1')).toBe(1)
    expect((await s.getPending()).length).toBe(1) // still queued: outcome unknown
    expect(await s.undoScan(op.client_op_id)).toBe('enqueued') // NOT 'removed'
    await s.syncNow()
    expect(srv.totals.get('p1')).toBe(0)
    expect((await s.getPending()).length).toBe(0)
    expect(srv.requests.at(-1)!.map((o) => o.type)).toEqual(['add', 'undo']) // replay + compensation, in order
  })

  it('marks ops as sent durably before the POST', async () => {
    const s = mk('sent-db')
    await add(s)
    srv.state.down = true
    await s.syncNow()
    await s.close()
    const again = mk('sent-db')
    expect((await again.getPending())[0].sent).toBe(true)
  })

  it('reopens a dead IndexedDB connection and retries the write once', async () => {
    const s = mk()
    const h = (await (s as unknown as { db(): Promise<{ close(): void }> }).db())
    h.close() // simulates iOS killing the connection
    const op = await add(s)
    expect((await s.getPending()).map((x) => x.client_op_id)).toEqual([op.client_op_id])
  })

  it('enqueueOp rejects (never reports success) when the write cannot be made', async () => {
    const s = mk()
    ;(s as unknown as { writeOp: () => Promise<void> }).writeOp = () => Promise.reject(new Error('disk full'))
    await expect(add(s)).rejects.toThrow('disk full')
  })

  it('pauses on 401 without backoff polling and resumes after login', async () => {
    const s = new OfflineStore({ dbName: `auth-${Math.random()}`, autoSync: true })
    stores.push(s)
    srv.state.unauth = true
    await add(s)
    await s.syncNow()
    expect(s.getStatus().error).toBe('unauthorized')
    const calls = (fetch as unknown as { mock: { calls: unknown[] } }).mock.calls.length
    await new Promise((r) => setTimeout(r, 1300)) // > first backoff step
    expect((fetch as unknown as { mock: { calls: unknown[] } }).mock.calls.length).toBe(calls)
    srv.state.unauth = false
    await s.resume()
    expect((await s.getPending()).length).toBe(0)
    expect(s.getStatus().error).toBeNull()
  })

  it('ignores the stale total of a duplicate result', async () => {
    const s = mk()
    const op = await add(s)
    await s.syncNow()
    srv.totals.set('p1', 9) // another device changed things since
    await s.setMeta('cursor', null) // force a snapshot
    await s.syncNow({ pull: true })
    // replay of the same op id (e.g. restored from backup) returns a stale total of 1
    await s.enqueueOp({ type: 'add', barcode: '5701234567899', quantity: 1, client_op_id: op.client_op_id })
    await s.syncNow()
    const p = (await s.lookupBarcode('5701234567899')).product!
    expect(await s.displayedQuantity(p)).toBe(9)
  })

  it('household switch wipes local data including unsent ops; same household keeps them', async () => {
    const s = mk()
    const me = (hid: string) => ({ user: null, household: { id: hid, name: 'h' }, kiosk: true, settings: { scan_rearm_ms: 600 } }) as never
    await s.adoptSession(me('h1'))
    srv.state.down = true
    await add(s)
    await s.clearForLogout()
    expect((await s.getPending()).length).toBe(1) // logout keeps unsent ops
    expect(await s.getMe()).toBeUndefined()
    expect((await s.adoptSession(me('h1'))).droppedPending).toBe(0)
    expect((await s.getPending()).length).toBe(1)
    expect((await s.adoptSession(me('h2'))).droppedPending).toBe(1)
    expect((await s.getPending()).length).toBe(0)
  })

  it('retryFailedOp moves failed → pending atomically', async () => {
    const s = mk()
    const bad = await add(s)
    srv.state.rejectIds.add(bad.client_op_id)
    await s.syncNow()
    srv.state.rejectIds.clear()
    await s.retryFailedOp(bad.client_op_id)
    expect((await s.getFailedOps()).length).toBe(0)
    expect((await s.getPending()).map((x) => x.client_op_id)).toEqual([bad.client_op_id])
    await s.syncNow()
    expect(srv.totals.get('p1')).toBe(1)
  })

  it('retryFailedOp of a packs add keeps it and counts pieces_per_package locally', async () => {
    const s = mk()
    const p = { ...product('p1', '05701234567899'), pieces_per_package: 5 }
    await s.cacheProduct(p)
    const bad = await s.enqueueOp({ type: 'add', barcode: '5701234567899', symbology: 'ean_13', product_id: 'p1', packs: 1 })
    srv.state.rejectIds.add(bad.client_op_id)
    await s.syncNow()
    srv.state.rejectIds.clear()
    srv.state.down = true
    await s.cacheProduct(p) // the fake server's snapshot replaced it
    await s.retryFailedOp(bad.client_op_id)
    expect((await s.getFailedOps()).length).toBe(0)
    const pend = await s.getPending()
    expect(pend.map((x) => x.client_op_id)).toEqual([bad.client_op_id])
    expect(pend[0].delta).toBe(5)
  })
})

describe('HTTP 500 handling', () => {
  it('splits a repeatedly failing batch to single ops so good ops still sync', async () => {
    const s = mk()
    const a = await add(s)
    const bad = await add(s)
    const c = await add(s)
    srv.state.fail500.add(bad.client_op_id)
    await s.syncNow() // 1st 500 on the batch: retry later
    expect(s.getStatus().error).not.toBeNull()
    await s.syncNow() // 2nd 500: split; a goes through, bad fails once more
    expect(srv.seen.has(a.client_op_id)).toBe(true)
    expect(srv.seen.has(c.client_op_id)).toBe(false)
    const pend = await s.getPending()
    expect(pend.map((p) => p.client_op_id)).toEqual([bad.client_op_id, c.client_op_id])
  })

  it('parks a single op after 5 consecutive 500s in failedOps and unblocks the queue', async () => {
    const s = mk()
    const bad = await add(s)
    const good = await add(s)
    srv.state.fail500.add(bad.client_op_id)
    for (let i = 0; i < 8; i++) await s.syncNow()
    const failed = await s.getFailedOps()
    expect(failed.map((f) => f.client_op_id)).toEqual([bad.client_op_id])
    expect(failed[0].error_code).toBe('server_error')
    expect((await s.getPending()).length).toBe(0)
    expect(srv.seen.has(good.client_op_id)).toBe(true)
    // retryable
    srv.state.fail500.clear()
    await s.retryFailedOp(bad.client_op_id)
    await s.syncNow()
    expect(srv.seen.has(bad.client_op_id)).toBe(true)
  })

  it('keeps retrying forever on 503 / network errors (never parks)', async () => {
    const s = mk()
    await add(s)
    srv.state.down = true
    for (let i = 0; i < 8; i++) await s.syncNow()
    expect((await s.getFailedOps()).length).toBe(0)
    expect((await s.getPending()).length).toBe(1)
  })

  it('stores the server error_code on rejected ops', async () => {
    const s = mk()
    const bad = await add(s)
    srv.state.rejectIds.add(bad.client_op_id)
    await s.syncNow()
    expect((await s.getFailedOps())[0].error_code).toBe('invalid_quantity')
  })

  it('a long server-wide 500 outage (DB down) parks nothing', async () => {
    const s = mk()
    const a = await add(s)
    const b = await add(s)
    srv.state.all500 = true
    srv.state.dbDown = true
    for (let i = 0; i < 60; i++) await s.syncNow() // ~ a 15 minute outage worth of retries
    expect((await s.getFailedOps()).length).toBe(0)
    expect((await s.getPending()).length).toBe(2)
    srv.state.all500 = false
    srv.state.dbDown = false
    await s.syncNow()
    expect(srv.seen.has(a.client_op_id) && srv.seen.has(b.client_op_id)).toBe(true)
  })

  it('500s that stop being counted when the outage turns into network errors / 503', async () => {
    const s = mk()
    const bad = await add(s)
    srv.state.fail500.add(bad.client_op_id)
    for (let i = 0; i < 3; i++) await s.syncNow() // 3 healthy-server 500s
    srv.state.down = true
    await s.syncNow() // network failure resets the history
    srv.state.down = false
    for (let i = 0; i < 4; i++) await s.syncNow() // only 4 more: still below 5
    expect((await s.getFailedOps()).length).toBe(0)
    await s.syncNow()
    expect((await s.getFailedOps()).length).toBe(1)
  })

  it('dead connection: the next lookup AND enqueue both succeed (reopen + retry once)', async () => {
    const s = mk()
    const p = product('p1', '05701234567899')
    await s.cacheProduct(p)
    const h = await (s as unknown as { db(): Promise<{ close(): void }> }).db()
    h.close()
    const look = await s.lookupBarcode('5701234567899', 'ean_13')
    expect(look.product?.id).toBe('p1')
    h.close() // dies again
    await add(s)
    expect(await s.displayedQuantity(p)).toBe(1)
  })

  it('undo interleaved with the upload batch read never resurrects the op', async () => {
    const s = mk()
    const p = product('p1', '05701234567899')
    await s.cacheProduct(p)
    const op = await add(s)
    const sync = s.syncNow()
    const undo = s.undoScan(op.client_op_id) // races the batch read + sent marker
    const [, r] = await Promise.all([sync, undo])
    await s.syncNow()
    // whichever won: the server total must match what the UI says (undone → 0)
    expect(srv.totals.get('p1') ?? 0).toBe(0)
    expect(await s.displayedQuantity(p)).toBe(0)
    expect(['removed', 'enqueued']).toContain(r)
    expect((await s.getPending()).length).toBe(0)
  })

  it('removed op is never marked sent / uploaded afterwards', async () => {
    const s = mk()
    const op = await add(s)
    expect(await s.undoScan(op.client_op_id)).toBe('removed')
    await s.syncNow()
    expect(srv.requests.flat().some((o) => o.client_op_id === op.client_op_id)).toBe(false)
    expect((await s.getPending()).length).toBe(0)
  })

  it('retryFailedOp skips an op whose scan was undone meanwhile', async () => {
    const s = mk()
    const bad = await add(s)
    srv.state.rejectIds.add(bad.client_op_id)
    await s.syncNow()
    const db = (await (s as unknown as { db(): Promise<{ get(a: string, k: string): Promise<object>; put(a: string, v: object): Promise<void> }> }).db())
    const h = await db.get('scanHistory', bad.client_op_id)
    await db.put('scanHistory', { ...h, undone: true })
    srv.state.rejectIds.clear()
    await s.retryFailedOp(bad.client_op_id)
    expect((await s.getFailedOps()).length).toBe(0)
    expect((await s.getPending()).length).toBe(0)
  })
})

describe('searchProducts', () => {
  it('matches cached products by name substring, prefix matches first', async () => {
    const s = mk()
    await s.cacheProduct(product('a', '5701234567892', 'Havremælk'))
    await s.cacheProduct(product('b', '4006381333931', 'Mælk'))
    await s.cacheProduct(product('c', '9780201379624', 'Ris'))
    expect((await s.searchProducts('mæ')).map((p) => p.id)).toEqual(['b', 'a'])
    expect(await s.searchProducts('  ')).toEqual([])
  })
})
