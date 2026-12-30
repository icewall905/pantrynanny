import { useCallback, useMemo, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { ClipboardCopy, Download, Lightbulb, PackageCheck, Plus, Tag, Trash2 } from 'lucide-react'
import { get } from '../api/client'
import { keys, useCategories, useShopping } from '../api/queries'
import type { InventoryItem, Product, ShoppingItem } from '../api/types'
import { useOffers, type Offer } from '../api/offers'
import { useToast } from '../components/Toast'
import { Button, EmptyState, ErrorState, ListSkeleton } from '../components/ui'
import { shoppingToText } from '../lib/format'
import { enrichItems, entriesTotal, groupEntries, offersOnList, storeLogos, type Entry } from '../lib/offers'
import { AddBar } from '../components/shopping/AddBar'
import { DealDialog } from '../components/shopping/DealDialog'
import { EditItemDialog } from '../components/shopping/EditItemDialog'
import { GroupHeader } from '../components/shopping/GroupHeader'
import { ItemRow } from '../components/shopping/ItemRow'
import { ListControls, StorePicker } from '../components/shopping/ListControls'
import { PutAwayDialog } from '../components/shopping/PutAwayDialog'
import { useShoppingPrefs } from '../components/shopping/prefs'
import { useShoppingActions } from '../components/shopping/useShoppingActions'

const exportLink =
  'inline-flex min-h-11 items-center gap-2 rounded-xl bg-surface px-3 text-sm font-semibold ring-1 ring-cream-200 hover:bg-cream-200'

export default function ShoppingPage() {
  const { t } = useTranslation()
  const toast = useToast()
  const list = useShopping()
  const cats = useCategories()
  const offers = useOffers()
  const sugg = useQuery({ queryKey: keys.suggestions, queryFn: () => get<InventoryItem[] | Product[]>('/shopping/suggestions') })
  const act = useShoppingActions()
  const { groupBy, setGroupBy, sort, setSort, atStore, setAtStore } = useShoppingPrefs()

  const [editing, setEditing] = useState<string | null>(null)
  const [viewingDeal, setViewingDeal] = useState<{ itemId: string; offer: Offer } | null>(null)
  const [pickingStore, setPickingStore] = useState(false)
  const [putAway, setPutAway] = useState(false)
  const closeEdit = useCallback(() => setEditing(null), [])
  const closeDeal = useCallback(() => setViewingDeal(null), [])
  const closePicker = useCallback(() => setPickingStore(false), [])
  const closePutAway = useCallback(() => setPutAway(false), [])

  const items = useMemo(() => list.data ?? [], [list.data])
  const indexed = useMemo(() => offers.data?.indexed ?? [], [offers.data])
  const entries = useMemo(() => enrichItems(items, indexed, atStore), [items, indexed, atStore])
  const logos = useMemo(() => storeLogos(indexed), [indexed])
  const onList = useMemo(() => offersOnList(items, indexed), [items, indexed])
  const offerStores = useMemo(
    () => [...new Set(indexed.map((o) => o.offer.store_name).filter((s) => s.trim()))].sort((a, b) => a.localeCompare(b, 'da')),
    [indexed],
  )

  const effectiveGroup = atStore && groupBy === 'store' ? 'none' : groupBy
  const view = useMemo(() => {
    const visible = entries.filter((e) => !atStore || e.store == null || e.store === atStore)
    return {
      groups: groupEntries(visible, effectiveGroup, sort),
      ticked: groupEntries(
        entries.filter((e) => e.item.checked),
        'none',
        sort,
      ).flatMap((g) => g.entries),
      openCount: visible.filter((e) => !e.item.checked).length,
      openTotal: entriesTotal(visible.filter((e) => !e.item.checked)),
      hidden: atStore ? entries.filter((e) => !e.item.checked && e.store != null && e.store !== atStore).length : 0,
    }
  }, [entries, atStore, effectiveGroup, sort])
  const { groups, ticked, openCount, openTotal, hidden } = view
  const storeOptions = useMemo(() => {
    const counts = new Map<string, number>(offerStores.map((s) => [s, 0]))
    for (const e of entries) if (e.store) counts.set(e.store, (counts.get(e.store) ?? 0) + (e.item.checked ? 0 : 1))
    return [...counts.entries()]
      .sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0], 'da'))
      .map(([name, count]) => ({ name, count }))
  }, [offerStores, entries])
  const canPutAway = ticked.some((e) => e.item.product_id)

  const status = list.data ? (openCount > 0 ? t('shopping.left', { count: openCount }) : t('shopping.allDone')) : undefined
  const subtitle = status && atStore ? t('shopping.subtitleAt', { status, store: atStore }) : status

  const copy = async () => {
    const out = shoppingToText(items, cats.data ?? [], t('shopping.noCategory'), (u) => t(`units.${u}`))
    try {
      await navigator.clipboard.writeText(out)
      toast.push(t('shopping.copied'), 'success')
    } catch {
      toast.push(t('shopping.copyFailed'), 'error')
    }
  }

  const row = (e: Entry<ShoppingItem>, showStore: boolean) => (
    <ItemRow
      key={e.item.id}
      entry={e}
      showStore={showStore}
      atStore={atStore}
      logos={logos}
      onToggle={() => void act.toggle(e.item)}
      onEdit={() => setEditing(e.item.id)}
      onDelete={() => void act.remove(e.item)}
      onShowDeal={(offer) => setViewingDeal({ itemId: e.item.id, offer })}
      onStep={(direction) => act.stepQuantity(e.item.id, direction)}
      onPrice={(price, normal) => void act.setPrice(e.item, price, normal)}
    />
  )

  const editEntry = editing ? entries.find((e) => e.item.id === editing) : undefined
  // the current list item, so linking uses its latest version; gone or ticked meanwhile = no dialog
  const dealItem = viewingDeal ? items.find((i) => i.id === viewingDeal.itemId && !i.checked) : undefined

  return (
    <>
      <div className="mb-4 flex flex-wrap items-end justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold tracking-[-0.025em] sm:text-[2rem] sm:leading-tight">{t('nav.shopping')}</h1>
          {subtitle && <p className="mt-0.5 text-sm font-medium text-ink-500">{subtitle}</p>}
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <Link to="/offers" className={exportLink}>
            <Tag className="size-4 text-leaf-600" /> {t('shopping.openOffers')}
          </Link>
          <Button onClick={() => void copy()} disabled={!items.length}>
            <ClipboardCopy className="size-4" /> {t('shopping.copy')}
          </Button>
          <a href="/api/export/shopping.csv" className={exportLink}>
            <Download className="size-4" /> CSV
          </a>
          <a href="/api/export/shopping.json" className={exportLink}>
            <Download className="size-4" /> JSON
          </a>
        </div>
      </div>

      <AddBar
        indexed={indexed}
        atStore={atStore}
        onList={onList}
        onAddText={(name) => void act.addText(name)}
        onAddOffer={(o) => void act.addFromOffer(o)}
        onAddProduct={(p) => void act.addProduct(p)}
      />

      {!!sugg.data?.length && (
        <section className="mb-4 rounded-[var(--radius-card)] bg-honey-50 p-4 ring-1 ring-honey-400/30">
          <h2 className="mb-2 flex items-center gap-2 text-sm font-bold text-honey-600">
            <Lightbulb className="size-4" /> {t('shopping.suggestions')}
          </h2>
          <div className="flex flex-wrap gap-2">
            {sugg.data.map((s) => {
              const p: Product = 'product' in s ? s.product : s
              return (
                <button
                  key={p.id}
                  type="button"
                  onClick={() => void act.addProduct(p)}
                  className="inline-flex min-h-10 items-center gap-1.5 rounded-full bg-surface px-4 text-sm font-medium shadow-sm hover:bg-leaf-50"
                >
                  <Plus className="size-4 text-leaf-600" /> {p.name}
                </button>
              )
            })}
          </div>
        </section>
      )}

      {list.isError && !list.data ? (
        <ErrorState error={list.error} onRetry={() => void list.refetch()} />
      ) : list.isLoading ? (
        <ListSkeleton rows={4} />
      ) : (
        <>
          {items.length > 0 && (
            <ListControls
              openSum={openTotal.value}
              openEstimated={openTotal.estimated}
              atStore={atStore}
              groupBy={effectiveGroup}
              sort={sort}
              hidden={hidden}
              onGroupBy={setGroupBy}
              onSort={setSort}
              onPickStore={() => setPickingStore(true)}
              onShowAll={() => setAtStore(null)}
            />
          )}

          {openCount === 0 &&
            (items.length === 0 ? (
              <EmptyState
                icon={<span className="text-3xl">🧺</span>}
                title={t('shopping.empty')}
                hint={t('shopping.emptyBody')}
                action={
                  <Link to="/offers" className={exportLink}>
                    <Tag className="size-4 text-leaf-600" /> {t('shopping.browseOffers')}
                  </Link>
                }
              />
            ) : (
              <EmptyState icon={<span className="text-3xl">🧺</span>} title={t('shopping.nothingTitle')} hint={t('shopping.nothingBody')} />
            ))}

          <div className="space-y-3">
            {groups.map((g) => {
              const open = g.entries.filter((e) => !e.item.checked)
              if (!open.length) return null
              return (
                <section key={g.key} className="rounded-[var(--radius-card)] bg-surface px-2 pb-1 shadow-card ring-1 ring-cream-200/70">
                  <GroupHeader group={g} groupBy={effectiveGroup} atStore={atStore} logos={logos} />
                  <ul className="divide-y divide-cream-200">{open.map((e) => row(e, effectiveGroup !== 'store'))}</ul>
                </section>
              )
            })}
          </div>

          {ticked.length > 0 && (
            <section className="mt-6 rounded-[var(--radius-card)] bg-surface px-2 pb-1 pt-3 ring-1 ring-cream-200/70">
              <div className="flex flex-wrap items-center gap-2 px-2 pb-2">
                <h2 className="mr-auto text-base font-bold">{t('shopping.basket', { count: ticked.length })}</h2>
                {canPutAway && (
                  <Button variant="primary" size="sm" onClick={() => setPutAway(true)} data-testid="put-away">
                    <PackageCheck className="size-4" /> {t('shopping.putAway', { count: ticked.length })}
                  </Button>
                )}
                <Button size="sm" onClick={() => void act.clearChecked()}>
                  <Trash2 className="size-4" /> {t('shopping.clearChecked', { count: ticked.length })}
                </Button>
              </div>
              <ul className="divide-y divide-cream-200">{ticked.map((e) => row(e, true))}</ul>
            </section>
          )}

          {items.length > 0 && (
            <Button
              variant="ghost"
              className="mt-4 w-full text-tomato-600"
              onClick={() => window.confirm(t('shopping.resetConfirm', { count: items.length })) && void act.reset()}
              data-testid="shopping-reset"
            >
              <Trash2 className="size-4" /> {t('shopping.reset')}
            </Button>
          )}
        </>
      )}

      {editEntry && (
        <EditItemDialog
          key={editEntry.item.id}
          entry={editEntry}
          stores={offerStores}
          indexed={indexed}
          atStore={atStore}
          onClose={closeEdit}
          onSave={(c) => void act.update(editEntry.item, editEntry.store, c)}
          onUse={(o) => void act.linkOffer(editEntry.item, o)}
          onUnlink={() => void act.unlinkOffer(editEntry)}
          onDelete={() => void act.remove(editEntry.item)}
        />
      )}
      {viewingDeal && dealItem && (
        <DealDialog
          offer={viewingDeal.offer}
          logo={logos.get(viewingDeal.offer.store_name)}
          onClose={closeDeal}
          onBuy={() => void act.linkOffer(dealItem, viewingDeal.offer)}
        />
      )}
      {pickingStore && (
        <StorePicker
          current={atStore}
          options={storeOptions}
          logos={logos}
          onPick={(s) => {
            setAtStore(s)
            setPickingStore(false)
          }}
          onClose={closePicker}
        />
      )}
      {putAway && <PutAwayDialog items={items.filter((i) => i.checked)} onClose={closePutAway} onDone={() => void act.clearChecked()} />}
    </>
  )
}
