import { useCallback, useState } from 'react'
import { HIDDEN_CATEGORIES_KEY, parseHiddenCategories, toggleInSet } from '../lib/inventoryView'

/** Categories hidden from the inventory list, remembered on this device. */
export function useHiddenCategories() {
  const [hidden, setHidden] = useState<Set<string>>(() => {
    try {
      return parseHiddenCategories(localStorage.getItem(HIDDEN_CATEGORIES_KEY))
    } catch {
      return new Set()
    }
  })
  const save = useCallback((next: Set<string>) => {
    setHidden(next)
    try {
      if (next.size) localStorage.setItem(HIDDEN_CATEGORIES_KEY, JSON.stringify([...next]))
      else localStorage.removeItem(HIDDEN_CATEGORIES_KEY)
    } catch {
      /* storage blocked: the choice lasts until reload */
    }
  }, [])
  const toggle = useCallback((id: string) => save(toggleInSet(hidden, id)), [hidden, save])
  const clear = useCallback(() => save(new Set()), [save])
  return { hidden, toggle, clear }
}
