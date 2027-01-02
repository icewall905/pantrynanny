import { useState } from 'react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { post } from '../../api/client'
import type { Recipe, Slot } from '../../api/recipes'
import { todayISO } from '../../lib/format'
import { useToast } from '../Toast'
import { Button, Field, Input, Modal, Select } from '../ui'

/**
 * Put a recipe on the meal plan: day and meal. With `missing` (how many ingredients are not at home)
 * it also asks whether to add those to the shopping list: Yes and No both plan the recipe.
 */
export function PlanDialog({
  open,
  onClose,
  recipe,
  servings,
  missing,
}: {
  open: boolean
  onClose: () => void
  recipe: Pick<Recipe, 'id' | 'title'>
  servings: number
  missing?: number
}) {
  const { t } = useTranslation()
  const toast = useToast()
  const qc = useQueryClient()
  const [day, setDay] = useState(() => todayISO())
  const [slot, setSlot] = useState<Slot>('dinner')
  const ask = missing != null
  const save = useMutation({
    mutationFn: async (shop: boolean) => {
      await post('/meal-plan', { day, slot, recipe_id: recipe.id, servings })
      if (!shop) return null
      // The meal is planned now: a failure here must not look like (or invite a retry of) the whole thing.
      return post<{ added: string[] }>(`/recipes/${recipe.id}/shopping`, { servings }).catch(() => 'failed' as const)
    },
    onSuccess: (shopped) => {
      void qc.invalidateQueries({ queryKey: ['meal-plan'] })
      if (shopped) void qc.invalidateQueries({ queryKey: ['shopping'] })
      if (shopped === 'failed') toast.push(t('recipes.plannedNotShopped'), 'error')
      else if (shopped?.added.length) toast.push(t('recipes.plannedAndShopped', { count: shopped.added.length }), 'success')
      else if (shopped) toast.push(t('recipes.plannedNothingToBuy'), 'success')
      else toast.push(t('recipes.planned'), 'success')
      onClose()
    },
    onError: () => toast.push(t('common.saveFailed'), 'error'),
  })
  const busy = save.isPending
  return (
    <Modal
      open={open}
      onClose={onClose}
      title={t('recipes.planTitle')}
      footer={
        <>
          <Button className={ask ? 'mr-auto' : undefined} onClick={onClose}>
            {t('common.cancel')}
          </Button>
          {ask && (
            <Button disabled={busy || !day} loading={busy && save.variables === false} onClick={() => save.mutate(false)}>
              {t('recipes.planShopNo')}
            </Button>
          )}
          <Button variant="primary" disabled={busy || !day} loading={busy && save.variables === ask} onClick={() => save.mutate(ask)}>
            {t(ask ? 'recipes.planShopYes' : 'common.save')}
          </Button>
        </>
      }
    >
      {ask && <p className="mb-3 font-semibold">{recipe.title}</p>}
      <div className="grid gap-3 sm:grid-cols-2">
        <Field label={t('plan.day')}>{(id) => <Input id={id} type="date" value={day} onChange={(e) => setDay(e.target.value)} />}</Field>
        <Field label={t('plan.slot')}>
          {(id) => (
            <Select id={id} value={slot} onChange={(e) => setSlot(e.target.value as Slot)}>
              {(['breakfast', 'lunch', 'dinner', 'snack'] as const).map((s) => (
                <option key={s} value={s}>
                  {t(`plan.slot_${s}`)}
                </option>
              ))}
            </Select>
          )}
        </Field>
      </div>
      {ask ? (
        <div className="mt-5">
          <p className="text-base font-semibold">{t('recipes.planShopAsk')}</p>
          <p className="mt-1 text-sm text-ink-500">{missing > 0 ? t('recipes.planShopMissing', { count: missing }) : t('recipes.planShopNone')}</p>
        </div>
      ) : (
        <p className="mt-3 text-xs text-ink-500">{t('plan.noDeduction')}</p>
      )}
    </Modal>
  )
}
