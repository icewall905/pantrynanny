import { memo, useState, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { Check, Heart, ShoppingCart } from 'lucide-react'
import type { Offer } from '../../api/offers'
import { ZoomButton } from './ImageZoom'
import { useOfferLang } from './lang'
import { cn } from '../../lib/format'
import {
  AISLE_BY_ID,
  bestUnitPrice,
  cheaperShort,
  formatKr,
  isNewOffer,
  offerAisle,
  offerValidity,
  storeColor,
  textOn,
  unitPriceText,
  validityText,
  type CheaperElsewhere,
  type Validity,
} from '../../lib/offers'

/** Product photo on a white tile (offer photos are cut out on white); aisle emoji when missing. `zoom`: click shows it full screen. */
export function OfferImage({ offer, className, zoom }: { offer: Pick<Offer, 'image_url' | 'product_name' | 'ai_aisle'>; className?: string; zoom?: boolean }) {
  const [broken, setBroken] = useState(false)
  const src = offer.image_url
  const img = src && !broken && (
    <img src={src} alt="" loading="lazy" decoding="async" onError={() => setBroken(true)} className="size-full object-contain p-2" />
  )
  return (
    <div className={cn('grid place-items-center overflow-hidden bg-white', className)}>
      {img && zoom ? (
        <ZoomButton src={src!} name={offer.product_name} className="size-full min-h-0 min-w-0">
          {img}
        </ZoomButton>
      ) : img ? (
        img
      ) : (
        <span aria-hidden className="text-4xl">
          {AISLE_BY_ID[offerAisle(offer)]?.emoji ?? '🛍️'}
        </span>
      )}
    </div>
  )
}

export function StoreBadge({ store, logo, large }: { store: string; logo?: string | null; large?: boolean }) {
  const bg = storeColor(store)
  return (
    <span className={cn('inline-flex max-w-full items-center gap-1.5', large ? 'text-sm font-bold' : 'text-xs font-semibold')}>
      {logo ? (
        <img src={logo} alt="" loading="lazy" className={cn('shrink-0 rounded object-contain bg-white', large ? 'size-6' : 'size-4')} />
      ) : (
        <span
          aria-hidden
          className={cn('grid shrink-0 place-items-center rounded font-bold', large ? 'size-6 text-xs' : 'size-4 text-[0.6rem]')}
          style={{ background: bg, color: textOn(bg) }}
        >
          {store.trim().charAt(0).toUpperCase()}
        </span>
      )}
      <span className="truncate text-ink-700">{store}</span>
    </span>
  )
}

export function ValidityLabel({ v, className }: { v: Validity; className?: string }) {
  const { t } = useTranslation()
  const lang = useOfferLang()
  const text = validityText(v.label, lang)
  if (!text) return null
  return (
    <span
      className={cn(
        'text-xs',
        v.tone === 'urgent' && 'font-semibold text-honey-600',
        v.tone === 'upcoming' && 'font-semibold text-sky-500',
        v.tone === 'neutral' && 'text-ink-500',
        className,
      )}
    >
      {t(text.key, text.values)}
    </span>
  )
}

export function Pill({ children, tone = 'leaf' }: { children: ReactNode; tone?: 'leaf' | 'sky' }) {
  return (
    <span
      className={cn(
        'rounded-full px-2 py-0.5 text-[0.65rem] font-bold tracking-wide uppercase shadow-sm',
        tone === 'leaf' ? 'bg-leaf-600 text-white' : 'bg-sky-500 text-white',
      )}
    >
      {children}
    </span>
  )
}

/** Cart toggle: outlined "add", filled with a check when the offer is on the list. */
export function CartButton({ onList, onClick, name, className }: { onList: boolean; onClick: () => void; name: string; className?: string }) {
  const { t } = useTranslation()
  const label = t(onList ? 'offers.removeFromListNamed' : 'offers.addToListNamed', { name })
  return (
    <button
      type="button"
      aria-label={label}
      title={label}
      aria-pressed={onList}
      onClick={(e) => {
        e.stopPropagation()
        onClick()
      }}
      className={cn(
        'relative grid size-10 place-items-center rounded-full shadow-md ring-1 transition-[background-color,transform] active:scale-95',
        onList ? 'bg-leaf-600 text-white ring-leaf-600' : 'bg-surface text-ink-900 ring-cream-200 hover:bg-cream-100',
        className,
      )}
    >
      <ShoppingCart className="size-5" aria-hidden />
      {onList && (
        <span aria-hidden className="absolute -top-0.5 -right-0.5 grid size-4 place-items-center rounded-full bg-surface text-leaf-600 ring-1 ring-leaf-600">
          <Check className="size-3" strokeWidth={3} />
        </span>
      )}
    </button>
  )
}

export function CheaperLine({ c, className }: { c: CheaperElsewhere; className?: string }) {
  const { t } = useTranslation()
  const s = cheaperShort(c)
  return <p className={cn('truncate text-xs font-semibold text-leaf-700', className)}>{t(s.key, s.values)}</p>
}

/** Picture-first grid card: the card opens details, the cart button adds / removes in one tap. */
export const OfferCard = memo(function OfferCard({
  offer,
  onList,
  favourite,
  cheaper,
  logo,
  onOpen,
  onToggleList,
}: {
  offer: Offer
  onList: boolean
  favourite: boolean
  cheaper: CheaperElsewhere | null
  logo?: string | null
  onOpen: (o: Offer) => void
  onToggleList: (o: Offer) => void
}) {
  const { t } = useTranslation()
  const v = offerValidity(offer)
  const unit = bestUnitPrice(offer)
  return (
    <article className="group relative flex flex-col overflow-hidden rounded-[var(--radius-card)] bg-surface shadow-card ring-1 ring-cream-200/70 transition-shadow hover:shadow-lg">
      <div className="relative">
        <OfferImage offer={offer} className="aspect-square w-full" />
        <div className="absolute top-2 left-2 flex gap-1">
          {isNewOffer(offer) && <Pill>{t('offers.newPill')}</Pill>}
          {v.upcoming && <Pill tone="sky">{t('offers.soonPill')}</Pill>}
        </div>
        {favourite && (
          <Heart aria-label={t('offers.saved')} className="absolute top-2 right-2 size-5 fill-tomato-500 text-tomato-500 drop-shadow" />
        )}
        <CartButton onList={onList} onClick={() => onToggleList(offer)} name={offer.product_name} className="absolute right-2 bottom-2 z-10" />
      </div>
      <button
        type="button"
        onClick={() => onOpen(offer)}
        className="flex flex-1 flex-col items-start gap-0.5 px-3 pt-2 pb-3 text-left after:absolute after:inset-0 after:content-[''] focus-visible:outline-none focus-visible:after:rounded-[var(--radius-card)] focus-visible:after:ring-2 focus-visible:after:ring-leaf-500"
      >
        <StoreBadge store={offer.store_name} logo={logo ?? offer.logo_url} />
        <h3 className="line-clamp-2 min-h-[2.5em] text-sm leading-tight font-medium text-ink-900">{offer.product_name}</h3>
        <span className="flex flex-wrap items-baseline gap-x-1.5">
          <span className="text-xl font-extrabold tracking-tight text-ink-900">{formatKr(offer.price)} kr</span>
          {unit && <span className="text-[0.7rem] text-ink-500">{unitPriceText(unit)}</span>}
        </span>
        <ValidityLabel v={v} />
        {cheaper && <CheaperLine c={cheaper} />}
      </button>
    </article>
  )
})

export function OfferGrid({ children }: { children: ReactNode }) {
  return <div className="grid grid-cols-[repeat(auto-fill,minmax(164px,1fr))] gap-2.5">{children}</div>
}
