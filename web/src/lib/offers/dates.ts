// Offer dates. Offers are Danish: every timestamp is read as a calendar day in Europe/Copenhagen.
// The backend sends timestamptz in UTC, so an offer ending Dec 5 arrives as
// "2026-12-04T23:00:00+00:00"; slicing the string would give Dec 4.
//
// A "Day" is an ISO date string "YYYY-MM-DD" (sorts and compares as text).

import type { Offer } from '../../api/offers'

export type Day = string

export const OFFER_ZONE = 'Europe/Copenhagen'

const DAY_FORMATS = new Map<string, Intl.DateTimeFormat>()

function dayFormat(zone: string): Intl.DateTimeFormat {
  let f = DAY_FORMATS.get(zone)
  if (!f) {
    f = new Intl.DateTimeFormat('en-CA', {
      timeZone: zone,
      year: 'numeric',
      month: '2-digit',
      day: '2-digit',
    })
    DAY_FORMATS.set(zone, f)
  }
  return f
}

/** The calendar day of an instant in `zone`. */
export function dayInZone(date: Date, zone: string = OFFER_ZONE): Day {
  const parts = dayFormat(zone).formatToParts(date)
  const get = (t: string) => parts.find((p) => p.type === t)?.value ?? ''
  return `${get('year')}-${get('month')}-${get('day')}`
}

/** Today in Copenhagen. */
export function todayDay(now: Date = new Date()): Day {
  return dayInZone(now)
}

const HAS_OFFSET = /(?:[zZ]|[+-]\d{2}(?::?\d{2})?)$/
const BARE_DAY = /^\d{4}-\d{2}-\d{2}$/

/**
 * A timestamp with an offset ("2026-12-04T23:00:00+00:00", "…Z", Postgres' "2026-12-04 23:00:00+00")
 * as epoch milliseconds; null for anything else (bare dates and local date-times included).
 */
export function parseInstant(iso: string | null | undefined): number | null {
  if (!iso || !iso.trim()) return null
  let s = iso.trim()
  if (s.length > 10 && s[10] === ' ') s = `${s.slice(0, 10)}T${s.slice(11)}`
  if (s.length <= 10 || !HAS_OFFSET.test(s)) return null
  s = s.replace(/([+-]\d{2})$/, '$1:00').replace(/([+-]\d{2})(\d{2})$/, '$1:$2')
  const t = Date.parse(s)
  return Number.isNaN(t) ? null : t
}

/**
 * The calendar day of an offer date: timestamps with an offset are converted to `zone`; bare dates
 * and local date-times are taken as written.
 */
export function dayOf(iso: string | null | undefined, zone: string = OFFER_ZONE): Day | null {
  if (!iso) return null
  const s = iso.trim()
  if (s.length < 10) return null
  if (s.length > 10) {
    const t = parseInstant(s)
    if (t != null) return dayInZone(new Date(t), zone)
  }
  const d = s.slice(0, 10)
  if (!BARE_DAY.test(d)) return null
  const [y, m, dd] = d.split('-').map(Number)
  const back = new Date(Date.UTC(y, m - 1, dd))
  return back.getUTCMonth() === m - 1 && back.getUTCDate() === dd ? d : null
}

/** Days since 1970-01-01 (no time zone involved). */
export function epochDay(day: Day): number {
  const [y, m, d] = day.split('-').map(Number)
  return Math.round(Date.UTC(y, m - 1, d) / 86_400_000)
}

export function addDays(day: Day, n: number): Day {
  return new Date((epochDay(day) + n) * 86_400_000).toISOString().slice(0, 10)
}

/** ISO weekday: 1 = Monday … 7 = Sunday. */
export function isoWeekday(day: Day): number {
  const wd = new Date(epochDay(day) * 86_400_000).getUTCDay()
  return wd === 0 ? 7 : wd
}

export type Tone = 'neutral' | 'upcoming' | 'urgent'

/**
 * What to say about an offer's dates. The UI turns it into text with validityText() (i18n keys under
 * `offerText.validity.*`); `date` is the day to show ("Starts Thu" uses the weekday of `date`).
 */
export type ValidityLabel =
  | { kind: 'none' }
  | { kind: 'startsTomorrow' }
  /** Starts within the week: "Starts Thu". */
  | { kind: 'startsOn'; date: Day }
  | { kind: 'startsDate'; date: Day }
  | { kind: 'lastDay' }
  | { kind: 'endsTomorrow' }
  | { kind: 'daysLeft'; days: number }
  /** Ends more than 60 days away. */
  | { kind: 'longRunning' }
  | { kind: 'until'; date: Day }

export interface Validity {
  upcoming: boolean
  /** Days from today to the last day (0 = last day today, negative = ended); null without an end. */
  daysLeft: number | null
  start: Day | null
  end: Day | null
  /** Ends today, tomorrow or the day after (and has started). */
  endsSoon: boolean
  label: ValidityLabel
  tone: Tone
  /** Not yet ended (upcoming offers count as live). */
  live: boolean
  ended: boolean
}

export function validity(
  start: string | null | undefined,
  end: string | null | undefined,
  today: Day = todayDay(),
): Validity {
  const s = dayOf(start)
  const e = dayOf(end)
  const upcoming = s != null && s > today
  const daysLeft = e != null ? epochDay(e) - epochDay(today) : null
  let label: ValidityLabel = { kind: 'none' }
  let tone: Tone = 'neutral'
  if (upcoming) {
    const until = epochDay(s) - epochDay(today)
    label =
      until === 1
        ? { kind: 'startsTomorrow' }
        : until < 7
          ? { kind: 'startsOn', date: s }
          : { kind: 'startsDate', date: s }
    tone = 'upcoming'
  } else if (daysLeft != null && e != null) {
    if (daysLeft <= 0) {
      label = { kind: 'lastDay' }
      tone = 'urgent'
    } else if (daysLeft === 1) {
      label = { kind: 'endsTomorrow' }
      tone = 'urgent'
    } else if (daysLeft < 7) {
      label = { kind: 'daysLeft', days: daysLeft }
      tone = daysLeft <= 2 ? 'urgent' : 'neutral'
    } else if (daysLeft > 60) label = { kind: 'longRunning' }
    else label = { kind: 'until', date: e }
  }
  return {
    upcoming,
    daysLeft,
    start: s,
    end: e,
    endsSoon: !upcoming && daysLeft != null && daysLeft <= 2,
    label,
    tone,
    live: (daysLeft ?? 0) >= 0,
    ended: daysLeft != null && daysLeft < 0,
  }
}

export function offerValidity(
  offer: Pick<Offer, 'validity_start' | 'validity_end'>,
  today: Day = todayDay(),
): Validity {
  return validity(offer.validity_start, offer.validity_end, today)
}

export type DateFilter = 'any' | 'today' | 'week' | 'next'

export const DATE_FILTERS: readonly DateFilter[] = ['any', 'today', 'week', 'next']

/** Day window [from, to] for a date filter; weeks run Monday–Sunday. null = no limit. */
export function dateWindow(filter: DateFilter, today: Day = todayDay()): [Day, Day] | null {
  const monday = addDays(today, 1 - isoWeekday(today))
  switch (filter) {
    case 'any':
      return null
    case 'today':
      return [today, today]
    case 'week':
      return [today, addDays(monday, 6)]
    case 'next':
      return [addDays(monday, 7), addDays(monday, 13)]
  }
}

export function overlaps(v: Pick<Validity, 'start' | 'end'>, window: [Day, Day] | null): boolean {
  if (!window) return true
  if (v.start != null && v.start > window[1]) return false
  if (v.end != null && v.end < window[0]) return false
  return true
}

/** Imported within the last `hours` (by the offer's created_at). */
export function isNewOffer(offer: Pick<Offer, 'created_at'>, hours = 48, now: number = Date.now()): boolean {
  const t = parseInstant(offer.created_at)
  return t != null && now - t < hours * 3_600_000
}

/** How long ago something happened; text via relativeAgeText(). */
export type RelativeAge =
  { kind: 'justNow' } | { kind: 'minutes'; n: number } | { kind: 'hours'; n: number } | { kind: 'days'; n: number }

export function relativeAge(iso: string | null | undefined, now: number = Date.now()): RelativeAge | null {
  const t = parseInstant(iso)
  if (t == null) return null
  const mins = Math.round((now - t) / 60_000)
  if (mins < 1) return { kind: 'justNow' }
  if (mins < 60) return { kind: 'minutes', n: mins }
  const hours = Math.round(mins / 60)
  if (hours < 36) return { kind: 'hours', n: hours }
  return { kind: 'days', n: Math.round(hours / 24) }
}
