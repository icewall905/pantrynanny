// What every offer card needs (favourite / hidden / on the list / cheaper elsewhere) plus the
// optimistic toggles with toast + undo, shared by the three tabs and the detail dialog.

import { useCallback, useMemo, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import {
  useAddOfferToList,
  useOfferActions,
  useRemoveOfferFromList,
  useSetOfferAction,
  type Offer,
  type OffersData,
} from '../../api/offers'
import { useShopping } from '../../api/queries'
import { useToast } from '../Toast'
import {
  favouriteKeys,
  hiddenKeys,
  isFavourite,
  isHidden,
  offersOnList,
  SameProductIndex,
  storeLogos,
  type CheaperElsewhere,
} from '../../lib/offers'

export interface OfferMarks {
  favourites: ReadonlySet<string>
  hidden: ReadonlySet<string>
  logos: ReadonlyMap<string, string>
  isOnList: (o: Offer) => boolean
  isFavourite: (o: Offer) => boolean
  isHidden: (o: Offer) => boolean
  cheaper: (o: Offer) => CheaperElsewhere | null
  toggleList: (o: Offer) => void
  toggleFavourite: (o: Offer) => void
  toggleHidden: (o: Offer) => void
  /** Remove a favourite by name + store (Saved tab, products not on offer). */
  unfavourite: (productName: string, storeName: string | null) => void
}

export function useOfferMarks(data: OffersData | undefined): OfferMarks {
  const { t } = useTranslation()
  const toast = useToast()
  const actionsQ = useOfferActions()
  const shoppingQ = useShopping()
  const setAction = useSetOfferAction()
  const add = useAddOfferToList()
  const remove = useRemoveOfferFromList()

  const actions = useMemo(() => actionsQ.data ?? [], [actionsQ.data])
  const favourites = useMemo(() => favouriteKeys(actions), [actions])
  const hidden = useMemo(() => hiddenKeys(actions), [actions])
  const indexed = useMemo(() => data?.indexed ?? [], [data])
  const logos = useMemo(() => storeLogos(indexed), [indexed])
  const serverOnList = useMemo(() => offersOnList(shoppingQ.data ?? [], indexed), [shoppingQ.data, indexed])

  // Optimistic list state per offer id until the shopping list has been refetched.
  const [pending, setPending] = useState<ReadonlyMap<string, boolean>>(new Map())
  const setPend = useCallback((id: string, v: boolean | null) => {
    setPending((m) => {
      const n = new Map(m)
      if (v == null) n.delete(id)
      else n.set(id, v)
      return n
    })
  }, [])

  const sameIndex = useMemo(() => new SameProductIndex(data?.offers ?? []), [data])
  const cheaperCache = useRef(new Map<string, CheaperElsewhere | null>())
  const cacheOwner = useRef(sameIndex)
  const cheaper = useCallback(
    (o: Offer) => {
      if (cacheOwner.current !== sameIndex) {
        cacheOwner.current = sameIndex
        cheaperCache.current = new Map()
      }
      const c = cheaperCache.current
      if (!c.has(o.id)) c.set(o.id, sameIndex.cheaperElsewhere(o))
      return c.get(o.id) ?? null
    },
    [sameIndex],
  )

  const isOnList = useCallback((o: Offer) => pending.get(o.id) ?? serverOnList.has(o.id), [pending, serverOnList])

  const setList = useCallback(
    function applyList(o: Offer, on: boolean, undoable: boolean) {
      setPend(o.id, on)
      const m = on ? add : remove
      m.mutateAsync(o.id)
        .then(() => {
          if (!undoable) return
          toast.push(t(on ? 'offers.toast.added' : 'offers.toast.removed', { name: o.product_name }), 'success', {
            label: t('offers.undo'),
            onClick: () => applyList(o, !on, false),
          })
        })
        .catch(() => toast.push(t('offers.toast.listFailed'), 'error'))
        .finally(() => setPend(o.id, null))
    },
    [add, remove, setPend, toast, t],
  )

  const setMark = useCallback(
    function applyMark(
      productName: string,
      storeName: string | null,
      action: 'favorite' | 'blacklist',
      on: boolean,
      undoable: boolean,
    ) {
      setAction
        .mutateAsync({ productName, storeName, action, on })
        .then(() => {
          if (!undoable) return
          const key =
            action === 'favorite'
              ? on
                ? 'offers.toast.saved'
                : 'offers.toast.unsaved'
              : on
                ? 'offers.toast.hidden'
                : 'offers.toast.unhidden'
          // Turning a mark back on needs a store; without one there is nothing to undo to.
          const canUndo = on || !!storeName?.trim()
          toast.push(
            t(key, { name: productName }),
            'success',
            canUndo
              ? { label: t('offers.undo'), onClick: () => applyMark(productName, storeName, action, !on, false) }
              : undefined,
          )
        })
        .catch(() => toast.push(t('offers.toast.markFailed'), 'error'))
    },
    [setAction, toast, t],
  )

  const isFav = useCallback((o: Offer) => isFavourite(o, favourites), [favourites])
  const isHid = useCallback((o: Offer) => isHidden(o, hidden), [hidden])
  const toggleList = useCallback((o: Offer) => setList(o, !isOnList(o), true), [setList, isOnList])
  const toggleFavourite = useCallback(
    (o: Offer) => setMark(o.product_name, o.store_name, 'favorite', !isFavourite(o, favourites), true),
    [setMark, favourites],
  )
  const toggleHidden = useCallback(
    (o: Offer) => setMark(o.product_name, o.store_name, 'blacklist', !isHidden(o, hidden), true),
    [setMark, hidden],
  )
  const unfavourite = useCallback(
    (name: string, store: string | null) => setMark(name, store, 'favorite', false, true),
    [setMark],
  )

  return useMemo(
    () => ({
      favourites,
      hidden,
      logos,
      isOnList,
      isFavourite: isFav,
      isHidden: isHid,
      cheaper,
      toggleList,
      toggleFavourite,
      toggleHidden,
      unfavourite,
    }),
    [favourites, hidden, logos, isOnList, isFav, isHid, cheaper, toggleList, toggleFavourite, toggleHidden, unfavourite],
  )
}
