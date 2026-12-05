import type { IsoDate } from '../api/types'
import { addDays } from '../dates'

/** Admin screens show a period: a month by default, or any from–to up to 27 weeks (the server's limit). */
export interface Period {
  from: IsoDate
  to: IsoDate
}

const ISO = /^\d{4}-\d{2}-\d{2}$/

/** The calendar month containing `date`, moved by `offset` months (-1 = last month). */
export function month(date: IsoDate, offset = 0): Period {
  const [y, m] = date.split('-').map(Number)
  const first = new Date(Date.UTC(y, m - 1 + offset, 1))
  const from = first.toISOString().slice(0, 10)
  const nextFirst = new Date(Date.UTC(first.getUTCFullYear(), first.getUTCMonth() + 1, 1)).toISOString().slice(0, 10)
  return { from, to: addDays(nextFirst, -1) }
}

/** "December 2026" when the period is exactly one month; otherwise null. */
export function monthName(period: Period): string | null {
  const m = month(period.from)
  if (m.from !== period.from || m.to !== period.to) return null
  return new Date(`${period.from}T00:00:00Z`).toLocaleDateString('en-GB', { month: 'long', year: 'numeric', timeZone: 'UTC' })
}

/** The period in the address (?from=&to=), if it's a sensible one; otherwise `fallback`. */
export function periodFrom(params: URLSearchParams, fallback: Period): Period {
  const from = params.get('from') ?? ''
  const to = params.get('to') ?? ''
  return ISO.test(from) && ISO.test(to) && from <= to ? { from, to } : fallback
}
