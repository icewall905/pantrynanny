// Pieces vs packages: a barcode scan adds whole packs; the stock is counted in pieces.

import type { ClientOp, Product } from '../api/types'

/** Pieces in one package of the product (null / unknown / invalid = 1). */
export function piecesPerPackage(p: Pick<Product, 'pieces_per_package'> | null | undefined): number {
  const n = p?.pieces_per_package
  return n != null && Number.isFinite(n) && n > 0 ? n : 1
}

/** Optimistic change of the displayed quantity: `packs` count × pieces per package, else `quantity`. */
export function opDelta(op: Pick<ClientOp, 'type' | 'quantity' | 'packs'>, pieces: number): number {
  const amount = op.packs != null ? op.packs * (pieces > 0 ? pieces : 1) : (op.quantity ?? 0)
  if (op.type === 'add' || op.type === 'adjust') return amount
  if (op.type === 'remove') return -amount
  return 0
}

/** Stock after changing pieces-per-package from `from` to `to` (null = 1): count x to / from. */
export function convertedStock(stock: number, from: number | null | undefined, to: number | null | undefined): number {
  const a = from != null && from > 0 ? from : 1
  const b = to != null && to > 0 ? to : 1
  return Math.round(((stock * b) / a) * 1000) / 1000
}
