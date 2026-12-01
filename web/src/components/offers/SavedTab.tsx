import { useMemo } from 'react'
import { useTranslation } from 'react-i18next'
import { Heart } from 'lucide-react'
import { useOfferActions, type Offer, type OffersData } from '../../api/offers'
import { EmptyState, ListSkeleton } from '../ui'
import { splitSaved } from '../../lib/offers'
import { OfferCard, OfferGrid } from './OfferCard'
import type { OfferMarks } from './useOfferMarks'

/** Favourites on offer now, then the favourites not on offer this week. */
export function SavedTab({ data, marks, onOpen }: { data: OffersData; marks: OfferMarks; onOpen: (o: Offer) => void }) {
  const { t } = useTranslation()
  const actionsQ = useOfferActions()
  const split = useMemo(() => splitSaved(data.indexed, actionsQ.data ?? []), [data.indexed, actionsQ.data])
  const live = split.live.filter((o) => !marks.isHidden(o.offer))

  if (actionsQ.isPending) return <ListSkeleton rows={3} />
  if (live.length === 0 && split.offOffer.length === 0)
    return <EmptyState icon={<Heart className="size-8" />} title={t('offers.savedEmptyTitle')} hint={t('offers.savedEmptyBody')} />

  return (
    <div className="space-y-4">
      <p className="text-sm text-ink-500">{t('offers.savedCount', { count: live.length })}</p>
      {live.length > 0 && (
        <OfferGrid>
          {live.map((o) => (
            <OfferCard
              key={o.offer.id}
              offer={o.offer}
              onList={marks.isOnList(o.offer)}
              favourite
              cheaper={marks.cheaper(o.offer)}
              logo={marks.logos.get(o.offer.store_name)}
              onOpen={onOpen}
              onToggleList={marks.toggleList}
            />
          ))}
        </OfferGrid>
      )}
      {split.offOffer.length > 0 && (
        <section className="space-y-2 pt-2">
          <h2 className="text-lg font-semibold">{t('offers.notOnOffer')}</h2>
          <ul className="divide-y divide-cream-200 rounded-[var(--radius-card)] bg-surface ring-1 ring-cream-200/70">
            {split.offOffer.map((a) => (
              <li key={`${a.id}-${a.product_name}-${a.store_name}`} className="flex min-h-14 items-center gap-3 px-4 py-2">
                <span className="min-w-0 flex-1">
                  <span className="block truncate text-sm font-medium text-ink-900">{a.product_name}</span>
                  {a.store_name && <span className="block text-xs text-ink-500">{a.store_name}</span>}
                </span>
                <button
                  type="button"
                  aria-label={t('offers.unsaveNamed', { name: a.product_name })}
                  title={t('offers.unsaveNamed', { name: a.product_name })}
                  onClick={() => marks.unfavourite(a.product_name, a.store_name)}
                  className="grid size-11 place-items-center rounded-xl hover:bg-cream-200"
                >
                  <Heart className="size-5 fill-tomato-500 text-tomato-500" aria-hidden />
                </button>
              </li>
            ))}
          </ul>
        </section>
      )}
    </div>
  )
}
