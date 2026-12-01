// Text helpers shared by the offer matching code (port of the Android OfferUtils.kt).

const NON_WORD = /[^a-z0-9æøå%]+/g

/** Lowercase, strip accents but keep æ/ø/å so Danish words stay distinct; punctuation → single spaces. */
export function normalize(value: string | null | undefined): string {
  if (!value) return ''
  const lower = value.toLowerCase().replace(/æ/g, '\u0001').replace(/ø/g, '\u0002').replace(/å/g, '\u0003')
  const stripped = lower
    .normalize('NFD')
    .replace(/\p{Mn}+/gu, '')
    .replaceAll('\u0001', 'æ')
    .replaceAll('\u0002', 'ø')
    .replaceAll('\u0003', 'å')
  return stripped.replace(NON_WORD, ' ').trim()
}

export function tokenize(query: string | null | undefined): string[] {
  return normalize(query)
    .split(' ')
    .filter((w) => w.length > 0)
}

const KR_FORMATS = new Map<number, Intl.NumberFormat>()

/** "12", "12,50" (Danish number format, also in English, as on the price tags); "–" for no price. */
export function formatKr(value: number | null | undefined, decimals?: number): string {
  if (value == null || !Number.isFinite(value)) return '–'
  const d = decimals ?? (value === Math.floor(value) ? 0 : 2)
  let f = KR_FORMATS.get(d)
  if (!f) {
    f = new Intl.NumberFormat('da-DK', {
      minimumFractionDigits: d,
      maximumFractionDigits: d,
    })
    KR_FORMATS.set(d, f)
  }
  return f.format(value)
}

export const daCollator = new Intl.Collator('da')

/** First letter upper-cased (Danish rules), rest kept. */
export function capitalize(text: string | null | undefined): string {
  const t = (text ?? '').trim()
  return t ? t.charAt(0).toLocaleUpperCase('da-DK') + t.slice(1) : ''
}
