import { useState } from 'react'
import { GROUP_BYS, SORT_BYS, type GroupBy, type SortBy } from '../../lib/offers'

function read(key: string): string | null {
  try {
    return localStorage.getItem(key)
  } catch {
    return null
  }
}

function write(key: string, value: string | null) {
  try {
    if (value == null) localStorage.removeItem(key)
    else localStorage.setItem(key, value)
  } catch {
    /* private mode: keep it in memory only */
  }
}

/** A string preference kept in localStorage (falls back to memory when storage is blocked). */
function usePref<T extends string | null>(key: string, parse: (raw: string | null) => T): [T, (v: T) => void] {
  const [value, setValue] = useState<T>(() => parse(read(key)))
  return [
    value,
    (v: T) => {
      setValue(v)
      write(key, v)
    },
  ]
}

/** Grouping, sorting and "shopping at" store for the list, remembered per browser. */
export function useShoppingPrefs() {
  const [groupBy, setGroupBy] = usePref<GroupBy>('pn.shopping.groupBy', (r) =>
    GROUP_BYS.includes(r as GroupBy) ? (r as GroupBy) : 'store',
  )
  const [sort, setSort] = usePref<SortBy>('pn.shopping.sort', (r) => (SORT_BYS.includes(r as SortBy) ? (r as SortBy) : 'aisle'))
  const [atStore, setAtStore] = usePref<string | null>('pn.shopping.atStore', (r) => (r?.trim() ? r : null))
  return { groupBy, setGroupBy, sort, setSort, atStore, setAtStore }
}
