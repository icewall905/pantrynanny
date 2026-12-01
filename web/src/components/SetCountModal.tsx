import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { UUID } from '../api/types'
import { useStockOps } from '../hooks/useStock'
import { Button, Field, Input, Modal } from './ui'

/** "What is the actual count?" – records the difference as a correction. */
export function SetCountModal({ target, onClose }: { target: CountTarget | null; onClose: () => void }) {
  return target ? <CountDialog key={target.productId} target={target} onClose={onClose} /> : null
}

export interface CountTarget {
  productId: UUID
  current: number
}

function CountDialog({ target, onClose }: { target: CountTarget; onClose: () => void }) {
  const { t } = useTranslation()
  const { setCount } = useStockOps()
  const [value, setValue] = useState(String(target.current))
  const close = onClose
  return (
    <Modal
      open
      onClose={close}
      title={t('product.setCount')}
      footer={
        <>
          <Button onClick={close}>{t('common.cancel')}</Button>
          <Button
            variant="primary"
            loading={setCount.isPending}
            onClick={() => {
              const n = Number(value.replace(',', '.'))
              if (value.trim() !== '' && Number.isFinite(n) && n >= 0 && n !== target.current)
                setCount.mutate({ productId: target.productId, current: target.current, target: n })
              close()
            }}
          >
            {t('common.save')}
          </Button>
        </>
      }
    >
      <p className="mb-3 text-sm text-ink-500">{t('product.setCountHint')}</p>
      <Field label={t('product.actualCount')}>
        {(fid) => <Input id={fid} inputMode="decimal" autoFocus value={value} onChange={(e) => setValue(e.target.value)} />}
      </Field>
    </Modal>
  )
}
