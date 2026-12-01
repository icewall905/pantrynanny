import { useCallback, useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useSearchParams } from 'react-router-dom'
import { useOffers, type Offer } from '../api/offers'
import { ErrorState, ListSkeleton, PageHeader, Tabs } from '../components/ui'
import { BrowseTab } from '../components/offers/BrowseTab'
import { DealsTab, Unconfigured } from '../components/offers/DealsTab'
import { OfferDetail } from '../components/offers/OfferDetail'
import { SavedTab } from '../components/offers/SavedTab'
import { useOfferMarks } from '../components/offers/useOfferMarks'
import { relativeAge, relativeAgeText } from '../lib/offers'

type TabId = 'browse' | 'deals' | 'saved'
const TABS: readonly TabId[] = ['browse', 'deals', 'saved']

export default function OffersPage() {
  const { t } = useTranslation()
  const [params, setParams] = useSearchParams()
  const raw = params.get('tab')
  const tab: TabId = TABS.includes(raw as TabId) ? (raw as TabId) : 'browse'
  const setTab = (next: TabId) =>
    setParams(
      (p) => {
        const n = new URLSearchParams(p)
        if (next === 'browse') n.delete('tab')
        else n.set('tab', next)
        return n
      },
      { replace: true },
    )

  const offersQ = useOffers()
  const data = offersQ.data
  const marks = useOfferMarks(data)
  const [open, setOpen] = useState<{ offer: Offer; canList: boolean } | null>(null)
  const close = useCallback(() => setOpen(null), [])
  const openOffer = useCallback((offer: Offer, canList = true) => setOpen({ offer, canList }), [])

  const age = useMemo(() => {
    if (!data) return null
    const latest = Object.values(data.freshness)
      .filter((x): x is string => !!x)
      .sort()
      .pop()
    return relativeAge(data.fetchedAt ?? latest)
  }, [data])
  const ageText = age ? relativeAgeText(age) : null

  let body
  if (offersQ.isPending) body = <ListSkeleton rows={4} />
  else if (offersQ.isError) body = <ErrorState error={offersQ.error} onRetry={() => void offersQ.refetch()} />
  else if (data!.unconfigured) body = <Unconfigured />
  else if (tab === 'deals') body = <DealsTab data={data!} marks={marks} onOpen={openOffer} />
  else if (tab === 'saved') body = <SavedTab data={data!} marks={marks} onOpen={openOffer} />
  else body = <BrowseTab data={data!} marks={marks} onOpen={openOffer} />

  const o = open?.offer
  return (
    <>
      <PageHeader
        title={t('offers.title')}
        subtitle={ageText ? t('offers.updated', { age: t(ageText.key, ageText.values) }) : undefined}
      />
      <Tabs<TabId>
        tabs={[
          { id: 'browse', label: t('offers.tabs.browse') },
          { id: 'deals', label: t('offers.tabs.deals') },
          { id: 'saved', label: t('offers.tabs.saved') },
        ]}
        value={tab}
        onChange={setTab}
      />
      {body}
      {o && (
        <OfferDetail
          offer={o}
          onClose={close}
          canList={open.canList}
          onList={marks.isOnList(o)}
          favourite={marks.isFavourite(o)}
          cheaper={marks.cheaper(o)}
          logo={marks.logos.get(o.store_name)}
          onToggleList={() => marks.toggleList(o)}
          onToggleFavourite={() => marks.toggleFavourite(o)}
          hidden={marks.isHidden(o)}
          onHide={() => marks.toggleHidden(o)}
        />
      )}
    </>
  )
}
