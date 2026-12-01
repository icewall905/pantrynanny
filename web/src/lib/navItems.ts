// App navigation: every page the shell links to, plus the per-device "quick bar" choice (the phone bottom
// bar). Like the theme and language, the quick bar is stored per device in localStorage.
import { useSyncExternalStore } from 'react'
import {
  BarChart3,
  BookOpen,
  CalendarClock,
  CalendarDays,
  ChefHat,
  CookingPot,
  Download,
  HelpCircle,
  History,
  Home,
  Package,
  Settings,
  ShieldCheck,
  ShoppingBasket,
  Tag,
  type LucideIcon,
} from 'lucide-react'

export type NavKey =
  | 'home'
  | 'inventory'
  | 'shopping'
  | 'offers'
  | 'recipes'
  | 'plan'
  | 'kitchen'
  | 'expiring'
  | 'unknown'
  | 'stats'
  | 'activity'
  | 'assistant'
  | 'export'
  | 'settings'
  | 'admin'

export interface NavItem {
  key: NavKey
  to: string
  icon: LucideIcon
  /** i18n key of the label. */
  label: string
  end?: boolean
}

/** Sidebar order. */
export const NAV_ITEMS: readonly NavItem[] = [
  { key: 'home', to: '/', icon: Home, label: 'nav.home', end: true },
  { key: 'inventory', to: '/inventory', icon: Package, label: 'nav.inventory' },
  { key: 'shopping', to: '/shopping', icon: ShoppingBasket, label: 'nav.shopping' },
  { key: 'offers', to: '/offers', icon: Tag, label: 'nav.offers' },
  { key: 'recipes', to: '/recipes', icon: BookOpen, label: 'nav.recipes' },
  { key: 'plan', to: '/plan', icon: CalendarDays, label: 'nav.plan' },
  { key: 'kitchen', to: '/kitchen', icon: CookingPot, label: 'nav.kitchen' },
  { key: 'expiring', to: '/expiring', icon: CalendarClock, label: 'nav.expiring' },
  { key: 'unknown', to: '/unknown', icon: HelpCircle, label: 'nav.unknown' },
  { key: 'stats', to: '/stats', icon: BarChart3, label: 'nav.stats' },
  { key: 'activity', to: '/activity', icon: History, label: 'nav.activity' },
  { key: 'assistant', to: '/assistant', icon: ChefHat, label: 'nav.assistant' },
  { key: 'export', to: '/export', icon: Download, label: 'nav.export' },
  { key: 'settings', to: '/settings', icon: Settings, label: 'nav.settings' },
  { key: 'admin', to: '/admin', icon: ShieldCheck, label: 'nav.admin' },
]

export const navItem = (key: NavKey): NavItem => NAV_ITEMS.find((n) => n.key === key)!

/** Pages that may sit in the quick bar (assistant only while AI is enabled). */
export const QUICK_BAR_CANDIDATES: readonly NavKey[] = [
  'home',
  'inventory',
  'shopping',
  'offers',
  'recipes',
  'plan',
  'kitchen',
  'expiring',
  'assistant',
  'stats',
  'activity',
]
export const QUICK_BAR_DEFAULT: readonly NavKey[] = ['inventory', 'shopping', 'offers', 'recipes']
export const QUICK_BAR_MIN = 2
export const QUICK_BAR_MAX = 4

/**
 * Clean a stored/edited choice: drop unknown, unavailable and duplicate keys, keep the order, cap at the
 * maximum, and top up from the defaults (then the other candidates) when fewer than the minimum remain.
 */
export function sanitizeQuickBar(raw: unknown, available: readonly NavKey[] = QUICK_BAR_CANDIDATES): NavKey[] {
  const allowed = new Set(available.filter((k) => QUICK_BAR_CANDIDATES.includes(k)))
  const out: NavKey[] = []
  if (Array.isArray(raw)) {
    for (const k of raw) {
      if (typeof k === 'string' && allowed.has(k as NavKey) && !out.includes(k as NavKey)) out.push(k as NavKey)
      if (out.length === QUICK_BAR_MAX) break
    }
  }
  for (const k of [...QUICK_BAR_DEFAULT, ...QUICK_BAR_CANDIDATES]) {
    if (out.length >= QUICK_BAR_MIN) break
    if (allowed.has(k) && !out.includes(k)) out.push(k)
  }
  return out
}

/** Split the bar items around the centre Scan button; the right side also holds the fixed "More". */
export function splitQuickBar<T>(items: readonly T[]): [T[], T[]] {
  const left = Math.floor((items.length + 1) / 2)
  return [items.slice(0, left), items.slice(left)]
}

const KEY = 'pn-quickbar'
const EVENT = 'pn-quickbar-change'

function readRaw(): string | null {
  try {
    return localStorage.getItem(KEY)
  } catch {
    return null
  }
}

/** The stored choice, sanitised against every candidate (filter by availability at render time). */
export function getQuickBar(): NavKey[] {
  const raw = readRaw()
  if (raw === null) return [...QUICK_BAR_DEFAULT]
  try {
    return sanitizeQuickBar(JSON.parse(raw))
  } catch {
    return [...QUICK_BAR_DEFAULT]
  }
}

export function setQuickBar(keys: readonly NavKey[] | null): void {
  try {
    if (keys === null) localStorage.removeItem(KEY)
    else localStorage.setItem(KEY, JSON.stringify(sanitizeQuickBar(keys)))
  } catch {
    /* private mode: not remembered */
  }
  window.dispatchEvent(new Event(EVENT))
}

function subscribe(cb: () => void) {
  const onStorage = (e: StorageEvent) => e.key === KEY && cb()
  window.addEventListener(EVENT, cb)
  window.addEventListener('storage', onStorage)
  return () => {
    window.removeEventListener(EVENT, cb)
    window.removeEventListener('storage', onStorage)
  }
}

/** The stored quick-bar keys (raw JSON string as the snapshot so it is referentially stable). */
export function useQuickBar(available?: readonly NavKey[]): NavKey[] {
  const raw = useSyncExternalStore(subscribe, readRaw, () => null)
  let stored: unknown = QUICK_BAR_DEFAULT
  if (raw !== null) {
    try {
      stored = JSON.parse(raw)
    } catch {
      /* fall back to defaults */
    }
  }
  return sanitizeQuickBar(stored, available)
}
