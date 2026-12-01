import { useEffect, useId, useRef, useState, type ReactNode } from "react";
import { Check, ChevronDown } from "lucide-react";
import { cn } from "../../lib/format";

export interface MenuOption {
  id: string;
  label: ReactNode;
  /** accessible text when label is not plain text */
  text?: string;
  hint?: ReactNode;
  dot?: string;
}

/**
 * Filter chip that opens a small menu of choices: single (radio) or multiple (checkbox).
 * Closes on outside click and Escape; Escape returns focus to the chip.
 */
export function FilterMenu({
  label,
  active,
  options,
  selected,
  onSelect,
  multiple,
  icon,
  footer,
}: {
  label: string;
  active: boolean;
  options: MenuOption[];
  selected: ReadonlySet<string>;
  onSelect: (id: string) => void;
  multiple?: boolean;
  icon?: ReactNode;
  footer?: ReactNode;
}) {
  const [open, setOpen] = useState(false);
  const ref = useRef<HTMLDivElement>(null);
  const btn = useRef<HTMLButtonElement>(null);
  const menuId = useId();
  const close = (refocus: boolean) => {
    setOpen(false);
    if (refocus) btn.current?.focus();
  };
  useEffect(() => {
    if (!open) return;
    const onDoc = (e: Event) =>
      !ref.current?.contains(e.target as Node) && setOpen(false);
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        setOpen(false);
        btn.current?.focus();
      }
    };
    document.addEventListener("mousedown", onDoc);
    document.addEventListener("keydown", onKey);
    const items =
      ref.current?.querySelectorAll<HTMLElement>('[role^="menuitem"]');
    const checked = ref.current?.querySelector<HTMLElement>(
      '[role^="menuitem"][aria-checked="true"]',
    );
    (checked ?? items?.[0])?.focus();
    return () => {
      document.removeEventListener("mousedown", onDoc);
      document.removeEventListener("keydown", onKey);
    };
  }, [open]);
  const role = multiple ? "menuitemcheckbox" : "menuitemradio";
  return (
    <div
      className="relative shrink-0"
      ref={ref}
      onBlur={(e) => {
        // Tab (or a click) out of the menu closes it
        // Only when focus moves somewhere else: Safari/Firefox on macOS do not focus buttons on
        // click, so a click inside the menu blurs with relatedTarget null (outside clicks and
        // Escape close it on their own).
        const to = e.relatedTarget as Node | null;
        if (open && to && !e.currentTarget.contains(to)) setOpen(false);
      }}
    >
      <button
        ref={btn}
        type="button"
        aria-haspopup="menu"
        aria-expanded={open}
        aria-controls={open ? menuId : undefined}
        onClick={() => setOpen((o) => !o)}
        className={cn(
          "inline-flex min-h-10 items-center gap-1.5 rounded-full px-3.5 text-sm font-medium whitespace-nowrap ring-1 transition-colors",
          active
            ? "bg-leaf-600 text-white ring-leaf-600"
            : "bg-surface text-ink-700 ring-cream-200 hover:bg-cream-200/70",
        )}
      >
        {icon}
        {label}
        <ChevronDown className="size-4" aria-hidden />
      </button>
      {open && (
        <div
          id={menuId}
          role="menu"
          aria-label={label}
          onKeyDown={(e) => {
            const items = [
              ...(ref.current?.querySelectorAll<HTMLElement>(
                '[role^="menuitem"]',
              ) ?? []),
            ];
            if (items.length === 0) return;
            const i = items.indexOf(document.activeElement as HTMLElement);
            const next =
              e.key === "ArrowDown"
                ? (i + 1) % items.length
                : e.key === "ArrowUp"
                  ? (i - 1 + items.length) % items.length
                  : e.key === "Home"
                    ? 0
                    : e.key === "End"
                      ? items.length - 1
                      : null;
            if (next == null) return;
            e.preventDefault();
            items[next]?.focus();
          }}
          className="pn-pop absolute left-0 z-30 mt-1 max-h-80 min-w-56 overflow-y-auto rounded-2xl bg-surface p-1.5 shadow-xl ring-1 ring-cream-200"
        >
          {options.map((o) => {
            const on = selected.has(o.id);
            return (
              <button
                key={o.id}
                type="button"
                role={role}
                aria-checked={on}
                aria-label={o.text}
                onClick={() => {
                  onSelect(o.id);
                  if (!multiple) close(true);
                }}
                className={cn(
                  "flex min-h-10 w-full items-center gap-2 rounded-xl px-3 text-left text-sm hover:bg-cream-100 focus-visible:bg-cream-100 focus-visible:outline-none",
                  on && "font-semibold text-leaf-700",
                )}
              >
                {o.dot && (
                  <span
                    aria-hidden
                    className="size-3 shrink-0 rounded-full"
                    style={{ background: o.dot }}
                  />
                )}
                <span className="min-w-0 flex-1 truncate">{o.label}</span>
                {o.hint != null && (
                  <span className="text-xs text-ink-500">{o.hint}</span>
                )}
                <Check
                  className={cn(
                    "size-4 shrink-0",
                    on ? "opacity-100" : "opacity-0",
                  )}
                  aria-hidden
                />
              </button>
            );
          })}
          {footer && (
            <div className="mt-1 border-t border-cream-200 pt-1">{footer}</div>
          )}
        </div>
      )}
    </div>
  );
}
