import { useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Tag } from 'lucide-react'
import { dealAsOffer, toNumber, useDeals, useMonitors, useSetMonitor, type Deal, type Offer, type OffersData } from '../../api/offers'
import { useToast } from '../Toast'
import { EmptyState, ErrorState, ListSkeleton } from '../ui'
import { formatKr, offerKey, isNewOffer, offerValidity, percentUnder, relativeAge, relativeAgeText, validityText } from '../../lib/offers'
import { CartButton, OfferImage, Pill, StoreBadge } from './OfferCard'
import { useOfferLang } from './lang'
import type { OfferMarks } from './useOfferMarks'

/** Monitor hits (LifeHub price monitors) and the monitors themselves, switchable. */
export function DealsTab({
  data,
  marks,
  onOpen,
}: {
  data: OffersData
  marks: OfferMarks
  /** offer to show; `canList` false when the deal isn't among the browse offers */
  onOpen: (o: Offer, canList: boolean) => void
}) {
  const { t } = useTranslation()
  const toast = useToast()
  const dealsQ = useDeals()
  const monitorsQ = useMonitors()
  const setMonitor = useSetMonitor()

  const byKey = useMemo(
    () => new Map(data.offers.filter((o) => o.offer_id != null).map((o) => [offerKey(o), o] as const)),
    [data.offers],
  )
  const monitors = useMemo(() => monitorsQ.data?.monitors ?? [], [monitorsQ.data])
  const enabled = new Set(monitors.filter((m) => m.enabled).map((m) => String(m.id)))
  const deals = (dealsQ.data?.deals ?? []).filter((d) => monitors.length === 0 || enabled.has(String(d.monitor_id)))

  if (dealsQ.data?.unconfigured || monitorsQ.data?.unconfigured) return <Unconfigured />
  if (dealsQ.isPending) return <ListSkeleton rows={4} />
  if (dealsQ.isError && monitors.length === 0) return <ErrorState error={dealsQ.error} onRetry={() => void dealsQ.refetch()} />

  return (
    <div className="space-y-3">
      <p className="text-sm text-ink-500">{deals.length === 0 ? t('offers.dealsNone') : t('offers.dealsCount', { count: deals.length })}</p>
      <ul className="space-y-2.5">
        {deals.map((d) => {
          const match = d.offer_id ? byKey.get(`${d.store_name}|${d.offer_id}`) : undefined
          return (
            <DealRow
              key={`${d.id}-${d.monitor_id}-${d.offer_id}`}
              deal={d}
              offer={match ?? dealAsOffer(d)}
              matched={!!match}
              limit={toNumber(monitors.find((m) => String(m.id) === String(d.monitor_id))?.maxPriceDkk)}
              monitorName={d.monitor_name ?? monitors.find((m) => String(m.id) === String(d.monitor_id))?.name ?? ''}
              marks={marks}
              onOpen={onOpen}
            />
          )
        })}
      </ul>

      {monitors.length > 0 && (
        <section className="space-y-2 pt-4">
          <h2 className="text-lg font-semibold">{t('offers.monitors')}</h2>
          <ul className="divide-y divide-cream-200 rounded-[var(--radius-card)] bg-surface ring-1 ring-cream-200/70">
            {monitors.map((m) => {
              const max = toNumber(m.maxPriceDkk)
              const sub = [
                max != null ? t('offers.monitorLimit', { price: formatKr(max), unit: m.targetUnit || t('offers.unitItem') }) : null,
                m.canonicalTerms?.length ? m.canonicalTerms.join(', ') : null,
              ]
                .filter(Boolean)
                .join(' · ')
              return (
                <li key={String(m.id)}>
                  <label className="flex min-h-14 cursor-pointer items-center gap-3 px-4 py-2">
                    <span className="min-w-0 flex-1">
                      <span className="block text-sm font-medium text-ink-900">{m.name}</span>
                      {sub && <span className="block truncate text-xs text-ink-500">{sub}</span>}
                    </span>
                    <input
                      type="checkbox"
                      role="switch"
                      checked={m.enabled}
                      aria-label={t('offers.monitorToggle', { name: m.name })}
                      onChange={(e) =>
                        setMonitor.mutate(
                          { id: m.id, enabled: e.target.checked },
                          { onError: () => toast.push(t('offers.toast.monitorFailed'), 'error') },
                        )
                      }
                      className="size-6 shrink-0 accent-leaf-600"
                    />
                  </label>
                </li>
              )
            })}
          </ul>
        </section>
      )}
    </div>
  )
}

function DealRow({
  deal,
  offer,
  matched,
  limit,
  monitorName,
  marks,
  onOpen,
}: {
  deal: Deal
  offer: Offer
  matched: boolean
  limit: number | null
  monitorName: string
  marks: OfferMarks
  onOpen: (o: Offer, canList: boolean) => void
}) {
  const { t } = useTranslation()
  const lang = useOfferLang()
  const [expanded, setExpanded] = useState(false)
  const price = toNumber(deal.alert_price_dkk)
  const raw = toNumber(deal.raw_price_dkk)
  const fresh = isNewOffer({ created_at: deal.first_seen_at }, 24)
  const pct = percentUnder(price, limit)
  const v = offerValidity(offer)
  const vt = validityText(v.label, lang)
  const age = relativeAge(deal.first_seen_at)
  const meta = [
    raw != null ? `${formatKr(raw, 2)} kr${deal.quantity ? ` · ${deal.quantity}` : ''}` : null,
    vt ? t(vt.key, vt.values) : null,
    age ? t('offers.found', { age: t(relativeAgeText(age).key, relativeAgeText(age).values) }) : null,
  ]
    .filter(Boolean)
    .join(' · ')
  const reason = deal.ai_reason?.trim()
  return (
    <li className="relative flex gap-3 rounded-[var(--radius-card)] bg-surface p-2.5 shadow-card ring-1 ring-cream-200/70">
      <OfferImage zoom offer={offer} className="size-20 shrink-0 rounded-xl sm:size-24" />
      <div className="min-w-0 flex-1">
        <button
          type="button"
          onClick={() => onOpen(offer, matched)}
          className="block w-full text-left focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-leaf-500 rounded-lg"
        >
          <StoreBadge store={deal.store_name} logo={marks.logos.get(deal.store_name) ?? deal.logo_url} />
          <span className="mt-0.5 line-clamp-2 block font-medium text-ink-900">{deal.product_name}</span>
        </button>
        <p className="mt-1 flex items-center gap-2">
          <span className="text-base font-extrabold text-leaf-700">
            {formatKr(price, 2)} kr/{deal.unit || t('offers.unitItem')}
          </span>
          {fresh && <Pill>{t('offers.newPill')}</Pill>}
        </p>
        {limit != null && limit > 0 && price != null && (
          <>
            <div
              className="my-1 h-1.5 overflow-hidden rounded-full bg-cream-200"
              role="meter"
              aria-valuemin={0}
              aria-valuemax={100}
              aria-valuenow={Math.round(Math.min(1, price / limit) * 100)}
              aria-label={t('offers.ofLimit')}
            >
              <div className="h-full rounded-full bg-leaf-600" style={{ width: `${Math.max(6, Math.min(100, (price / limit) * 100))}%` }} />
            </div>
            <p className="text-xs text-ink-500">
              {pct && pct > 0
                ? t('offers.underLimit', { name: monitorName, pct, limit: formatKr(limit) })
                : t('offers.limit', { name: monitorName, limit: formatKr(limit) })}
            </p>
          </>
        )}
        {meta && <p className="text-xs text-ink-500">{meta}</p>}
        {reason && (
          <>
            {expanded && <p className="mt-1 text-sm text-ink-700">{reason}</p>}
            <button
              type="button"
              aria-expanded={expanded}
              onClick={() => setExpanded((e) => !e)}
              className="mt-1 text-xs font-semibold text-leaf-700 underline-offset-2 hover:underline"
            >
              {t(expanded ? 'offers.less' : 'offers.why')}
            </button>
          </>
        )}
      </div>
      {matched && (
        <CartButton onList={marks.isOnList(offer)} onClick={() => marks.toggleList(offer)} name={offer.product_name} className="self-start" />
      )}
    </li>
  )
}

export function Unconfigured() {
  const { t } = useTranslation()
  return <EmptyState icon={<Tag className="size-8" />} title={t('offers.unconfiguredTitle')} hint={t('offers.unconfiguredBody')} />
}
