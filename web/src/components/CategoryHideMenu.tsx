import { useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { EyeOff } from 'lucide-react'
import type { Category } from '../api/types'
import { cn } from '../lib/format'

/** Multi-select menu: tick the categories to hide from the list. */
export function CategoryHideMenu({
  categories,
  hidden,
  onToggle,
}: {
  categories: readonly Category[]
  hidden: ReadonlySet<string>
  onToggle: (id: string) => void
}) {
  const { t } = useTranslation()
  const [open, setOpen] = useState(false)
  const ref = useRef<HTMLDivElement>(null)
  useEffect(() => {
    if (!open) return
    const onDoc = (e: Event) => !ref.current?.contains(e.target as Node) && setOpen(false)
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && setOpen(false)
    document.addEventListener('mousedown', onDoc)
    document.addEventListener('keydown', onKey)
    return () => {
      document.removeEventListener('mousedown', onDoc)
      document.removeEventListener('keydown', onKey)
    }
  }, [open])
  const count = categories.filter((c) => hidden.has(c.id)).length
  return (
    <div className="relative" ref={ref}>
      <button
        type="button"
        aria-haspopup="true"
        aria-expanded={open}
        onClick={() => setOpen((o) => !o)}
        className={cn(
          'inline-flex min-h-11 items-center gap-2 rounded-xl px-4 text-sm font-semibold ring-1 ring-cream-200 hover:bg-cream-200/70',
          count ? 'bg-leaf-50 text-leaf-700' : 'bg-surface text-ink-900',
        )}
      >
        <EyeOff className="size-4" aria-hidden />
        {t('inventory.hideCategories')}
        {count > 0 && <span className="tabular-nums">({count})</span>}
      </button>
      {open && (
        <div
          role="group"
          aria-label={t('inventory.hideCategories')}
          className="pn-pop absolute left-0 top-full z-30 mt-1 max-h-72 w-64 overflow-auto rounded-2xl bg-surface p-2 shadow-lg ring-1 ring-cream-200"
        >
          {categories.map((c) => (
            <label key={c.id} className="flex min-h-10 cursor-pointer items-center gap-2 rounded-xl px-2 text-sm hover:bg-cream-100">
              <input type="checkbox" className="size-4 accent-leaf-600" checked={hidden.has(c.id)} onChange={() => onToggle(c.id)} />
              <span className="truncate">{[c.icon, c.name].filter(Boolean).join(' ')}</span>
            </label>
          ))}
        </div>
      )}
    </div>
  )
}
