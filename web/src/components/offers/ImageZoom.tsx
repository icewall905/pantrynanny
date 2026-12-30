import { useEffect, useRef, useState, type ReactNode } from 'react'
import { createPortal } from 'react-dom'
import { useTranslation } from 'react-i18next'
import { X } from 'lucide-react'
import { cn } from '../../lib/format'

/** Full-screen offer picture. Click anywhere, X or Escape closes it (and only it, not a dialog behind it). */
export function ImageZoom({ src, name, onClose }: { src: string; name: string; onClose: () => void }) {
  const { t } = useTranslation()
  const ref = useRef<HTMLDivElement>(null)
  const close = useRef(onClose)
  useEffect(() => {
    close.current = onClose
  }, [onClose])
  useEffect(() => {
    const prev = document.activeElement as HTMLElement | null
    ref.current?.focus()
    const onKey = (e: KeyboardEvent) => {
      if (e.key !== 'Escape') return
      e.stopImmediatePropagation()
      close.current()
    }
    // capture: runs before the Escape listener of a dialog behind the picture
    document.addEventListener('keydown', onKey, true)
    return () => {
      document.removeEventListener('keydown', onKey, true)
      prev?.focus?.()
    }
  }, [])
  // React events bubble through the portal to the row or option behind it: stop them here.
  return createPortal(
    <div
      ref={ref}
      role="dialog"
      aria-modal="true"
      aria-label={name}
      tabIndex={-1}
      onMouseDown={(e) => e.stopPropagation()}
      onClick={(e) => {
        e.stopPropagation()
        onClose()
      }}
      className="pn-fade fixed inset-0 z-[60] flex cursor-zoom-out flex-col items-center gap-3 bg-black/80 p-4 outline-none"
    >
      <button type="button" aria-label={t('common.close')} className="grid size-11 shrink-0 place-items-center self-end rounded-full bg-surface text-ink-900">
        <X className="size-5" />
      </button>
      <img src={src} alt={name} className="min-h-0 w-full max-w-4xl flex-1 rounded-2xl bg-white object-contain p-3" />
      <p className="text-center font-semibold text-white">{name}</p>
    </div>,
    document.body,
  )
}

/** Makes the picture inside clickable: opens it full screen. */
export function ZoomButton({ src, name, className, children }: { src: string; name: string; className?: string; children: ReactNode }) {
  const { t } = useTranslation()
  const [open, setOpen] = useState(false)
  return (
    <>
      <button
        type="button"
        aria-label={t('offers.enlarge', { name })}
        onClick={(e) => {
          e.stopPropagation()
          setOpen(true)
        }}
        className={cn('cursor-zoom-in rounded-xl focus-visible:outline-2 focus-visible:outline-leaf-500', className)}
      >
        {children}
      </button>
      {open && <ImageZoom src={src} name={name} onClose={() => setOpen(false)} />}
    </>
  )
}
