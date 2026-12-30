import { afterEach, describe, expect, it, vi } from 'vitest'
import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import '../../i18n'
import type { ShoppingItem } from '../../api/types'
import { enrichItems } from '../../lib/offers'
import { ItemRow } from './ItemRow'

const base: ShoppingItem = {
  id: 'i1', version: 1, product_id: null, name: 'Kiwi', quantity: 1, unit: null, category_id: null, note: null,
  checked: false, checked_at: null, source: 'manual', created_at: '', updated_at: '',
}

function renderRow(over: Partial<ShoppingItem>, onPrice = vi.fn()) {
  const [entry] = enrichItems([{ ...base, ...over }], [])
  render(
    <ul>
      <ItemRow entry={entry} showStore={false} atStore={null} logos={new Map()} onToggle={vi.fn()} onEdit={vi.fn()} onDelete={vi.fn()} onShowDeal={vi.fn()} onStep={vi.fn()} onPrice={onPrice} />
    </ul>,
  )
  return onPrice
}

afterEach(cleanup)

describe('ItemRow price', () => {
  it('shows an estimate with ~ and saves it as normal price by default', () => {
    const onPrice = renderRow({ estimated_price: 25, price_source: 'ai' })
    const btn = screen.getByText(/~25/)
    expect(btn.textContent).not.toMatch(/✓/)
    fireEvent.click(btn)
    const box = screen.getByRole('checkbox', { name: /normalpris/i }) as HTMLInputElement
    expect(box.checked).toBe(true)
    fireEvent.change(screen.getByLabelText(/Pris/), { target: { value: '19,5' } })
    fireEvent.click(screen.getByRole('button', { name: /Gem$/ }))
    expect(onPrice).toHaveBeenCalledWith(19.5, true)
  })

  it('takes the price per piece and shows it times the quantity', () => {
    const onPrice = renderRow({ quantity: 4, price: 3, price_source: 'manual', line_total: 12 })
    expect(screen.getByText('4 × 3 kr')).toBeInTheDocument()
    fireEvent.click(screen.getByText('12 kr'))
    const field = screen.getByLabelText('Pris pr. stk. (kr)') as HTMLInputElement
    expect(field.value).toBe('3')
    fireEvent.change(field, { target: { value: '5' } })
    fireEvent.click(screen.getByRole('button', { name: /Gem$/ }))
    expect(onPrice).toHaveBeenCalledWith(5, false)
  })

  it('shows the price of a weight as it is', () => {
    renderRow({ quantity: 500, unit: 'g', price: 40, price_source: 'manual' })
    expect(screen.getByText('40 kr')).toBeInTheDocument()
    expect(screen.queryByText(/×/)).toBeNull()
  })

  it('shows a real price without ~ and the normal-price box unticked', () => {
    renderRow({ price: 12, price_source: 'manual' })
    expect(screen.queryByText(/~/)).toBeNull()
    fireEvent.click(screen.getByText(/12 kr/))
    expect((screen.getByRole('checkbox', { name: /normalpris/i }) as HTMLInputElement).checked).toBe(false)
  })
})
