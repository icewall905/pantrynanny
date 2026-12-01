import { useTranslation } from 'react-i18next'
import { AISLE_BY_ID, formatKr, groupTitle, langOf, storeColor, textOn, type Group, type GroupBy } from '../../lib/offers'

/** Sticky header for a list group: name, open/total, progress bar and kr total of what is left. */
export function GroupHeader({ group, groupBy, atStore, logos }: { group: Group; groupBy: GroupBy; atStore: string | null; logos: Map<string, string> }) {
  const { t, i18n } = useTranslation()
  const lang = langOf(i18n.language)
  const raw = groupTitle(group, groupBy, lang)
  const name = raw == null ? (atStore ?? t('shopping.everything')) : 'text' in raw ? raw.text : t(raw.key, raw.values)
  const store = groupBy === 'store' && !group.isAnyStore ? group.key : groupBy === 'none' ? atStore : null
  const emoji = groupBy === 'aisle' ? AISLE_BY_ID[group.key]?.emoji : groupBy === 'store' && group.isAnyStore ? '🛒' : null
  const color = store ? storeColor(store) : null
  const logo = store ? logos.get(store) : undefined
  return (
    <div className="sticky top-14 z-10 -mx-1 rounded-2xl bg-cream-100/90 px-3 pb-2 pt-2.5 backdrop-blur-lg lg:top-0">
      <div className="flex items-center gap-2">
        {color && store && (
          <span aria-hidden className="grid size-6 shrink-0 place-items-center overflow-hidden rounded-full text-[11px] font-black" style={{ backgroundColor: color, color: textOn(color) }}>
            {logo ? <img src={logo} alt="" className="size-full bg-white object-contain" /> : store.charAt(0).toUpperCase()}
          </span>
        )}
        {emoji && <span aria-hidden>{emoji}</span>}
        <h2 className="min-w-0 flex-1 truncate text-sm font-bold uppercase tracking-wide text-ink-700">{name}</h2>
        <span className="text-xs font-semibold text-ink-500 tabular-nums">
          {group.open}/{group.total}
        </span>
        {group.sum > 0 && (
          <span className="text-xs font-bold tabular-nums">
            {group.sumEstimated ? '~' : ''}
            {formatKr(group.sum)} kr
          </span>
        )}
      </div>
      <div
        role="progressbar"
        aria-label={t('shopping.groupProgress', { done: group.done, total: group.total })}
        aria-valuemin={0}
        aria-valuemax={group.total}
        aria-valuenow={group.done}
        className="mt-2 h-1 overflow-hidden rounded-full bg-cream-200"
      >
        <div className="h-full rounded-full bg-leaf-500 transition-[width]" style={{ width: `${Math.round(group.progress * 100)}%` }} />
      </div>
    </div>
  )
}
