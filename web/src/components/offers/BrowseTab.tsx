import { useMemo, useState, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { ArrowUpDown, CalendarDays, History, LayoutGrid, Search, Store, X } from 'lucide-react'
import type { Offer, OffersData } from '../../api/offers'
import { cn } from '../../lib/format'
import {
  AISLE_BY_ID,
  aisleCounts,
  aisleName,
  ALL_AISLES,
  ANTI_INFLAM_BY_ID,
  ANTI_INFLAM_EXCLUDED_DA,
  ANTI_INFLAM_EXCLUDED_EN,
  ANTI_INFLAM_GROUPS,
  antiInflamCounts,
  buildVocabulary,
  DATE_FILTERS,
  enumKey,
  filterOffers,
  isBrowsing,
  normalize,
  OFFER_SORTS,
  POPULAR_SEARCHES,
  QUICK_FILTERS,
  storeColor,
  storeNames,
  type BrowseFilters,
  type DateFilter,
  type OfferSort,
  type QuickFilter,
} from '../../lib/offers'
import { SearchField } from '../SearchField'
import { Button, Chip, EmptyState } from '../ui'
import { FilterMenu } from './FilterMenu'
import { OfferCard, OfferGrid } from './OfferCard'
import { useOfferLang } from './lang'
import { loadFlag, loadRecent, loadStores, pushRecent, saveFlag, saveRecent, saveStores } from './storage'
import type { OfferMarks } from './useOfferMarks'

const PAGE = 60

export function BrowseTab({ data, marks, onOpen }: { data: OffersData; marks: OfferMarks; onOpen: (o: Offer) => void }) {
  const { t } = useTranslation()
  const lang = useOfferLang()

  const [query, setQuery] = useState('')
  const [storedStores, setStoresState] = useState<ReadonlySet<string>>(() => new Set(loadStores()))
  const [aisle, setAisle] = useState<string | null>(null)
  const [quick, setQuick] = useState<ReadonlySet<QuickFilter>>(new Set())
  const [sort, setSort] = useState<OfferSort>('smart')
  const [date, setDate] = useState<DateFilter>('any')
  const [antiInflam, setAntiInflamState] = useState(() => loadFlag('antiInflam'))
  const [nonFood, setNonFoodState] = useState(() => loadFlag('nonFood'))
  const [aiGroup, setAiGroup] = useState<string | null>(null)
  const [recent, setRecent] = useState<string[]>(loadRecent)
  const [focused, setFocused] = useState(false)

  const setStores = (s: ReadonlySet<string>) => {
    setStoresState(s)
    saveStores(s)
  }
  const setAntiInflam = (on: boolean) => {
    setAntiInflamState(on)
    saveFlag('antiInflam', on)
    if (!on) setAiGroup(null)
  }
  const setNonFood = (on: boolean) => {
    setNonFoodState(on)
    saveFlag('nonFood', on)
    if (on) setAiGroup(null)
  }
  const remember = (q: string) => {
    const next = pushRecent(recent, q)
    setRecent(next)
    saveRecent(next)
  }
  const forget = () => {
    setRecent([])
    saveRecent([])
  }

  const indexed = data.indexed
  const allStores = useMemo(() => storeNames(indexed), [indexed])
  // A saved choice only counts for stores that still have offers.
  const stores = useMemo<ReadonlySet<string>>(
    () => new Set(allStores.filter((s) => storedStores.has(s))),
    [allStores, storedStores],
  )
  const vocabulary = useMemo(() => buildVocabulary(indexed), [indexed])
  const aCounts = useMemo(() => aisleCounts(indexed, marks.hidden), [indexed, marks.hidden])
  const gCounts = useMemo(() => antiInflamCounts(indexed, marks.hidden), [indexed, marks.hidden])
  const filters: BrowseFilters = {
    query,
    stores,
    aisle,
    quick,
    sort,
    date,
    antiInflam,
    aiGroup: antiInflam ? aiGroup : null,
    nonFood,
  }
  const { cheaper } = marks
  const results = useMemo(
    () =>
      filterOffers(indexed, filters, {
        hidden: marks.hidden,
        favourites: marks.favourites,
        hasCheaper: (o) => cheaper(o) != null,
      }),
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [indexed, query, stores, aisle, quick, sort, date, antiInflam, aiGroup, nonFood, marks.hidden, marks.favourites, cheaper],
  )
  // Show the first page again whenever the results change.
  const [paging, setPaging] = useState<{ of: unknown; n: number }>({ of: null, n: PAGE })
  const limit = paging.of === results ? paging.n : PAGE
  const browsing = isBrowsing(filters)

  const clearFilters = () => {
    setQuery('')
    setAisle(null)
    setAiGroup(null)
    setQuick(new Set())
    setDate('any')
    setSort('smart')
    setStores(new Set())
  }

  const toggleIn = <T,>(set: ReadonlySet<T>, v: T): Set<T> => {
    const n = new Set(set)
    if (n.has(v)) n.delete(v)
    else n.add(v)
    return n
  }

  const suggestions = useMemo(() => {
    const q = normalize(query)
    if (!q) return []
    return vocabulary
      .filter(([w]) => w.startsWith(q) && w !== q)
      .slice(0, 6)
      .map(([w]) => w)
  }, [query, vocabulary])

  const pick = (q: string) => {
    setQuery(q)
    remember(q)
    setFocused(false)
  }

  const total = antiInflam ? indexed.filter((o) => o.antiInflam != null).length : data.offers.length
  const where = (filters.aiGroup && ANTI_INFLAM_BY_ID[filters.aiGroup]) || (aisle && AISLE_BY_ID[aisle]) || null
  const whereName = where ? (lang === 'da' ? where.nameDa : where.nameEn) : null

  return (
    <div className="space-y-4">
      {/* search */}
      <div
        className="relative"
        onFocus={() => setFocused(true)}
        onBlur={(e) => !e.currentTarget.contains(e.relatedTarget as Node) && setFocused(false)}
      >
        <Search className="pointer-events-none absolute top-1/2 left-3.5 size-5 -translate-y-1/2 text-ink-500" aria-hidden />
        <SearchField
          value={query}
          onSearch={setQuery}
          delay={250}
          aria-label={t('offers.searchLabel')}
          placeholder={
            total === 0
              ? t('offers.searchHintEmpty')
              : t(antiInflam ? 'offers.searchHintAnti' : 'offers.searchHint', { count: total })
          }
          className="rounded-full pl-11"
          onKeyDown={(e) => {
            if (e.key === 'Enter') remember(e.currentTarget.value)
            if (e.key === 'Escape') e.currentTarget.blur()
          }}
        />
        {focused && (suggestions.length > 0 || !query) && (
          <div className="mt-2 flex flex-wrap items-center gap-2" aria-label={t('offers.suggestions')} role="group">
            {suggestions.map((s) => (
              <SuggestChip key={s} onPick={() => pick(s)}>
                {s}
              </SuggestChip>
            ))}
            {!query && recent.length > 0 && (
              <>
                <span className="inline-flex items-center gap-1 text-xs font-semibold text-ink-500">
                  <History className="size-3.5" aria-hidden />
                  {t('offers.recent')}
                </span>
                {recent.map((s) => (
                  <SuggestChip key={`r-${s}`} onPick={() => pick(s)}>
                    {s}
                  </SuggestChip>
                ))}
                <button type="button" onClick={forget} className="text-xs font-semibold text-ink-500 underline-offset-2 hover:underline">
                  {t('offers.forgetRecent')}
                </button>
              </>
            )}
            {!query && (
              <>
                <span className="w-full text-xs font-semibold text-ink-500 sm:w-auto">{t('offers.popular')}</span>
                {POPULAR_SEARCHES.slice(0, 10).map((s) => (
                  <SuggestChip key={`p-${s}`} onPick={() => pick(s)}>
                    {s}
                  </SuggestChip>
                ))}
              </>
            )}
          </div>
        )}
      </div>

      {/* filters */}
      <div className="flex flex-wrap gap-2" role="group" aria-label={t('offers.filters')}>
        <FilterMenu
          label={stores.size === 0 ? t('offers.allStores') : stores.size === 1 ? [...stores][0] : t('offers.nStores', { count: stores.size })}
          icon={<Store className="size-4" aria-hidden />}
          active={stores.size > 0}
          multiple
          options={allStores.map((s) => ({ id: s, label: s, dot: storeColor(s) }))}
          selected={stores}
          onSelect={(s) => setStores(toggleIn(stores, s))}
          footer={
            // Always rendered (aria-disabled, still focusable) so clicking it never drops focus.
            <button
              type="button"
              aria-disabled={stores.size === 0}
              onClick={() => stores.size > 0 && setStores(new Set())}
              className="min-h-10 w-full rounded-xl px-3 text-left text-sm font-semibold text-leaf-700 hover:bg-cream-100 aria-disabled:cursor-default aria-disabled:text-ink-300 aria-disabled:hover:bg-transparent"
            >
              {t('offers.allStores')}
            </button>
          }
        />
        <FilterMenu
          label={aisle ? aisleName(aisle, lang) : t('offers.aisle')}
          icon={<LayoutGrid className="size-4" aria-hidden />}
          active={aisle != null}
          options={[
            { id: '', label: t('offers.allAisles') },
            ...ALL_AISLES.filter((a) => (aCounts.get(a.id) ?? 0) > 0).map((a) => ({
              id: a.id,
              label: `${a.emoji} ${aisleName(a, lang)}`,
              hint: aCounts.get(a.id),
            })),
          ]}
          selected={new Set([aisle ?? ''])}
          onSelect={(id) => setAisle(id || null)}
        />
        <FilterMenu
          label={t(enumKey('offerSort', sort))}
          icon={<ArrowUpDown className="size-4" aria-hidden />}
          active={sort !== 'smart'}
          options={OFFER_SORTS.map((s) => ({ id: s, label: t(enumKey('offerSort', s)) }))}
          selected={new Set([sort])}
          onSelect={(s) => setSort(s as OfferSort)}
        />
        <FilterMenu
          label={t(enumKey('dateFilter', date))}
          icon={<CalendarDays className="size-4" aria-hidden />}
          active={date !== 'any'}
          options={DATE_FILTERS.map((d) => ({ id: d, label: t(enumKey('dateFilter', d)) }))}
          selected={new Set([date])}
          onSelect={(d) => setDate(d as DateFilter)}
        />
        {QUICK_FILTERS.map((q) => (
          <Chip key={q} active={quick.has(q)} onClick={() => setQuick(toggleIn(quick, q))}>
            {t(enumKey('quick', q))}
          </Chip>
        ))}
        <Chip active={antiInflam} onClick={() => setAntiInflam(!antiInflam)}>
          🌿 {t('offers.antiInflam')}
        </Chip>
        <Chip active={nonFood} onClick={() => setNonFood(!nonFood)}>
          🧽 {t('offers.nonFood')}
        </Chip>
        {filters.aiGroup && (
          <ClearChip label={whereName ?? ''} onClear={() => setAiGroup(null)} />
        )}
      </div>

      {/* front page or result header */}
      {browsing && antiInflam ? (
        <>
          <AntiIntro />
          {ANTI_INFLAM_GROUPS.some((g) => (gCounts.get(g.id) ?? 0) > 0) && (
            <Section title={t('offers.categories')}>
              <TileRow
                tiles={ANTI_INFLAM_GROUPS.filter((g) => (gCounts.get(g.id) ?? 0) > 0).map((g) => ({
                  id: g.id,
                  emoji: g.emoji,
                  label: lang === 'da' ? g.nameDa : g.nameEn,
                  count: gCounts.get(g.id) ?? 0,
                }))}
                onPick={setAiGroup}
              />
            </Section>
          )}
          <h2 className="text-lg font-semibold">{t('offers.newestAnti')}</h2>
        </>
      ) : browsing ? (
        <>
          <p className="text-sm text-ink-500">
            {t('offers.summary', { count: data.offers.length, stores: allStores.length })}
          </p>
          {aCounts.size > 0 && (
            <Section title={t('offers.aisles')}>
              <TileRow
                tiles={ALL_AISLES.filter((a) => (aCounts.get(a.id) ?? 0) > 0).map((a) => ({
                  id: a.id,
                  emoji: a.emoji,
                  label: aisleName(a, lang),
                  count: aCounts.get(a.id) ?? 0,
                  color: a.color,
                }))}
                onPick={setAisle}
              />
            </Section>
          )}
          <h2 className="text-lg font-semibold">{t('offers.newest')}</h2>
        </>
      ) : (
        <p className="text-sm font-semibold text-ink-500" aria-live="polite">
          {whereName ? t('offers.resultsIn', { count: results.length, where: whereName }) : t('offers.results', { count: results.length })}
        </p>
      )}

      {!browsing && results.length === 0 ? (
        <EmptyState
          icon={<span className="text-3xl">{antiInflam ? '🌿' : nonFood ? '🧽' : '🔍'}</span>}
          title={t('offers.nothingFound')}
          hint={t(antiInflam ? 'offers.nothingFoundAnti' : nonFood ? 'offers.nothingFoundNonFood' : 'offers.nothingFoundBody')}
          action={<Button onClick={clearFilters}>{t('offers.clearFilters')}</Button>}
        />
      ) : (
        <>
          <OfferGrid>
            {results.slice(0, limit).map((o) => (
              <OfferCard
                key={o.offer.id}
                offer={o.offer}
                onList={marks.isOnList(o.offer)}
                favourite={marks.isFavourite(o.offer)}
                cheaper={marks.cheaper(o.offer)}
                logo={marks.logos.get(o.offer.store_name)}
                onOpen={onOpen}
                onToggleList={marks.toggleList}
              />
            ))}
          </OfferGrid>
          {results.length > limit && (
            <div className="flex justify-center">
              <Button onClick={() => setPaging({ of: results, n: limit + PAGE })}>{t('offers.showMore', { count: results.length - limit })}</Button>
            </div>
          )}
        </>
      )}
    </div>
  )
}

function SuggestChip({ children, onPick }: { children: string; onPick: () => void }) {
  return (
    <button
      type="button"
      onClick={onPick}
      className="min-h-9 rounded-full bg-cream-100 px-3 text-sm text-ink-700 ring-1 ring-cream-200 hover:bg-cream-200"
    >
      {children}
    </button>
  )
}

function ClearChip({ label, onClear }: { label: string; onClear: () => void }) {
  const { t } = useTranslation()
  return (
    <button
      type="button"
      onClick={onClear}
      aria-label={t('offers.clearNamed', { name: label })}
      className="inline-flex min-h-10 items-center gap-1 rounded-full bg-leaf-600 px-3.5 text-sm font-medium text-white"
    >
      {label}
      <X className="size-4" aria-hidden />
    </button>
  )
}

function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section className="space-y-2">
      <h2 className="text-lg font-semibold">{title}</h2>
      {children}
    </section>
  )
}

interface Tile {
  id: string
  emoji: string
  label: string
  count: number
  color?: string
}

function TileRow({ tiles, onPick }: { tiles: Tile[]; onPick: (id: string) => void }) {
  const { t } = useTranslation()
  return (
    <ul className="-mx-4 flex gap-2.5 overflow-x-auto px-4 pb-2 sm:mx-0 sm:grid sm:grid-cols-[repeat(auto-fill,minmax(112px,1fr))] sm:overflow-visible sm:px-0">
      {tiles.map((tile) => (
        <li key={tile.id} className="w-28 shrink-0 sm:w-auto">
          <button
            type="button"
            onClick={() => onPick(tile.id)}
            aria-label={t('offers.tileLabel', { name: tile.label, count: tile.count })}
            className={cn(
              'flex h-full w-full flex-col items-start rounded-[var(--radius-card)] p-3 text-left ring-1 ring-cream-200/70 transition-transform hover:-translate-y-0.5',
              !tile.color && 'bg-leaf-50',
            )}
            style={tile.color ? { background: `color-mix(in oklab, ${tile.color} 18%, var(--color-surface))` } : undefined}
          >
            <span aria-hidden className="text-3xl">
              {tile.emoji}
            </span>
            <span className="mt-1.5 line-clamp-2 min-h-[2.5em] text-sm leading-tight font-semibold text-ink-900">{tile.label}</span>
            <span className="text-xs text-ink-500">{tile.count}</span>
          </button>
        </li>
      ))}
    </ul>
  )
}

function AntiIntro() {
  const { t } = useTranslation()
  const lang = useOfferLang()
  const [open, setOpen] = useState(false)
  return (
    <div className="rounded-[var(--radius-card)] bg-leaf-50 p-4 text-leaf-800 ring-1 ring-leaf-100">
      <h2 className="font-semibold">{t('offers.antiTitle')}</h2>
      <p className="mt-1 text-sm">{t('offers.antiBody')}</p>
      {open && <p className="mt-2 text-sm">{lang === 'da' ? ANTI_INFLAM_EXCLUDED_DA : ANTI_INFLAM_EXCLUDED_EN}</p>}
      <button type="button" aria-expanded={open} onClick={() => setOpen((o) => !o)} className="mt-2 text-sm font-semibold underline-offset-2 hover:underline">
        {t(open ? 'offers.less' : 'offers.antiMore')}
      </button>
    </div>
  )
}
