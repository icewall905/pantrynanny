import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { ShoppingItem } from '../../api/types'
import { useInvalidateStock } from '../../api/queries'
import { enqueueOp } from '../../offline'
import { Button, Input, Modal } from '../ui'
import { useToast } from '../Toast'

/** After shopping: put the ticked items into stock in one go (each its own undoable stock op). */
export function PutAwayDialog({ items, onClose, onDone }: { items: ShoppingItem[]; onClose: () => void; onDone: () => void }) {
  const { t, i18n } = useTranslation()
  const toast = useToast()
  const invalidate = useInvalidateStock()
  const linked = items.filter((i) => i.product_id)
  const [qty, setQty] = useState<Record<string, string>>(() => Object.fromEntries(linked.map((i) => [i.id, String(i.quantity)])))
  const [busy, setBusy] = useState(false)
  const go = async () => {
    setBusy(true)
    let n = 0
    try {
      for (const i of linked) {
        const q = Number((qty[i.id] ?? '').replace(',', '.'))
        if (!(q > 0)) continue
        await enqueueOp({ type: 'add', product_id: i.product_id, quantity: q })
        n++
      }
      void invalidate()
      onDone()
      onClose()
      toast.push(t('shopping.putAwayDone', { count: n }), 'success')
    } catch {
      toast.push(t('inventory.changeFailed'), 'error')
    } finally {
      setBusy(false)
    }
  }
  return (
    <Modal
      open
      onClose={onClose}
      title={t('shopping.putAwayTitle')}
      footer={
        <>
          <Button onClick={onClose}>{t('common.cancel')}</Button>
          <Button variant="primary" loading={busy} onClick={() => void go()} data-testid="put-away-confirm">
            {t('shopping.putAwayConfirm')}
          </Button>
        </>
      }
    >
      <p className="mb-2 text-sm text-ink-500">{t('shopping.putAwayHint')}</p>
      <ul className="divide-y divide-cream-200">
        {items.map((i) => (
          <li key={i.id} className="flex items-center gap-3 py-2">
            <span className="min-w-0 flex-1 truncate">{i.name}</span>
            {i.product_id ? (
              <>
                <Input
                  className="w-20! text-right"
                  inputMode="decimal"
                  aria-label={t('recipes.amountFor', { name: i.name })}
                  value={qty[i.id] ?? ''}
                  onChange={(e) => setQty({ ...qty, [i.id]: e.target.value })}
                />
                <span className="w-10 text-sm text-ink-500">{i.unit ? t(`units.${i.unit}`) : ''}</span>
              </>
            ) : (
              <span className="text-xs text-ink-500">{t('shopping.notLinked', { lng: i18n.language })}</span>
            )}
          </li>
        ))}
      </ul>
    </Modal>
  )
}
