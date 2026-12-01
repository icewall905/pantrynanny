import { useEffect, useRef, useState, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { ArrowUpDown, Check, ChevronDown, LayoutList, List, MapPin, Store } from 'lucide-react'
import { enumKey, formatKr, GROUP_BYS, SORT_BYS, storeColor, textOn, type GroupBy, type SortBy } from '../../lib/offers'
import { Modal } from '../ui'
import { cn } from '../../lib/format'
import { StoreBadge } from './ItemRow'

const GROUP_ICONS = { store: Store, aisle: LayoutList, none: List } as const

/** "Shopping at" button, hidden-items link, group segmented control and the sort menu. */
export function ListControls({
  openSum,
  openEstimated = false,
  atStore,
  groupBy,
  sort,
  hidden,
  onGroupBy,
  onSort,
  onPickStore,
  onShowAll,
}: {
  openSum: number
  /** the sum includes estimated prices */
  openEstimated?: boolean
  atStore: string | null
  groupBy: GroupBy
  sort: SortBy
  hidden: number
  onGroupBy: (g: GroupBy) => void
  onSort: (s: SortBy) => void
  onPickStore: () => void
  onShowAll: () => void
}) {
  const { t } = useTranslation()
  const options = GROUP_BYS.filter((g) => !(atStore && g === 'store'))
  return (
    <div className="mb-3 space-y-2">
      <button
        type="button"
        onClick={onPickStore}
        aria-label={t('shopping.shoppingAtLabel', { store: atStore ?? t('shopping.allStores') })}
        className="flex min-h-12 w-full items-center gap-3 rounded-2xl bg-surface px-4 text-left ring-1 ring-cream-200 hover:bg-cream-100"
      >
        <MapPin className="size-5 text-leaf-600" aria-hidden />
        <span className="text-sm text-ink-500">{t('shopping.shoppingAt')}</span>
        <span className="min-w-0 flex-1 truncate font-semibold">{atStore ? <StoreBadge store={atStore} className="text-xs" /> : t('shopping.allStores')}</span>
        <ChevronDown className="size-5 text-ink-500" aria-hidden />
      </button>
      {hidden > 0 && (
        <button type="button" onClick={onShowAll} className="min-h-9 rounded-lg px-1 text-sm font-semibold text-leaf-700 hover:underline">
          {t('shopping.hidden', { count: hidden })}
        </button>
      )}
      <div className="flex items-center gap-2">
        <div role="group" aria-label={t('shopping.groupLabel')} className="flex flex-1 rounded-full bg-cream-200/70 p-1">
          {options.map((g) => {
            const Icon = GROUP_ICONS[g]
            const on = g === groupBy
            return (
              <button
                key={g}
                type="button"
                aria-pressed={on}
                onClick={() => onGroupBy(g)}
                className={cn(
                  'flex min-h-10 flex-1 items-center justify-center gap-1.5 rounded-full px-2 text-sm font-semibold transition-colors',
                  on ? 'bg-surface text-ink-900 shadow-sm' : 'text-ink-500 hover:text-ink-900',
                )}
              >
                <Icon className="size-4" aria-hidden />
                {t(enumKey('groupBy', g))}
              </button>
            )
          })}
        </div>
        <SortMenu sort={sort} onSort={onSort} />
      </div>
      {openSum > 0 && (
        <p className="px-1 text-sm text-ink-500">{t(openEstimated ? 'shopping.sumEstimated' : 'shopping.sum', { sum: formatKr(openSum) })}</p>
      )}
    </div>
  )
}

function SortMenu({ sort, onSort }: { sort: SortBy; onSort: (s: SortBy) => void }) {
  const { t } = useTranslation()
  const [open, setOpen] = useState(false)
  const ref = useRef<HTMLDivElement>(null)
  useEffect(() => {
    if (!open) return
    const onDoc = (e: Event) => !ref.current?.contains(e.target as Node) && setOpen(false)
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && setOpen(false)
    document.addEventListener('mousedown', onDoc)
    document.addEventListener('keydown', onKey)
    return () => {
      document.removeEventListener('mousedown', onDoc)
      document.removeEventListener('keydown', onKey)
    }
  }, [open])
  return (
    <div className="relative" ref={ref}>
      <button
        type="button"
        aria-haspopup="menu"
        aria-expanded={open}
        aria-label={t('shopping.sortLabel', { sort: t(enumKey('sortBy', sort)) })}
        title={t('shopping.sort')}
        onClick={() => setOpen((o) => !o)}
        className="grid size-12 place-items-center rounded-full bg-surface ring-1 ring-cream-200 hover:bg-cream-100"
      >
        <ArrowUpDown className="size-5" />
      </button>
      {open && (
        <div role="menu" aria-label={t('shopping.sort')} className="pn-pop absolute right-0 z-30 mt-1 min-w-52 rounded-2xl bg-surface p-1.5 shadow-xl ring-1 ring-cream-200">
          {SORT_BYS.map((s) => (
            <button
              key={s}
              type="button"
              role="menuitemradio"
              aria-checked={s === sort}
              onClick={() => {
                onSort(s)
                setOpen(false)
              }}
              className="flex min-h-11 w-full items-center gap-2 rounded-xl px-3 text-left text-sm hover:bg-cream-100"
            >
              <Check className={cn('size-4 text-leaf-600', s !== sort && 'invisible')} aria-hidden />
              {t(enumKey('sortBy', s))}
            </button>
          ))}
        </div>
      )}
    </div>
  )
}

/** Pick the store you are in; "Any store" shows everything. Stores with open items first. */
export function StorePicker({
  current,
  options,
  logos,
  onPick,
  onClose,
}: {
  current: string | null
  options: { name: string; count: number }[]
  logos: Map<string, string>
  onPick: (s: string | null) => void
  onClose: () => void
}) {
  const { t } = useTranslation()
  const row = (key: string, on: boolean, onClick: () => void, children: ReactNode) => (
    <li key={key}>
      <button
        type="button"
        aria-pressed={on}
        onClick={onClick}
        className="flex min-h-12 w-full items-center gap-3 rounded-xl px-2 text-left hover:bg-cream-100"
      >
        {children}
        {on && <Check className="size-5 text-leaf-600" aria-hidden />}
      </button>
    </li>
  )
  return (
    <Modal open onClose={onClose} title={t('shopping.pickStore')}>
      <ul className="space-y-0.5">
        {row(
          '*',
          current == null,
          () => onPick(null),
          <>
            <span className="grid size-8 place-items-center text-lg" aria-hidden>
              🛒
            </span>
            <span className="flex-1 font-medium">{t('shopping.allStores')}</span>
          </>,
        )}
        {options.map((o) =>
          row(
            o.name,
            current === o.name,
            () => onPick(o.name),
            <>
              <span className="grid w-8 place-items-center">
                {logos.get(o.name) ? <img src={logos.get(o.name)} alt="" className="size-7 rounded-full bg-white object-contain" /> : (
                  <span
                    aria-hidden
                    className="grid size-7 place-items-center rounded-full text-xs font-black"
                    style={{ backgroundColor: storeColor(o.name), color: textOn(storeColor(o.name)) }}
                  >
                    {o.name.charAt(0).toUpperCase()}
                  </span>
                )}
              </span>
              <span className="flex-1">
                <span className="block font-medium">{o.name}</span>
                {o.count > 0 && <span className="block text-xs text-ink-500">{t('shopping.onListCount', { count: o.count })}</span>}
              </span>
            </>,
          ),
        )}
      </ul>
    </Modal>
  )
}
