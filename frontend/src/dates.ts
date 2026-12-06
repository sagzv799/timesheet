import type { IsoDate } from './api/types'

// Calendar dates as "YYYY-MM-DD" strings, never Date objects with a time zone attached.
//
// `new Date("2026-12-07")` means midnight UTC, which is still Sunday evening in New York: one wrong
// time zone and the whole week shifts by a day. So dates stay strings, and arithmetic is done in whole
// days on UTC midnights, where there's no daylight saving to trip over. Weeks run Monday to Sunday,
// exactly as the backend's WeekMath says.

const DAY_MS = 86_400_000

function toUtcMs(date: IsoDate): number {
  const [y, m, d] = date.split('-').map(Number)
  return Date.UTC(y, m - 1, d)
}

function fromUtcMs(ms: number): IsoDate {
  return new Date(ms).toISOString().slice(0, 10)
}

/** Today where the person is (not in UTC). */
export function today(now: Date = new Date()): IsoDate {
  const y = now.getFullYear()
  const m = String(now.getMonth() + 1).padStart(2, '0')
  const d = String(now.getDate()).padStart(2, '0')
  return `${y}-${m}-${d}`
}

export function addDays(date: IsoDate, days: number): IsoDate {
  return fromUtcMs(toUtcMs(date) + days * DAY_MS)
}

/** 0 = Monday ... 6 = Sunday. */
export function dayOfWeek(date: IsoDate): number {
  return (new Date(toUtcMs(date)).getUTCDay() + 6) % 7
}

/** The Monday of the week containing `date`. */
export function weekStart(date: IsoDate): IsoDate {
  return addDays(date, -dayOfWeek(date))
}

export function isWeekStart(date: IsoDate): boolean {
  return /^\d{4}-\d{2}-\d{2}$/.test(date) && dayOfWeek(date) === 0 && fromUtcMs(toUtcMs(date)) === date
}

/** The seven days of the week starting `monday`. */
export function daysOfWeek(monday: IsoDate): IsoDate[] {
  return Array.from({ length: 7 }, (_, i) => addDays(monday, i))
}

/** "Mon 7 Dec" */
export function formatDay(date: IsoDate): string {
  return new Date(toUtcMs(date)).toLocaleDateString('en-GB', {
    weekday: 'short', day: 'numeric', month: 'short', timeZone: 'UTC',
  })
}

/** "7 – 13 Dec 2026", or across months/years "28 Dec 2026 – 3 Jan 2027" */
export function formatWeek(monday: IsoDate): string {
  const sunday = addDays(monday, 6)
  const opts = { timeZone: 'UTC' } as const
  const start = new Date(toUtcMs(monday))
  const end = new Date(toUtcMs(sunday))
  const sameYear = start.getUTCFullYear() === end.getUTCFullYear()
  const sameMonth = sameYear && start.getUTCMonth() === end.getUTCMonth()
  const left = start.toLocaleDateString('en-GB', {
    ...opts, day: 'numeric', ...(sameMonth ? {} : { month: 'short' }), ...(sameYear ? {} : { year: 'numeric' }),
  })
  const right = end.toLocaleDateString('en-GB', { ...opts, day: 'numeric', month: 'short', year: 'numeric' })
  return `${left} – ${right}`
}

/**
 * 90 → "1h 30m", 480 → "8h", 45 → "45m". Units spelled out, so 7:30 can't be misread as minutes and
 * seconds, and in a form the duration box accepts back.
 */
export function formatMinutes(minutes: number): string {
  const h = Math.floor(minutes / 60)
  const m = minutes % 60
  if (h === 0) return m === 0 ? '0h' : `${m}m`
  return m === 0 ? `${h}h` : `${h}h ${m}m`
}
