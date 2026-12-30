import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { Eye, EyeOff, Heart, Share2, ShoppingCart } from 'lucide-react'
import type { Offer } from '../../api/offers'
import { Button, Modal } from '../ui'
import { useToast } from '../Toast'
import {
  ANTI_INFLAM_BY_ID,
  antiInflammatoryGroup,
  bestUnitPrice,
  cheaperLabel,
  formatKr,
  offerAisle,
  offerValidity,
  unitPriceText,
  validityRangeText,
  type CheaperElsewhere,
} from '../../lib/offers'
import { OfferImage, StoreBadge, ValidityLabel } from './OfferCard'
import { useOfferLang } from './lang'

/** What the offer is: picture, store, price, unit price, dates, description. Shared by the detail and "Buy here" dialogs. */
export function OfferFacts({ offer, cheaper = null, logo }: { offer: Offer; cheaper?: CheaperElsewhere | null; logo?: string | null }) {
  const { t } = useTranslation()
  const lang = useOfferLang()
  const v = offerValidity(offer)
  const unit = bestUnitPrice(offer)
  const rangeT = validityRangeText(v, lang)
  const range = rangeT ? t(rangeT.key, rangeT.values) : ''
  const anti = antiInflammatoryGroup(offer.product_name, offer.description, offerAisle(offer))
  const antiGroup = anti ? ANTI_INFLAM_BY_ID[anti.id] : null
  const qty = offer.quantity?.trim() && offer.quantity !== '1 pcs' ? offer.quantity : null
  return (
    <>
      <OfferImage zoom offer={offer} className="h-64 w-full rounded-2xl sm:h-72" />
      <div className="space-y-1">
        <StoreBadge store={offer.store_name} logo={logo ?? offer.logo_url} large />
        <p className="flex flex-wrap items-baseline gap-x-3">
          <span className="text-4xl font-extrabold tracking-tight text-ink-900">{formatKr(offer.price)} kr</span>
          {unit && <span className="text-base font-semibold text-leaf-700">{unitPriceText(unit)}</span>}
        </p>
      </div>

      {cheaper && (
        <div className="rounded-2xl bg-leaf-50 px-4 py-3 text-leaf-800 ring-1 ring-leaf-100">
          <p className="text-sm font-semibold">💸 {t(cheaperLabel(cheaper).key, cheaperLabel(cheaper).values)}</p>
          <p className="text-xs">
            {t('offers.cheaperSaves', {
              name: cheaper.offer.product_name + (cheaper.offer.quantity ? ` · ${cheaper.offer.quantity}` : ''),
              price: formatKr(cheaper.offer.price),
              saving: formatKr(cheaper.saving) + (cheaper.unit ? `/${cheaper.unit}` : ''),
            })}
          </p>
        </div>
      )}

      <div className="flex flex-wrap gap-2 text-sm">
        {qty && <span className="rounded-full bg-cream-100 px-3 py-1 text-ink-700 ring-1 ring-cream-200">{qty}</span>}
        {range && <span className="rounded-full bg-cream-100 px-3 py-1 text-ink-700 ring-1 ring-cream-200">{range}</span>}
        {v.label.kind !== 'none' && (
          <span className="rounded-full bg-cream-100 px-3 py-1 ring-1 ring-cream-200">
            <ValidityLabel v={v} className="text-sm" />
          </span>
        )}
      </div>

      {offer.description?.trim() && <p className="text-sm text-ink-500">{offer.description}</p>}

      {antiGroup && (
        <div className="rounded-2xl bg-leaf-50 p-3 text-leaf-800 ring-1 ring-leaf-100">
          <p className="text-sm font-semibold">
            {t('offers.antiLabel', { group: `${antiGroup.emoji} ${lang === 'da' ? antiGroup.nameDa : antiGroup.nameEn}` })}
          </p>
          <p className="mt-0.5 text-xs">{lang === 'da' ? antiGroup.whyDa : antiGroup.whyEn}</p>
        </div>
      )}
    </>
  )
}

/** Big detail dialog: price, unit price, dates, cheaper elsewhere, list / save / hide / share. */
export function OfferDetail({
  offer,
  onClose,
  onList,
  favourite,
  cheaper,
  logo,
  canList = true,
  onToggleList,
  onToggleFavourite,
  hidden = false,
  onHide,
}: {
  offer: Offer
  onClose: () => void
  onList: boolean
  favourite: boolean
  cheaper: CheaperElsewhere | null
  logo?: string | null
  /** false for a deal whose offer isn't in the current browse data */
  canList?: boolean
  onToggleList: () => void
  onToggleFavourite: () => void
  /** already hidden: the button shows it again instead */
  hidden?: boolean
  onHide: () => void
}) {
  const { t } = useTranslation()
  const toast = useToast()
  const lang = useOfferLang()
  const v = offerValidity(offer)
  const rangeT = validityRangeText(v, lang)
  const range = rangeT ? t(rangeT.key, rangeT.values) : ''

  const share = async () => {
    const text =
      t('offers.shareText', { name: offer.product_name, price: formatKr(offer.price), store: offer.store_name }) +
      (range ? ` (${range})` : '')
    try {
      if (typeof navigator.share === 'function') {
        await navigator.share({ title: offer.product_name, text })
        return
      }
      await navigator.clipboard.writeText(text)
      toast.push(t('offers.toast.copied'), 'success')
    } catch (e) {
      if (e instanceof DOMException && e.name === 'AbortError') return
      toast.push(t('offers.toast.shareFailed'), 'error')
    }
  }

  return (
    <Modal open onClose={onClose} title={offer.product_name}>
      <div className="space-y-4 pb-2">
        <OfferFacts offer={offer} cheaper={cheaper} logo={logo} />

        {canList && (
          <Button variant={onList ? 'secondary' : 'primary'} size="lg" className="w-full" aria-pressed={onList} onClick={onToggleList}>
            <ShoppingCart className="size-5" aria-hidden />
            {t(onList ? 'offers.removeFromList' : 'offers.addToList')}
          </Button>
        )}
        <div className="flex gap-2">
          <Button className="flex-1" aria-pressed={favourite} onClick={onToggleFavourite}>
            <Heart className={favourite ? 'size-4 fill-tomato-500 text-tomato-500' : 'size-4'} aria-hidden />
            {t(favourite ? 'offers.saved' : 'offers.save')}
          </Button>
          <Button
            className="flex-1"
            aria-pressed={hidden}
            onClick={() => {
              onHide()
              if (!hidden) onClose()
            }}
          >
            {hidden ? <Eye className="size-4" aria-hidden /> : <EyeOff className="size-4" aria-hidden />}
            {t(hidden ? 'offers.unhide' : 'offers.hide')}
          </Button>
          <Button aria-label={t('offers.share')} title={t('offers.share')} onClick={() => void share()}>
            <Share2 className="size-4" aria-hidden />
          </Button>
        </div>
        <Link to="/shopping" onClick={onClose} className="inline-block text-sm font-semibold text-leaf-700 hover:underline">
          {t('offers.openList')}
        </Link>
      </div>
    </Modal>
  )
}
