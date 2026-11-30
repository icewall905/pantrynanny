import { useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { Check, ChevronLeft, ChevronRight, ChefHat, Pencil, Plus, RefreshCw, ShoppingBasket, Trash2 } from 'lucide-react'
import { del, get, patch, post } from '../api/client'
import { combineMeal, type CombinedMeal, type Meal, type RecipeSummary, type Slot } from '../api/recipes'
import { Badge, Button, ErrorState, Field, Input, ListSkeleton, Modal, PageHeader, Select } from '../components/ui'
import { useToast } from '../components/Toast'
import { SearchField } from '../components/SearchField'
import { cn, formatQty, todayISO } from '../lib/format'

const SLOTS: Slot[] = ['breakfast', 'lunch', 'dinner', 'snack']

function monday(d: Date) {
  const x = new Date(d.getFullYear(), d.getMonth(), d.getDate())
  x.setDate(x.getDate() - ((x.getDay() + 6) % 7))
  return x
}
const iso = (d: Date) => todayISO(d)
const cap = (s: string) => s.charAt(0).toUpperCase() + s.slice(1)
const addDays = (d: Date, n: number) => new Date(d.getFullYear(), d.getMonth(), d.getDate() + n)

export default function MealPlanPage() {
  const { t, i18n } = useTranslation()
  const qc = useQueryClient()
  const toast = useToast()
  // the week lives in the URL (?week=YYYY-MM-DD), so coming back from a recipe lands on the same week
  const [sp, setSp] = useSearchParams()
  const [thisWeek] = useState(() => monday(new Date()))
  const fromUrl = /^\d{4}-\d{2}-\d{2}$/.test(sp.get('week') ?? '') ? new Date(`${sp.get('week')}T00:00:00`) : null
  const start = fromUrl && !Number.isNaN(fromUrl.getTime()) ? monday(fromUrl) : thisWeek
  const setStart = (d: Date) =>
    setSp(
      (prev) => {
        const next = new URLSearchParams(prev)
        if (iso(d) === iso(thisWeek)) next.delete('week')
        else next.set('week', iso(d))
        return next
      },
      { replace: true },
    )
  const [dialog, setDialog] = useState<{ day: string; meal?: Meal } | null>(null)
  const [combined, setCombined] = useState<{ day: string; slot: Slot } | null>(null)
  const startIso = iso(start)
  const plan = useQuery({ queryKey: ['meal-plan', startIso], queryFn: () => get<Meal[]>(`/meal-plan?start=${startIso}&days=7`) })
  const refresh = () => void qc.invalidateQueries({ queryKey: ['meal-plan'] })
  const toggle = useMutation({ mutationFn: (m: Meal) => patch(`/meal-plan/${m.id}`, { cooked: !m.cooked_at }), onSuccess: refresh })
  const remove = useMutation({ mutationFn: (m: Meal) => del(`/meal-plan/${m.id}`), onSuccess: refresh })
  const shop = useMutation({
    mutationFn: () => post<{ added: string[] }>('/meal-plan/shopping', { start: startIso, days: 7 }),
    onSuccess: (r) => {
      void qc.invalidateQueries({ queryKey: ['shopping'] })
      void qc.invalidateQueries({ queryKey: ['dashboard'] })
      toast.push(r.added.length ? t('plan.shopped', { count: r.added.length, names: r.added.slice(0, 4).join(', ') }) : t('plan.nothingToBuy'), 'success')
    },
    onError: () => toast.push(t('common.saveFailed'), 'error'),
  })
  const days = Array.from({ length: 7 }, (_, i) => addDays(start, i))
  const today = todayISO()

  return (
    <>
      <PageHeader
        title={t('plan.title')}
        subtitle={t('plan.subtitle')}
        actions={
          <Button onClick={() => shop.mutate()} loading={shop.isPending} disabled={!plan.data?.some((m) => m.recipe_id && !m.cooked_at)} data-testid="plan-shop">
            <ShoppingBasket className="size-4" /> {t('plan.shopWeek')}
          </Button>
        }
      />
      <div className="mb-4 flex items-center gap-2">
        <Button size="sm" variant="ghost" aria-label={t('plan.prev')} onClick={() => setStart(addDays(start, -7))}>
          <ChevronLeft className="size-5" />
        </Button>
        <div className="min-w-0 flex-1 text-center font-semibold">
          {start.toLocaleDateString(i18n.language, { day: 'numeric', month: 'short' })} – {addDays(start, 6).toLocaleDateString(i18n.language, { day: 'numeric', month: 'short' })}
        </div>
        <Button size="sm" variant="ghost" aria-label={t('plan.next')} onClick={() => setStart(addDays(start, 7))}>
          <ChevronRight className="size-5" />
        </Button>
      </div>
      {plan.isError ? (
        <ErrorState error={plan.error} onRetry={() => void plan.refetch()} />
      ) : !plan.data ? (
        <ListSkeleton rows={7} />
      ) : (
        <ol className="grid gap-4 xl:grid-cols-2" data-testid="plan-week">
          {days.map((d) => {
            const key = iso(d)
            const meals = plan.data.filter((m) => m.day === key)
            return (
              <li key={key} className={cn('rounded-3xl bg-surface p-4 ring-1 ring-cream-200 sm:p-5', key === today && 'ring-2 ring-leaf-500/60')} data-testid="plan-day">
                <div className="mb-3 flex items-center justify-between">
                  <h2 className="text-lg font-semibold">{cap(d.toLocaleDateString(i18n.language, { weekday: 'long', day: 'numeric', month: 'short' }))}</h2>
                  <Button size="sm" variant="ghost" aria-label={t('plan.add')} onClick={() => setDialog({ day: key })}>
                    <Plus className="size-4" />
                  </Button>
                </div>
                {meals.length === 0 ? (
                  <p className="text-sm text-ink-500">{t('plan.empty')}</p>
                ) : (
                  <div className="space-y-3">
                    {/* only the meals of the day that have something planned take up room */}
                    {SLOTS.filter((sl) => meals.some((m) => m.slot === sl)).map((sl) => (
                      <section key={sl} data-testid={`plan-slot-${sl}`}>
                        <div className="mb-1.5 flex items-center justify-between gap-2">
                          <h3 className="text-xs font-semibold uppercase tracking-wide text-ink-500">{t(`plan.slot_${sl}`)}</h3>
                          {/* several recipes in one meal: one coordinated cooking plan (AI) */}
                          {meals.filter((m) => m.slot === sl && m.recipe_id).length >= 2 && (
                            <Button size="sm" variant="ghost" onClick={() => setCombined({ day: key, slot: sl })} data-testid="plan-combine">
                              <ChefHat className="size-4" /> {t('plan.combine')}
                            </Button>
                          )}
                        </div>
                        <ul className="space-y-1.5">
                          {meals
                            .filter((m) => m.slot === sl)
                            .map((m) => (
                              <MealRow key={m.id} m={m} onToggle={() => toggle.mutate(m)} onRemove={() => remove.mutate(m)} onEdit={() => setDialog({ day: m.day, meal: m })} />
                            ))}
                        </ul>
                      </section>
                    ))}
                  </div>
                )}
              </li>
            )
          })}
        </ol>
      )}
      <p className="mt-4 text-xs text-ink-500">{t('plan.noDeduction')}</p>
      {combined && <CombinedMealModal day={combined.day} slot={combined.slot} onClose={() => setCombined(null)} />}
      {dialog && <MealDialog day={dialog.day} meal={dialog.meal} onClose={() => setDialog(null)} onSaved={refresh} />}
    </>
  )
}

function MealRow({ m, onToggle, onRemove, onEdit }: { m: Meal; onToggle: () => void; onRemove: () => void; onEdit: () => void }) {
  const { t } = useTranslation()
  return (
    <li className="flex items-center gap-2 rounded-2xl bg-cream-50 px-3 py-2.5 ring-1 ring-cream-200" data-testid="plan-meal">
      <button
        type="button"
        aria-label={m.cooked_at ? t('plan.markNotCooked') : t('plan.markCooked')}
        onClick={onToggle}
        className={cn('grid size-7 shrink-0 place-items-center rounded-full ring-1', m.cooked_at ? 'bg-leaf-600 text-white ring-leaf-600' : 'ring-cream-200')}
      >
        {m.cooked_at && <Check className="size-4" />}
      </button>
      <div className="min-w-0 flex-1">
        {m.recipe_id ? (
          <Link to={`/recipes/${m.recipe_id}?entry=${m.id}${m.servings ? `&servings=${m.servings}` : ''}`} className={cn('block truncate font-medium hover:underline', m.cooked_at && 'line-through opacity-60')}>
            {m.recipe_title}
          </Link>
        ) : (
          <button type="button" onClick={onEdit} className={cn('block w-full truncate text-left font-medium', m.cooked_at && 'line-through opacity-60')}>
            {m.title}
          </button>
        )}
        {(m.note || m.servings || (m.missing != null && !m.cooked_at)) && (
          <div className="mt-0.5 flex flex-wrap items-center gap-x-2 gap-y-1 text-xs text-ink-500">
            {m.missing != null && !m.cooked_at && <MissingBadge m={m} />}
            {(m.note || m.servings) && <span className="min-w-0 truncate">{[m.servings ? t('plan.servingsN', { count: m.servings }) : null, m.note].filter(Boolean).join(' · ')}</span>}
          </div>
        )}
      </div>
      <button type="button" aria-label={t('plan.edit')} onClick={onEdit} className="grid size-8 place-items-center rounded-xl text-ink-500 hover:bg-cream-200/70" data-testid="plan-edit">
        <Pencil className="size-4" />
      </button>
      <button type="button" aria-label={t('common.delete')} onClick={onRemove} className="grid size-8 place-items-center rounded-xl text-ink-500 hover:bg-cream-200/70">
        <Trash2 className="size-4" />
      </button>
    </li>
  )
}

/** "3 missing": hover (or tap) shows which ingredients. */
function MissingBadge({ m }: { m: Meal }) {
  const { t } = useTranslation()
  const names = m.missing_items ?? []
  if (!m.missing) return <Badge tone="good">{t('recipes.ready')}</Badge>
  return (
    <span className="group relative shrink-0" tabIndex={0} aria-label={`${t('recipes.missingN', { count: m.missing })}: ${names.join(', ')}`} data-testid="plan-missing">
      <Badge tone="warn" className="cursor-help">{t('recipes.missingN', { count: m.missing })}</Badge>
      {names.length > 0 && (
        <span
          role="tooltip"
          className="pointer-events-none invisible absolute left-0 top-full z-20 mt-1 w-56 rounded-xl bg-night p-3 text-xs text-white opacity-0 shadow-lg ring-1 ring-white/15 transition-opacity group-hover:visible group-hover:opacity-100 group-focus:visible group-focus:opacity-100"
        >
          <span className="mb-1 block font-semibold">{t('plan.missingTitle')}</span>
          <span className="block space-y-0.5">
            {names.map((n, i) => (
              <span key={`${n}-${i}`} className="block">
                • {n}
              </span>
            ))}
          </span>
        </span>
      )}
    </span>
  )
}

/** Add a meal, or change one (day, meal, recipe, what, servings, note). */
function MealDialog({ day: initialDay, meal, onClose, onSaved }: { day: string; meal?: Meal; onClose: () => void; onSaved: () => void }) {
  const { t } = useTranslation()
  const toast = useToast()
  const [find, setFind] = useState('')
  const recipes = useQuery({
    queryKey: ['recipes', 'all', find],
    queryFn: () => get<RecipeSummary[]>(`/recipes${find ? `?q=${encodeURIComponent(find)}` : ''}`),
    placeholderData: keepPreviousData,
  })
  const [recipe, setRecipe] = useState<{ id: string; title: string } | null>(meal?.recipe_id ? { id: meal.recipe_id, title: meal.recipe_title ?? '' } : null)
  const [day, setDay] = useState(meal?.day ?? initialDay)
  const [title, setTitle] = useState(meal?.title ?? '')
  const [slot, setSlot] = useState<Slot>(meal?.slot ?? 'dinner')
  const [servings, setServings] = useState(meal?.servings ? String(meal.servings) : '')
  const [note, setNote] = useState(meal?.note ?? '')
  const save = useMutation({
    mutationFn: () => {
      const body = {
        day,
        slot,
        recipe_id: recipe?.id ?? null,
        title: recipe ? null : title.trim(),
        servings: servings ? Number(servings) : null,
        note: note.trim() || null,
      }
      return meal ? patch(`/meal-plan/${meal.id}`, body) : post('/meal-plan', body)
    },
    onSuccess: () => {
      onSaved()
      onClose()
    },
    onError: () => toast.push(t('common.saveFailed'), 'error'),
  })
  const list = (recipes.data ?? []).slice(0, 30)
  return (
    <Modal
      open
      onClose={onClose}
      title={meal ? t('plan.editTitle') : t('plan.addTitle')}
      footer={
        <>
          <Button onClick={onClose}>{t('common.cancel')}</Button>
          <Button variant="primary" loading={save.isPending} disabled={(!recipe && !title.trim()) || !day} onClick={() => save.mutate()} data-testid="plan-save">
            {t('common.save')}
          </Button>
        </>
      }
    >
      <div className="space-y-3">
        <Field label={t('plan.recipe')} hint={t('plan.recipeHint')}>
          {(id) =>
            recipe ? (
              <div className="flex items-center gap-2 rounded-xl bg-leaf-600/10 px-3 py-2 ring-1 ring-leaf-600/30" data-testid="plan-recipe-chosen">
                <span className="min-w-0 flex-1 truncate font-medium">{recipe.title}</span>
                <Button size="sm" variant="ghost" onClick={() => setRecipe(null)}>
                  {t('plan.changeRecipe')}
                </Button>
              </div>
            ) : (
              <div className="space-y-2">
                <SearchField id={id} value={find} onSearch={setFind} placeholder={t('plan.findRecipe')} data-testid="plan-recipe-search" />
                <ul className="max-h-56 overflow-y-auto rounded-xl ring-1 ring-cream-200" data-testid="plan-recipe-list">
                  <li>
                    <button type="button" className="w-full px-3 py-2 text-left text-sm text-ink-500 hover:bg-cream-100" onClick={() => setRecipe(null)}>
                      {t('plan.noRecipe')}
                    </button>
                  </li>
                  {list.map((s) => (
                    <li key={s.recipe.id}>
                      <button
                        type="button"
                        className="flex w-full items-center gap-2 px-3 py-2 text-left text-sm hover:bg-cream-100"
                        onClick={() => setRecipe({ id: s.recipe.id, title: s.recipe.title })}
                      >
                        <span className="min-w-0 flex-1 truncate font-medium">{s.recipe.title}</span>
                        <span className="shrink-0 text-xs text-ink-500">{s.availability.missing ? t('recipes.missingN', { count: s.availability.missing }) : '✓'}</span>
                      </button>
                    </li>
                  ))}
                  {recipes.data && list.length === 0 && <li className="px-3 py-2 text-sm text-ink-500">{t('plan.noRecipeFound')}</li>}
                </ul>
              </div>
            )
          }
        </Field>
        {!recipe && <Field label={t('plan.freeText')}>{(id) => <Input id={id} value={title} maxLength={200} onChange={(e) => setTitle(e.target.value)} placeholder={t('plan.freeTextPh')} />}</Field>}
        <div className="grid grid-cols-2 gap-3">
          <Field label={t('plan.day')}>{(id) => <Input id={id} type="date" value={day} onChange={(e) => setDay(e.target.value)} data-testid="plan-day-input" />}</Field>
          <Field label={t('plan.slot')}>
            {(id) => (
              <Select id={id} value={slot} onChange={(e) => setSlot(e.target.value as Slot)}>
                {SLOTS.map((s) => (
                  <option key={s} value={s}>
                    {t(`plan.slot_${s}`)}
                  </option>
                ))}
              </Select>
            )}
          </Field>
          <Field label={t('recipes.fServings')}>{(id) => <Input id={id} inputMode="numeric" value={servings} onChange={(e) => setServings(e.target.value.replace(/\D/g, ''))} placeholder="–" />}</Field>
          <Field label={t('plan.note')}>{(id) => <Input id={id} value={note} maxLength={500} onChange={(e) => setNote(e.target.value)} />}</Field>
        </div>
      </div>
    </Modal>
  )
}

/** "Complete recipe": the slot's recipes as one plan — ingredients per dish, one timeline, tips. */
function CombinedMealModal({ day, slot, onClose }: { day: string; slot: Slot; onClose: () => void }) {
  const { t, i18n } = useTranslation()
  const qc = useQueryClient()
  const locale = i18n.language.startsWith('en') ? 'en' : 'da'
  const queryKey = ['meal-combined', day, slot, locale]
  const q = useQuery({ queryKey, queryFn: () => combineMeal({ day, slot, locale }), staleTime: 0, gcTime: 0, retry: false })
  const regen = useMutation({
    mutationFn: () => combineMeal({ day, slot, locale, refresh: true }),
    onSuccess: (r) => qc.setQueryData(queryKey, r),
  })
  const busy = q.isFetching || regen.isPending
  const plan = regen.isPending ? undefined : q.data
  const error = regen.error ?? q.error
  return (
    <Modal
      open
      onClose={onClose}
      title={plan?.title ?? t('plan.combineTitle')}
      footer={
        <Button variant="ghost" onClick={() => regen.mutate()} disabled={busy} data-testid="plan-combine-regenerate">
          <RefreshCw className="size-4" /> {t('plan.combineRegenerate')}
        </Button>
      }
    >
      {busy ? (
        <div className="flex flex-col items-center gap-3 py-10 text-center text-sm text-ink-500" role="status">
          <RefreshCw className="size-6 animate-spin" />
          {t('plan.combineLoading')}
        </div>
      ) : error ? (
        <ErrorState error={error} onRetry={() => void q.refetch()} />
      ) : plan ? (
        <CombinedMealView plan={plan} />
      ) : null}
    </Modal>
  )
}

function CombinedMealView({ plan }: { plan: CombinedMeal }) {
  const { t, i18n } = useTranslation()
  const dish = (d: string) => (d === 'all' ? t('plan.combineAll') : d)
  const groups = [...new Set([...plan.dishes, ...plan.ingredients.map((i) => i.dish)])]
    .map((d) => [d, plan.ingredients.filter((i) => i.dish === d)] as const)
    .filter(([, items]) => items.length > 0)
  return (
    <div className="space-y-5" data-testid="plan-combined">
      <p className="text-xs text-ink-500">{t('plan.combineTotal', { min: plan.total_minutes, dishes: plan.dishes.join(', ') })}</p>
      <section>
        <h3 className="mb-2 font-semibold">{t('plan.combineIngredients')}</h3>
        <div className="space-y-3">
          {groups.map(([d, items]) => (
            <div key={d}>
              <h4 className="mb-1 text-sm font-semibold text-leaf-700">{dish(d)}</h4>
              <ul className="space-y-0.5 text-sm">
                {items.map((i, n) => (
                  <li key={`${i.name}-${n}`} className="flex gap-3">
                    <span className="w-20 shrink-0 font-medium tabular-nums">{[i.amount != null ? formatQty(i.amount, i18n.language) : null, i.unit].filter(Boolean).join(' ')}</span>
                    <span className="min-w-0">{i.name}</span>
                  </li>
                ))}
              </ul>
            </div>
          ))}
        </div>
      </section>
      <section>
        <h3 className="mb-2 font-semibold">{t('plan.combineTimeline')}</h3>
        <ol className="space-y-2">
          {plan.timeline.map((s, n) => (
            <li key={n} className="flex gap-3 text-sm">
              <span className="w-14 shrink-0 font-semibold tabular-nums text-leaf-700">{t('plan.combineAt', { min: s.at_min })}</span>
              <div className="min-w-0">
                <p>{s.step}</p>
                <p className="text-xs text-ink-500">
                  {dish(s.dish)} {s.duration_min > 0 && t('plan.combineTakes', { min: s.duration_min })}
                </p>
              </div>
            </li>
          ))}
        </ol>
      </section>
      {plan.tips.length > 0 && (
        <section>
          <h3 className="mb-2 font-semibold">{t('plan.combineTips')}</h3>
          <ul className="list-disc space-y-1 pl-5 text-sm">
            {plan.tips.map((tip, n) => (
              <li key={n}>{tip}</li>
            ))}
          </ul>
        </section>
      )}
    </div>
  )
}
