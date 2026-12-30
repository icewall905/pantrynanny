import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Check, Minus, Plus, Trash2 } from 'lucide-react'
import type { ShoppingItem } from '../../api/types'
import type { Offer } from '../../api/offers'
import { AISLE_BY_ID, estimateOf, formatKr, ownPrice, pricedPerPiece, qtyFactor, langOf, storeColor, textOn, validityText, type Entry } from '../../lib/offers'
import { cn, formatQty } from '../../lib/format'
import { ZoomButton } from '../offers/ImageZoom'
import { PriceEditor } from './PriceEditor'

/** Round tick button (role checkbox). */
export function TickButton({ checked, label, onClick }: { checked: boolean; label: string; onClick: () => void }) {
  return (
    <button
      type="button"
      role="checkbox"
      aria-checked={checked}
      aria-label={label}
      onClick={onClick}
      className="grid size-11 shrink-0 place-items-center rounded-full focus-visible:outline-2 focus-visible:outline-leaf-500"
    >
      <span
        className={cn(
          'grid size-7 place-items-center rounded-full border-2 transition-colors',
          checked ? 'border-leaf-600 bg-leaf-600 text-white' : 'border-ink-300 bg-surface hover:border-leaf-500',
        )}
      >
        {checked && <Check className="size-4" strokeWidth={3} />}
      </span>
    </button>
  )
}

/** Store name on its brand colour. */
export function StoreBadge({ store, logo, className }: { store: string; logo?: string; className?: string }) {
  const bg = storeColor(store)
  return (
    <span
      className={cn('inline-flex max-w-40 items-center gap-1 truncate rounded-full px-2 py-0.5 text-[11px] font-bold leading-4', className)}
      style={{ backgroundColor: bg, color: textOn(bg) }}
    >
      {logo && <img src={logo} alt="" className="size-3.5 rounded-full bg-white object-contain" loading="lazy" />}
      {store}
    </span>
  )
}

/** `zoomName` (what the picture shows) makes it clickable: full screen. */
export function OfferImage({ src, className, zoomName }: { src: string | null | undefined; className?: string; zoomName?: string }) {
  if (src && zoomName)
    return (
      <ZoomButton src={src} name={zoomName} className="shrink-0">
        <OfferImage src={src} className={className} />
      </ZoomButton>
    )
  return src ? (
    <img src={src} alt="" loading="lazy" className={cn('shrink-0 rounded-xl bg-white object-contain', className)} />
  ) : (
    <span aria-hidden className={cn('grid shrink-0 place-items-center rounded-xl bg-cream-200 text-xl', className)}>
      🏷️
    </span>
  )
}

/** Picked emoji, else the linked offer's picture, else the aisle's emoji. */
export function ItemIcon({ entry, icon = entry.item.icon, dim, size = 'md' }: { entry: Entry; icon?: string | null; dim?: boolean; size?: 'md' | 'lg' }) {
  const box = size === 'lg' ? 'size-14 text-3xl' : 'size-11 text-[22px]'
  const image = entry.offer?.image_url
  if (!icon && image) return <OfferImage src={image} zoomName={entry.offer?.product_name} className={cn(box, dim && 'opacity-50')} />
  return (
    <span aria-hidden className={cn('grid shrink-0 place-items-center rounded-xl bg-cream-200/80', box, dim && 'opacity-50')}>
      {icon || AISLE_BY_ID[entry.aisle]?.emoji || '🛍️'}
    </span>
  )
}

export function QuantityStepper({ item, onStep }: { item: ShoppingItem; onStep: (direction: 1 | -1) => void }) {
  const { t, i18n } = useTranslation()
  return (
    <div className="flex shrink-0 items-center rounded-full bg-cream-200/60">
      <button
        type="button"
        aria-label={t('shopping.less', { name: item.name })}
        disabled={item.quantity <= 1}
        onClick={() => onStep(-1)}
        className="grid size-9 place-items-center rounded-full hover:bg-cream-200 disabled:opacity-30"
      >
        <Minus className="size-4" />
      </button>
      <span className="min-w-7 text-center text-sm font-bold tabular-nums" aria-live="polite">
        {formatQty(item.quantity, i18n.language)}
        {item.unit ? <span className="ml-0.5 text-xs font-normal text-ink-500">{t(`units.${item.unit}`)}</span> : null}
      </span>
      <button
        type="button"
        aria-label={t('shopping.more', { name: item.name })}
        onClick={() => onStep(1)}
        className="grid size-9 place-items-center rounded-full hover:bg-cream-200"
      >
        <Plus className="size-4" />
      </button>
    </div>
  )
}

export function ItemRow({
  entry,
  showStore,
  atStore,
  logos,
  onToggle,
  onEdit,
  onDelete,
  onShowDeal,
  onStep,
  onPrice,
}: {
  entry: Entry<ShoppingItem>
  showStore: boolean
  atStore: string | null
  logos: Map<string, string>
  onToggle: () => void
  onEdit: () => void
  onDelete: () => void
  /** the offer hint was clicked: show the offer, nothing is linked yet */
  onShowDeal: (o: Offer) => void
  onStep: (direction: 1 | -1) => void
  onPrice?: (price: number | null, saveAsNormal: boolean) => void
}) {
  const { t, i18n } = useTranslation()
  const [pricing, setPricing] = useState(false)
  const lang = langOf(i18n.language)
  const item = entry.item
  const done = item.checked
  const store = showStore ? entry.store : null
  const deal = done ? null : entry.deal
  const soon = !entry.ended && entry.endsSoon ? validityText(entry.validityLabel, lang) : null
  const note = item.note?.trim()
  const estimate = estimateOf(item, entry.price)
  // Prices are per piece; the row shows what the whole line costs.
  const pieces = qtyFactor(item)
  const each = entry.price ?? estimate?.price
  const priceBtn =
    'rounded px-0.5 tabular-nums focus-visible:outline-2 focus-visible:outline-leaf-500 ' + (onPrice ? 'hover:bg-cream-200' : '')
  return (
    <li className="flex min-h-16 items-center gap-1 py-1.5 pr-1 sm:gap-2">
      <TickButton checked={done} label={t('shopping.check', { name: item.name })} onClick={onToggle} />
      <ItemIcon entry={entry} dim={done} />
      <div className="min-w-0 flex-1 pl-1.5">
        <button
          type="button"
          onClick={onEdit}
          aria-label={t('shopping.editItem', { name: item.name })}
          className={cn(
            'block w-full truncate rounded text-left font-semibold focus-visible:outline-2 focus-visible:outline-leaf-500',
            done && 'text-ink-500 line-through',
          )}
        >
          {entry.title}
        </button>
        {(store || entry.price != null || entry.oldSalePrice != null || estimate || entry.ended || soon || deal || note) && (
          <div className="mt-0.5 flex flex-wrap items-center gap-x-2 gap-y-0.5 text-xs">
            {store && <StoreBadge store={store} logo={logos.get(store)} />}
            {entry.price != null && (
              <button
                type="button"
                disabled={!onPrice}
                onClick={() => setPricing(true)}
                aria-label={t('shopping.editPrice', { name: item.name })}
                className={cn(priceBtn, 'font-semibold')}
              >
                {formatKr(entry.price * pieces)} kr
              </button>
            )}
            {entry.oldSalePrice != null && (
              <span className="text-ink-500 line-through" title={t(item.store_offer_price != null ? 'shopping.setPriceBeaten' : 'shopping.saleEnded')}>
                {formatKr(entry.oldSalePrice * pieces)} kr
              </span>
            )}
            {estimate && (
              <button
                type="button"
                disabled={!onPrice}
                onClick={() => setPricing(true)}
                aria-label={t('shopping.editEstimate', { name: item.name, price: formatKr(estimate.price * pieces) }) + (estimate.verified ? `, ${t('shopping.verified')}` : '')}
                className={cn(priceBtn, 'text-ink-500')}
              >
                ~{formatKr(estimate.price * pieces)} kr
                {estimate.verified && <Check className="ml-0.5 inline size-3 text-leaf-600" strokeWidth={3} aria-hidden />}
              </button>
            )}
            {each != null && pieces !== 1 && (
              <span className="text-ink-500 tabular-nums">
                {formatQty(pieces, i18n.language)} × {formatKr(each)} kr
              </span>
            )}
            {entry.ended ? (
              <span className="font-semibold text-tomato-600">{t('shopping.offerEnded')}</span>
            ) : soon ? (
              <span className="font-semibold text-honey-600">{t(soon.key, soon.values)}</span>
            ) : null}
            {deal && (
              <button
                type="button"
                onClick={() => onShowDeal(deal)}
                aria-label={t('shopping.showDeal', { name: entry.title, store: deal.store_name, price: formatKr(deal.price) })}
                className="max-w-full truncate rounded-full bg-leaf-50 px-2 py-0.5 font-semibold text-leaf-700 hover:bg-leaf-100"
              >
                💡{' '}
                {atStore && deal.store_name === atStore
                  ? t('shopping.dealHere', { price: formatKr(deal.price) })
                  : t('shopping.dealHint', { store: deal.store_name, price: formatKr(deal.price) })}
              </button>
            )}
            {note && <span className="truncate text-ink-500">{note}</span>}
          </div>
        )}
        {pricing && onPrice && (
          <PriceEditor
            initial={ownPrice(item) ?? entry.price}
            estimate={!!estimate}
            each={pricedPerPiece(item)}
            onCancel={() => setPricing(false)}
            onSave={(price, normal) => {
              setPricing(false)
              onPrice(price, normal)
            }}
          />
        )}
      </div>
      {done ? (
        item.quantity !== 1 && (
          <span className="text-sm font-semibold text-ink-500 tabular-nums">
            {formatQty(item.quantity, i18n.language)}
            {item.unit ? ` ${t(`units.${item.unit}`)}` : ''}
          </span>
        )
      ) : (
        <QuantityStepper item={item} onStep={onStep} />
      )}
      <button
        type="button"
        aria-label={t('shopping.deleteItem', { name: item.name })}
        onClick={onDelete}
        className="grid size-10 shrink-0 place-items-center rounded-full text-ink-300 hover:bg-tomato-50 hover:text-tomato-600"
      >
        <Trash2 className="size-4" />
      </button>
    </li>
  )
}
