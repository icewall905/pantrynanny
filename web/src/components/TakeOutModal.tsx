import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { InventoryItem } from '../api/types'
import { useSettings } from '../auth/AuthProvider'
import { useStockOps } from '../hooks/useStock'
import { formatQty } from '../lib/format'
import { parseTakeOut } from '../lib/inventoryView'
import { Button, Field, Input, Modal } from './ui'

/** "Tag ud…": remove a typed amount from stock (a normal, undoable remove op). */
export function TakeOutModal({ item, onClose }: { item: InventoryItem | null; onClose: () => void }) {
  return item ? <TakeOutDialog key={item.product.id} item={item} onClose={onClose} /> : null
}

function TakeOutDialog({ item, onClose }: { item: InventoryItem; onClose: () => void }) {
  const { t, i18n } = useTranslation()
  const { allow_negative_stock } = useSettings()
  const { adjustBy } = useStockOps()
  const [value, setValue] = useState('1')
  const amount = parseTakeOut(value, item.total_quantity, allow_negative_stock)
  const unit = item.product.stock_unit === 'pcs' ? '' : ` ${t(`units.${item.product.stock_unit}`)}`
  const submit = () => {
    if (amount == null) return
    adjustBy.mutate({ productId: item.product.id, delta: -amount })
    onClose()
  }
  return (
    <Modal
      open
      onClose={onClose}
      title={t('inventory.takeOutTitle', { name: item.product.name })}
      footer={
        <>
          <Button onClick={onClose}>{t('common.cancel')}</Button>
          <Button variant="primary" disabled={amount == null} onClick={submit}>
            {t('inventory.takeOutAction')}
          </Button>
        </>
      }
    >
      <form
        onSubmit={(e) => {
          e.preventDefault()
          submit()
        }}
      >
        <Field
          label={t('inventory.takeOutAmount')}
          hint={amount == null ? t('inventory.takeOutInvalid', { max: `${formatQty(item.total_quantity, i18n.language)}${unit}` }) : t('inventory.inStock', { qty: `${formatQty(item.total_quantity, i18n.language)}${unit}` })}
        >
          {(id) => <Input id={id} inputMode="decimal" autoFocus value={value} aria-invalid={amount == null} onChange={(e) => setValue(e.target.value)} />}
        </Field>
      </form>
    </Modal>
  )
}
