import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Button, Input } from '../ui'
import { parsePrice } from '../../lib/offers'

/** Small inline editor for an item's price, with "save as normal price" (default on when fixing an estimate). */
export function PriceEditor({
  initial,
  estimate,
  each,
  onSave,
  onCancel,
}: {
  initial: number | null
  /** editing an estimate: the checkbox starts ticked */
  estimate: boolean
  /** the price is for one piece (not for a whole weight or volume) */
  each: boolean
  onSave: (price: number | null, saveAsNormal: boolean) => void
  onCancel: () => void
}) {
  const { t } = useTranslation()
  const [value, setValue] = useState(initial != null ? String(initial).replace('.', ',') : '')
  const [normal, setNormal] = useState(estimate)
  const parsed = parsePrice(value)
  const submit = () => {
    if (parsed === undefined) return
    onSave(parsed, normal && parsed != null)
  }
  return (
    <form
      className="mt-1 flex w-full flex-wrap items-center gap-2 rounded-xl bg-cream-100 p-2"
      onSubmit={(e) => {
        e.preventDefault()
        submit()
      }}
      onKeyDown={(e) => e.key === 'Escape' && onCancel()}
    >
      <Input
        autoFocus
        inputMode="decimal"
        aria-label={t(each ? 'shopping.priceEachLabel' : 'shopping.priceLabel')}
        aria-invalid={parsed === undefined}
        placeholder="kr"
        className="min-h-10! w-24"
        value={value}
        onChange={(e) => setValue(e.target.value)}
      />
      <label className="flex min-h-10 items-center gap-1.5 text-xs font-medium text-ink-700">
        <input type="checkbox" className="size-4 accent-leaf-600" checked={normal} onChange={(e) => setNormal(e.target.checked)} />
        {t('shopping.saveAsNormal')}
      </label>
      <Button size="sm" variant="primary" type="submit" disabled={parsed === undefined}>
        {t('common.save')}
      </Button>
      <Button size="sm" onClick={onCancel}>
        {t('common.cancel')}
      </Button>
    </form>
  )
}
