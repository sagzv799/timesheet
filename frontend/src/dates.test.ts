import { describe, expect, it } from 'vitest'
import { addDays, daysOfWeek, formatDay, formatMinutes, formatWeek, isWeekStart, today, weekStart } from './dates'

describe('weekStart (the same cases as the backend WeekMathTest)', () => {
  it.each([
    ['2026-12-07', '2026-12-07'], // a Monday is its own week start
    ['2026-12-09', '2026-12-07'], // Wednesday
    ['2026-12-13', '2026-12-07'], // Sunday belongs to the week before it
    ['2026-12-14', '2026-12-14'], // next Monday
    ['2026-01-01', '2025-12-29'], // New Year's Day is in a week that started last year
    ['2026-12-31', '2026-12-28'], // and New Year's Eve in one that ends next year
    ['2024-02-29', '2024-02-26'], // leap day
  ])('%s is in the week starting %s', (date, monday) => {
    expect(weekStart(date)).toBe(monday)
  })
})

describe('dates without time zones', () => {
  it('today is the local date, not the UTC one', () => {
    // 11:30pm on Sunday locally can already be Monday in UTC; the person's week is still the old one.
    expect(today(new Date(2026, 11, 13, 23, 30))).toBe('2026-12-13')
    expect(today(new Date(2026, 11, 14, 0, 15))).toBe('2026-12-14')
  })

  it('adding days crosses months, years and daylight-saving changes cleanly', () => {
    expect(addDays('2026-12-28', 6)).toBe('2027-01-03')
    expect(addDays('2026-03-07', 1)).toBe('2026-03-08') // US clocks change on the 8th
    expect(addDays('2026-03-08', 1)).toBe('2026-03-09')
    expect(addDays('2026-11-01', -1)).toBe('2026-10-31')
  })

  it('a week is seven days, Monday first, even across the new year', () => {
    expect(daysOfWeek('2026-12-28')).toEqual([
      '2026-12-28', '2026-12-29', '2026-12-30', '2026-12-31', '2027-01-01', '2027-01-02', '2027-01-03',
    ])
  })

  it('only real Mondays are week starts', () => {
    expect(isWeekStart('2026-12-07')).toBe(true)
    expect(isWeekStart('2026-12-08')).toBe(false)
    expect(isWeekStart('2026-02-30')).toBe(false) // not a real date
    expect(isWeekStart('next monday')).toBe(false)
  })
})

describe('formatting', () => {
  it('days', () => {
    expect(formatDay('2026-12-07')).toBe('Mon 7 Dec')
  })

  it('weeks, within a month, across months, across years', () => {
    expect(formatWeek('2026-12-07')).toBe('7 – 13 Dec 2026')
    expect(formatWeek('2026-11-30')).toBe('30 Nov – 6 Dec 2026')
    expect(formatWeek('2026-12-28')).toBe('28 Dec 2026 – 3 Jan 2027')
  })

  it('minutes as hours and minutes, with the units spelled out', () => {
    expect(formatMinutes(90)).toBe('1h 30m')
    expect(formatMinutes(450)).toBe('7h 30m')
    expect(formatMinutes(480)).toBe('8h')
    expect(formatMinutes(45)).toBe('45m')
    expect(formatMinutes(15)).toBe('15m')
    expect(formatMinutes(0)).toBe('0h')
    expect(formatMinutes(1440)).toBe('24h')
    expect(formatMinutes(1395)).toBe('23h 15m')
  })
})
