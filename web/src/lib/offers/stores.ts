// Store chip colours (port of the Android OfferUtils.kt): known chains get their brand colour,
// unknown stores a stable hue from their name.

const STORE_COLORS: Record<string, string> = {
  netto: '#facc15',
  lidl: '#2563eb',
  'rema 1000': '#1d4ed8',
  rema: '#1d4ed8',
  føtex: '#0ea5e9',
  fotex: '#0ea5e9',
  bilka: '#0284c7',
  coop: '#e11d48',
  'coop 365': '#16a34a',
  '365discount': '#16a34a',
  kvickly: '#dc2626',
  superbrugsen: '#ef4444',
  brugsen: '#ef4444',
  meny: '#b91c1c',
  spar: '#16a34a',
  'min købmand': '#16a34a',
  aldi: '#0369a1',
  lovbjerg: '#f59e0b',
  løvbjerg: '#f59e0b',
}

/** "#rrggbb" from hue (0–360), saturation and value (0–1). */
export function hsvToHex(hue: number, saturation: number, value: number): string {
  const h = ((hue % 360) + 360) % 360
  const c = value * saturation
  const x = c * (1 - Math.abs(((h / 60) % 2) - 1))
  const m = value - c
  const sector = Math.floor(h / 60)
  const [r, g, b] =
    sector === 0
      ? [c, x, 0]
      : sector === 1
        ? [x, c, 0]
        : sector === 2
          ? [0, c, x]
          : sector === 3
            ? [0, x, c]
            : sector === 4
              ? [x, 0, c]
              : [c, 0, x]
  const ch = (v: number) =>
    Math.min(255, Math.max(0, Math.round((v + m) * 255)))
      .toString(16)
      .padStart(2, '0')
  return `#${ch(r)}${ch(g)}${ch(b)}`
}

/** CSS hex colour for a store chip; unknown stores get a stable hue (same as Android). */
export function storeColor(storeName: string | null | undefined): string {
  const key = (storeName ?? '').toLowerCase().trim()
  const known = STORE_COLORS[key]
  if (known) return known
  let hash = 0
  for (let i = 0; i < key.length; i++) hash = (hash * 31 + key.charCodeAt(i)) % 360
  return hsvToHex(hash, 0.62, 0.86)
}

/** Black or white text, whichever reads better on `hex`. */
export function textOn(hex: string): '#000000' | '#ffffff' {
  const n = parseInt(hex.replace('#', ''), 16)
  const r = (n >> 16) & 255
  const g = (n >> 8) & 255
  const b = n & 255
  return 0.299 * r + 0.587 * g + 0.114 * b > 150 ? '#000000' : '#ffffff'
}
