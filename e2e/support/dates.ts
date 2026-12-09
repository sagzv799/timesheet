// The same date sums and wording as the app (frontend/src/dates.ts), so steps can say "today".

export type IsoDate = string

export function today(now = new Date()): IsoDate {
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`
}

const toUtc = (date: IsoDate) => {
  const [y, m, d] = date.split('-').map(Number)
  return Date.UTC(y, m - 1, d)
}

export function addDays(date: IsoDate, days: number): IsoDate {
  return new Date(toUtc(date) + days * 86_400_000).toISOString().slice(0, 10)
}

export function weekStart(date: IsoDate): IsoDate {
  return addDays(date, -((new Date(toUtc(date)).getUTCDay() + 6) % 7))
}

/** "Mon 7 Dec", as the grid and panels write a day. */
export function formatDay(date: IsoDate): string {
  return new Date(toUtc(date)).toLocaleDateString('en-GB', {
    weekday: 'short', day: 'numeric', month: 'short', timeZone: 'UTC',
  })
}

/** "today", "yesterday", "this monday", or an ISO date. */
export function resolveDay(words: string, now = today()): IsoDate {
  const w = words.trim().toLowerCase()
  if (w === 'today') return now
  if (w === 'yesterday') return addDays(now, -1)
  const weekdays = ['monday', 'tuesday', 'wednesday', 'thursday', 'friday', 'saturday', 'sunday']
  const match = /^this (\w+)$/.exec(w)
  if (match && weekdays.includes(match[1])) return addDays(weekStart(now), weekdays.indexOf(match[1]))
  if (/^\d{4}-\d{2}-\d{2}$/.test(w)) return w
  throw new Error(`Don't know which day "${words}" is. Use today, yesterday, "this monday" or 2026-12-07.`)
}
