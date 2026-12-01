import { useState } from 'react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { ApiError, patch } from '../api/client'
import { useInvalidateStock } from '../api/queries'
import type { Product } from '../api/types'
import { conflictProduct, ProductForm } from './ProductForm'
import { useToast } from './Toast'
import { Modal } from './ui'

/**
 * Edit a product in a modal (PATCH with If-Match). A 409 offers the server's copy; a changed
 * pieces-per-package can rescale the current stock in the same request (`?convert_stock=true`).
 */
export function ProductEditModal({
  product,
  stockQuantity,
  onClose,
}: {
  /** null = closed */
  product: Product | null
  stockQuantity: number
  onClose: () => void
}) {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const toast = useToast()
  const invalidateStock = useInvalidateStock()
  const [conflict, setConflict] = useState<Product | null>(null)
  // the server's copy after "Reload": newer than the snapshot the page passed in
  const [base, setBase] = useState<Product | null>(null)
  const current = base && product && base.id === product.id && base.version >= product.version ? base : product

  const refreshAll = () => {
    void invalidateStock()
    void qc.invalidateQueries({ queryKey: ['inventory-detail'] })
    void qc.invalidateQueries({ queryKey: ['products'] })
  }
  const close = () => {
    setConflict(null)
    setBase(null)
    onClose()
  }

  const save = useMutation({
    mutationFn: ({ body, convertStock }: { body: Record<string, unknown>; convertStock?: boolean }) =>
      patch<Product>(`/products/${current!.id}${convertStock ? '?convert_stock=true' : ''}`, body, {
        headers: { 'If-Match': String(current!.version) },
      }),
    onSuccess: () => {
      close()
      refreshAll()
      toast.push(t('common.saved'), 'success')
    },
    onError: (e) => {
      const c = conflictProduct(e)
      if (c || (e instanceof ApiError && e.status === 409)) {
        setConflict(c ?? current)
        toast.push(t('product.conflictTitle'), 'error')
      } else toast.push(t('common.saveFailed'), 'error')
    },
  })

  return (
    <Modal open={!!product} onClose={close} title={t('common.edit')}>
      {product && (
        <ProductForm
          key={`${product.id}:${conflict?.version ?? current!.version}`}
          initial={conflict ?? current!}
          stockQuantity={stockQuantity}
          saving={save.isPending}
          conflict={conflict}
          onReload={(server) => {
            setBase(server)
            setConflict(null)
            refreshAll()
          }}
          onSubmit={(body, opts) => save.mutate({ body, convertStock: opts?.convertStock })}
          onCancel={close}
        />
      )}
    </Modal>
  )
}
