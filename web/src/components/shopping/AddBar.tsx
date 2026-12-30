import { useId, useMemo, useState, type KeyboardEvent } from 'react'
import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { Plus, Search, ShoppingBasket } from 'lucide-react'
import { get, qs } from '../../api/client'
import type { Product } from '../../api/types'
import type { Offer } from '../../api/offers'
import { capitalize, formatKr, langOf, offerValidity, searchOffers, validityText, type IndexedOffer } from '../../lib/offers'
import { useDebounced } from '../../hooks/useDebounced'
import { cn } from '../../lib/format'
import { ImageZoom } from '../offers/ImageZoom'
import { OfferImage } from './ItemRow'

type Option = { kind: 'plain' } | { kind: 'offer'; offer: Offer } | { kind: 'product'; product: Product }

/**
 * Pill add field. While typing (2+ letters) it suggests matching offers (picture, price, "on the
 * list") and your own products. Enter adds the text (or the highlighted suggestion).
 */
export function AddBar({
  indexed,
  atStore,
  onList,
  onAddText,
  onAddOffer,
  onAddProduct,
}: {
  indexed: readonly IndexedOffer[]
  atStore: string | null
  onList: ReadonlySet<string>
  onAddText: (name: string) => void
  onAddOffer: (o: Offer) => void
  onAddProduct: (p: Product) => void
}) {
  const { t, i18n } = useTranslation()
  const lang = langOf(i18n.language)
  const listId = useId()
  const [text, setText] = useState('')
  const [open, setOpen] = useState(false)
  const [active, setActive] = useState(0)
  // Lives here, not in the option: opening it takes the focus, which closes the suggestions.
  const [zoom, setZoom] = useState<Offer | null>(null)
  const query = text.trim()
  const dq = useDebounced(query, 200)
  const products = useQuery({
    queryKey: ['products', { q: dq, ac: true }],
    queryFn: () => get<Product[]>(`/products${qs({ q: dq, limit: 6 })}`),
    enabled: dq.length >= 2,
  })
  const offers = useMemo(() => (query.length >= 2 ? searchOffers(indexed, query, { store: atStore, limit: 8 }) : []), [indexed, query, atStore])
  const options: Option[] = useMemo(
    () =>
      query.length >= 2
        ? [
            { kind: 'plain' },
            ...offers.map((offer) => ({ kind: 'offer', offer }) as const),
            ...(products.data ?? []).slice(0, 6).map((product) => ({ kind: 'product', product }) as const),
          ]
        : [],
    [query, offers, products.data],
  )
  const showList = open && options.length > 0

  const clear = () => {
    setText('')
    setActive(0)
  }
  const pick = (o: Option) => {
    if (o.kind === 'plain') {
      if (query) onAddText(capitalize(query))
    } else if (o.kind === 'offer') onAddOffer(o.offer)
    else onAddProduct(o.product)
    clear()
  }
  const onKeyDown = (e: KeyboardEvent<HTMLInputElement>) => {
    if (e.key === 'ArrowDown' && options.length) {
      e.preventDefault()
      setOpen(true)
      setActive((a) => (a + 1) % options.length)
    } else if (e.key === 'ArrowUp' && options.length) {
      e.preventDefault()
      setActive((a) => (a - 1 + options.length) % options.length)
    } else if (e.key === 'Escape') {
      setOpen(false)
    }
  }
  const optId = (i: number) => `${listId}-o${i}`
  const firstOffer = options.findIndex((o) => o.kind === 'offer')
  const firstProduct = options.findIndex((o) => o.kind === 'product')

  return (
    <form
      className="relative mb-4"
      onSubmit={(e) => {
        e.preventDefault()
        if (!query) return
        pick(showList ? (options[active] ?? { kind: 'plain' }) : { kind: 'plain' })
      }}
    >
      <div className="flex items-center gap-2 rounded-full bg-surface p-1.5 pl-4 shadow-card ring-1 ring-cream-200 focus-within:ring-2 focus-within:ring-leaf-500">
        <Search className="size-5 shrink-0 text-ink-300" aria-hidden />
        <input
          role="combobox"
          aria-expanded={showList}
          aria-controls={showList ? listId : undefined}
          aria-autocomplete="list"
          aria-activedescendant={showList ? optId(active) : undefined}
          aria-label={t('shopping.addLabel')}
          placeholder={t('shopping.addPlaceholder')}
          value={text}
          autoComplete="off"
          enterKeyHint="done"
          onChange={(e) => {
            setText(e.target.value)
            setActive(0)
            setOpen(true)
          }}
          onFocus={() => setOpen(true)}
          onBlur={() => setOpen(false)}
          onKeyDown={onKeyDown}
          className="min-h-11 min-w-0 flex-1 bg-transparent text-base text-ink-900 placeholder:text-ink-300 focus:outline-none"
        />
        <button
          type="submit"
          disabled={!query}
          aria-label={t('shopping.addButton')}
          className="grid size-11 shrink-0 place-items-center rounded-full bg-leaf-600 text-white transition-colors hover:bg-leaf-800 disabled:opacity-40"
        >
          <Plus className="size-5" />
        </button>
      </div>
      {showList && (
        <ul
          id={listId}
          role="listbox"
          aria-label={t('shopping.addLabel')}
          // keep focus in the field while clicking an option
          onMouseDown={(e) => e.preventDefault()}
          className="pn-pop absolute inset-x-0 top-full z-30 mt-2 max-h-[60vh] overflow-y-auto rounded-3xl bg-surface py-1.5 shadow-xl ring-1 ring-cream-200"
        >
          {options.map((o, i) => {
            const cls = cn('flex min-h-12 cursor-pointer items-center gap-3 px-4 py-1.5', i === active && 'bg-cream-100')
            const common = {
              id: optId(i),
              role: 'option' as const,
              'aria-selected': i === active,
              onMouseEnter: () => setActive(i),
              onClick: () => pick(o),
            }
            if (o.kind === 'plain')
              return (
                <li key="plain" {...common} className={cn(cls, 'font-semibold')}>
                  <span className="grid size-10 shrink-0 place-items-center rounded-xl bg-leaf-600 text-white">
                    <Plus className="size-5" />
                  </span>
                  {t('shopping.addPlain', { name: capitalize(query) })}
                </li>
              )
            if (o.kind === 'offer') {
              const v = offerValidity(o.offer)
              const vt = validityText(v.label, lang)
              return (
                <li key={`o-${o.offer.id}`} {...common} className={cn(cls, 'flex-wrap')}>
                  {i === firstOffer && (
                    <span aria-hidden className="-mx-4 mb-1 block w-[calc(100%+2rem)] border-t border-cream-200 px-4 pt-2 text-xs font-bold text-leaf-700">
                      {atStore ? t('shopping.onOfferFirst', { store: atStore }) : t('shopping.onOffer')}
                    </span>
                  )}
                  {/* a mouse/touch extra inside the option; the option itself stays the keyboard target */}
                  <span
                    className={cn(o.offer.image_url && 'cursor-zoom-in')}
                    title={o.offer.image_url ? t('offers.enlarge', { name: o.offer.product_name }) : undefined}
                    onClick={(e) => {
                      if (!o.offer.image_url) return
                      e.stopPropagation()
                      setZoom(o.offer)
                    }}
                    data-testid="zoom-suggestion"
                  >
                    <OfferImage src={o.offer.image_url} className="size-11" />
                  </span>
                  <span className="min-w-0 flex-1">
                    <span className="line-clamp-2 text-sm font-medium">{o.offer.product_name}</span>
                    <span className={cn('block truncate text-xs', v.tone === 'urgent' ? 'text-honey-600' : 'text-ink-500')}>
                      {[o.offer.store_name, o.offer.quantity && o.offer.quantity !== '1 pcs' ? o.offer.quantity : null, vt ? t(vt.key, vt.values) : null]
                        .filter(Boolean)
                        .join(' · ')}
                    </span>
                  </span>
                  <span className="flex flex-col items-end">
                    {o.offer.price != null && <span className="font-bold tabular-nums">{formatKr(o.offer.price)} kr</span>}
                    {onList.has(o.offer.id) && <span className="text-[11px] font-semibold text-leaf-700">{t('shopping.onList')}</span>}
                  </span>
                </li>
              )
            }
            return (
              <li key={`p-${o.product.id}`} {...common} className={cn(cls, 'flex-wrap')}>
                {i === firstProduct && (
                  <span aria-hidden className="-mx-4 mb-1 block w-[calc(100%+2rem)] border-t border-cream-200 px-4 pt-2 text-xs font-bold text-ink-500">
                    {t('shopping.products')}
                  </span>
                )}
                <span className="grid size-10 shrink-0 place-items-center rounded-xl bg-cream-200 text-leaf-600">
                  <ShoppingBasket className="size-5" />
                </span>
                <span className="min-w-0 flex-1 truncate font-medium">{o.product.name}</span>
                {o.product.brand && <span className="text-xs text-ink-500">{o.product.brand}</span>}
              </li>
            )
          })}
          {offers.length === 0 && indexed.length > 0 && (
            <li role="presentation" className="flex items-center gap-2 border-t border-cream-200 px-4 py-3 text-sm text-ink-500">
              <Search className="size-4" /> {t('shopping.noOffers', { query })}
            </li>
          )}
        </ul>
      )}
      {zoom?.image_url && <ImageZoom src={zoom.image_url} name={zoom.product_name} onClose={() => setZoom(null)} />}
    </form>
  )
}
