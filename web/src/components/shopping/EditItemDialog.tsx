import { useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Check, Trash2, Unlink } from 'lucide-react'
import type { ShoppingItem } from '../../api/types'
import type { Offer } from '../../api/offers'
import { capitalize, estimateOf, ownPrice, formatKr, parsePrice, pricedPerPiece, ICONS, isLinked, langOf, offerValidity, searchOffers, validityText, type Entry, type IndexedOffer } from '../../lib/offers'
import { Button, Field, Input, Modal } from '../ui'
import { cn } from '../../lib/format'
import { ItemIcon, OfferImage } from './ItemRow'
import type { EditChanges } from './useShoppingActions'

/** Edit a list item: name, store (or any store), icon, note; link it to a matching offer or unlink it; delete. */
export function EditItemDialog({
  entry,
  stores,
  indexed,
  atStore,
  onClose,
  onSave,
  onUse,
  onUnlink,
  onDelete,
}: {
  entry: Entry<ShoppingItem>
  stores: string[]
  indexed: readonly IndexedOffer[]
  atStore: string | null
  onClose: () => void
  onSave: (c: EditChanges) => void
  onUse: (o: Offer) => void
  onUnlink: () => void
  onDelete: () => void
}) {
  const { t, i18n } = useTranslation()
  const lang = langOf(i18n.language)
  const [name, setName] = useState(entry.title)
  const [store, setStore] = useState(entry.store ?? '')
  const [icon, setIcon] = useState(entry.item.icon ?? '')
  const [note, setNote] = useState(entry.item.note ?? '')
  const estimate = estimateOf(entry.item, entry.price)
  const [price, setPrice] = useState(ownPrice(entry.item) != null ? String(ownPrice(entry.item)).replace('.', ',') : '')
  const [normal, setNormal] = useState(!!estimate)
  const parsedPrice = parsePrice(price)
  const featured = entry.offer ?? entry.deal
  const matches = useMemo(() => {
    const found = searchOffers(indexed, entry.title, { store: store || atStore, limit: 4 })
    return featured ? [featured, ...found.filter((o) => o.id !== featured.id)].slice(0, 4) : found
  }, [indexed, entry.title, store, atStore, featured])
  const storeChoices = [...new Set([...stores, ...(entry.store ? [entry.store] : [])])]
  const save = () => {
    if (parsedPrice === undefined) return
    onSave({
      name: capitalize(name),
      store: store || null,
      icon: icon || null,
      note: note.trim() || null,
      price: parsedPrice,
      saveAsNormal: normal && parsedPrice != null,
    })
    onClose()
  }
  const chip = (on: boolean) =>
    cn(
      'inline-flex min-h-10 items-center gap-1 rounded-full px-3.5 text-sm font-medium ring-1 transition-colors',
      on ? 'bg-leaf-600 text-white ring-leaf-600' : 'bg-surface text-ink-700 ring-cream-200 hover:bg-cream-100',
    )
  return (
    <Modal
      open
      onClose={onClose}
      title={t('shopping.editTitle')}
      footer={
        <>
          <Button
            variant="ghost"
            className="mr-auto text-tomato-600"
            onClick={() => {
              onDelete()
              onClose()
            }}
          >
            <Trash2 className="size-4" /> {t('common.delete')}
          </Button>
          <Button onClick={onClose}>{t('common.cancel')}</Button>
          <Button variant="primary" disabled={!name.trim() || parsedPrice === undefined} onClick={save}>
            {t('common.save')}
          </Button>
        </>
      }
    >
      <form
        className="space-y-5"
        onSubmit={(e) => {
          e.preventDefault()
          if (name.trim()) save()
        }}
      >
        <div className="flex items-end gap-3">
          <ItemIcon entry={entry} icon={icon || null} size="lg" />
          <Field label={t('shopping.name')} className="flex-1">
            {(id) => <Input id={id} value={name} maxLength={200} onChange={(e) => setName(e.target.value)} />}
          </Field>
        </div>

        {isLinked(entry) && (
          <div className="flex items-center gap-3 rounded-2xl bg-leaf-50 p-3 ring-1 ring-leaf-100">
            <div className="min-w-0 flex-1 text-sm">
              <div className="font-semibold text-leaf-700">{t('shopping.linkedTo')}</div>
              <div className="truncate text-ink-700">
                {[entry.offer?.product_name, entry.offer?.store_name ?? entry.store].filter(Boolean).join(' · ')}
              </div>
            </div>
            <Button
              size="sm"
              onClick={() => {
                onUnlink()
                onClose()
              }}
            >
              <Unlink className="size-4" aria-hidden /> {t('shopping.unlink')}
            </Button>
          </div>
        )}

        <fieldset>
          <legend className="mb-2 text-sm font-medium text-ink-700">{t('shopping.store')}</legend>
          <div className="flex flex-wrap gap-2">
            <button type="button" aria-pressed={!store} onClick={() => setStore('')} className={chip(!store)}>
              🛒 {t('shopping.allStores')}
            </button>
            {storeChoices.map((s) => (
              <button key={s} type="button" aria-pressed={store === s} onClick={() => setStore(s)} className={chip(store === s)}>
                {store === s && <Check className="size-4" aria-hidden />}
                {s}
              </button>
            ))}
          </div>
        </fieldset>

        <fieldset>
          <legend className="mb-2 text-sm font-medium text-ink-700">{t('shopping.icon')}</legend>
          <div className="grid grid-cols-[repeat(auto-fill,minmax(2.75rem,1fr))] gap-1.5">
            <button
              type="button"
              aria-pressed={!icon}
              onClick={() => setIcon('')}
              className={cn('grid size-11 place-items-center rounded-xl text-xs font-semibold ring-1', !icon ? 'bg-leaf-100 text-leaf-700 ring-leaf-500' : 'ring-cream-200 hover:bg-cream-100')}
            >
              {t('shopping.iconAuto')}
            </button>
            {ICONS.map((c) => (
              <button
                key={c.emoji}
                type="button"
                aria-pressed={icon === c.emoji}
                aria-label={t('shopping.iconPick', { icon: c.emoji })}
                onClick={() => setIcon(c.emoji)}
                className={cn('grid size-11 place-items-center rounded-xl text-xl ring-1', icon === c.emoji ? 'bg-leaf-100 ring-2 ring-leaf-500' : 'ring-cream-200 hover:bg-cream-100')}
              >
                {c.emoji}
              </button>
            ))}
          </div>
        </fieldset>

        <div className="flex flex-wrap items-end gap-3">
          <Field
            label={t(pricedPerPiece(entry.item) ? 'shopping.priceEachLabel' : 'shopping.priceLabel')}
            hint={parsedPrice === undefined ? t('shopping.priceInvalid') : estimate ? t('shopping.estimateHint', { price: formatKr(estimate.price) }) : undefined}
            className="w-32"
          >
            {(id) => (
              <Input
                id={id}
                inputMode="decimal"
                placeholder={estimate ? `~${formatKr(estimate.price)}` : 'kr'}
                aria-invalid={parsedPrice === undefined}
                value={price}
                onChange={(e) => setPrice(e.target.value)}
              />
            )}
          </Field>
          <label className="flex min-h-11 items-center gap-2 pb-0.5 text-sm font-medium text-ink-700">
            <input type="checkbox" className="size-4 accent-leaf-600" checked={normal} onChange={(e) => setNormal(e.target.checked)} />
            {t('shopping.saveAsNormal')}
          </label>
        </div>

        <Field label={t('shopping.note')}>{(id) => <Input id={id} value={note} maxLength={500} onChange={(e) => setNote(e.target.value)} />}</Field>

        {matches.length > 0 && (
          <section>
            <h3 className="mb-2 text-sm font-medium text-ink-700">{t('shopping.offersNow')}</h3>
            <ul className="space-y-1.5">
              {matches.map((o) => {
                const linked = entry.offer?.id === o.id
                const vt = validityText(offerValidity(o).label, lang)
                return (
                  <li key={o.id} className={cn('flex items-center gap-3 rounded-2xl p-2', featured?.id === o.id ? 'bg-leaf-50 ring-1 ring-leaf-100' : 'bg-cream-100')}>
                    <OfferImage src={o.image_url} zoomName={o.product_name} className="size-14" />
                    <div className="min-w-0 flex-1">
                      <div className="line-clamp-2 text-sm font-medium">{o.product_name}</div>
                      <div className="truncate text-xs text-ink-500">
                        {[o.store_name, o.price != null ? `${formatKr(o.price)} kr` : null, vt ? t(vt.key, vt.values) : null].filter(Boolean).join(' · ')}
                      </div>
                    </div>
                    {linked ? (
                      <span className="inline-flex items-center gap-1 px-2 text-sm font-semibold text-leaf-700">
                        <Check className="size-4" aria-hidden /> {t('shopping.linked')}
                      </span>
                    ) : (
                      <Button
                        size="sm"
                        aria-label={t('shopping.useOffer', { name: o.product_name, store: o.store_name })}
                        onClick={() => {
                          onUse(o)
                          onClose()
                        }}
                      >
                        {t('shopping.use')}
                      </Button>
                    )}
                  </li>
                )
              })}
            </ul>
          </section>
        )}
      </form>
    </Modal>
  )
}
