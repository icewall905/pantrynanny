// Per-device offer preferences (localStorage; every access may throw in private mode).

const K = {
  recent: 'pn.offers.recent',
  stores: 'pn.offers.stores',
  antiInflam: 'pn.offers.antiInflam',
  nonFood: 'pn.offers.nonFood',
} as const

export const MAX_RECENT = 8

function read<T>(key: string, fallback: T): T {
  try {
    const raw = localStorage.getItem(key)
    return raw == null ? fallback : (JSON.parse(raw) as T)
  } catch {
    return fallback
  }
}

function write(key: string, value: unknown) {
  try {
    localStorage.setItem(key, JSON.stringify(value))
  } catch {
    /* ignore */
  }
}

const strings = (v: unknown): string[] => (Array.isArray(v) ? v.filter((x): x is string => typeof x === 'string') : [])

export const loadRecent = () => strings(read(K.recent, [])).slice(0, MAX_RECENT)
export const saveRecent = (list: string[]) => write(K.recent, list.slice(0, MAX_RECENT))
/** Most recent first, case-insensitively de-duplicated, at most MAX_RECENT. */
export function pushRecent(list: readonly string[], query: string): string[] {
  const q = query.trim()
  if (q.length < 2) return [...list]
  return [q, ...list.filter((s) => s.toLowerCase() !== q.toLowerCase())].slice(0, MAX_RECENT)
}

const MAX_STORES = 30
export const loadStores = () => strings(read(K.stores, [])).slice(0, MAX_STORES)
export const saveStores = (s: Iterable<string>) => write(K.stores, [...s].slice(0, MAX_STORES))
export const loadFlag = (k: 'antiInflam' | 'nonFood') => read<unknown>(K[k], false) === true
export const saveFlag = (k: 'antiInflam' | 'nonFood', v: boolean) => write(K[k], v)
