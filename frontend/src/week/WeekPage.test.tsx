import { QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { MemoryRouter, useLocation } from 'react-router'
import { createQueryClient } from '../api/queryClient'
import type { WeekDay, WeekView } from '../api/types'
import AppRoutes from '../AppRoutes'
import { daysOfWeek } from '../dates'

vi.mock('../auth/navigation', () => ({ goTo: vi.fn(), clearAuthParams: vi.fn() }))

const MONDAY = '2026-12-07'

function day(date: string, minutes: number, extra: Partial<WeekDay> = {}): WeekDay {
  return { date, minutes, hours: minutes / 60, locked: false, editable: true, ...extra }
}

function week(overrides: Partial<WeekView> = {}): WeekView {
  const dates = daysOfWeek(MONDAY)
  return {
    weekStart: MONDAY, weekEnd: dates[6], person: { id: 1, name: 'Alice' }, status: 'OPEN',
    submittedAt: null, reopenedAt: null, lockedThrough: null,
    days: [day(dates[0], 300), day(dates[1], 120), day(dates[2], 0), day(dates[3], 0), day(dates[4], 90),
      day(dates[5], 0), day(dates[6], 15)],
    rows: [
      { projectId: 1, projectCode: 'ACME', taskId: 11, taskName: 'Design', days: [0, 120, 0, 0, 0, 0, 0], minutes: 120, hours: 2 },
      { projectId: 1, projectCode: 'ACME', taskId: 10, taskName: 'Development', days: [300, 0, 0, 0, 0, 0, 15], minutes: 315, hours: 5.25 },
      { projectId: 2, projectCode: 'INTERNAL', taskId: 20, taskName: 'Training', days: [0, 0, 0, 0, 90, 0, 0], minutes: 90, hours: 1.5 },
    ],
    projects: [
      { projectId: 1, code: 'ACME', name: 'Website', billable: true, minutes: 435, hours: 7.25 },
      { projectId: 2, code: 'INTERNAL', name: 'Internal', billable: false, minutes: 90, hours: 1.5 },
    ],
    totalMinutes: 525, totalHours: 8.75, entries: [],
    ...overrides,
  }
}

function serve(body: WeekView) {
  return vi.spyOn(globalThis, 'fetch').mockImplementation(async () => new Response(JSON.stringify(body)))
}

function Where() {
  return <span data-testid="where">{useLocation().pathname}</span>
}

function open(path: string) {
  return render(
    <QueryClientProvider client={createQueryClient()}>
      <MemoryRouter initialEntries={[path]}>
        <AppRoutes />
        <Where />
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

describe('the week page', () => {
  beforeEach(() => {
    // Wednesday 9 December 2026, so "today" and "this week" don't depend on when the tests run.
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date(2026, 11, 9, 10, 0))
  })
  afterEach(() => {
    vi.useRealTimers()
  })

  it('shows a row per project and task, a column per day, and the totals', async () => {
    const fetchSpy = serve(week())
    open(`/weeks/${MONDAY}`)

    const table = await screen.findByRole('table')
    expect(fetchSpy).toHaveBeenCalledWith('/api/weeks/2026-12-07', expect.anything())
    expect(screen.getByRole('heading', { level: 1 })).toHaveTextContent('7 – 13 Dec 2026')

    const headers = within(table).getAllByRole('columnheader').map((h) => h.textContent)
    expect(headers).toEqual(['Project · task', 'Mon 7 Dec', 'Tue 8 Dec', 'Wed 9 Dec', 'Thu 10 Dec',
      'Fri 11 Dec', 'Sat 12 Dec', 'Sun 13 Dec', 'Total'])

    const dev = within(table).getByRole('row', { name: /ACME · Development/ })
    expect(within(dev).getAllByRole('cell').map((c) => c.textContent))
      .toEqual(['5h', '', '', '', '', '', '15m', '5h 15m']) // empty days stay blank

    const totals = within(table).getByRole('row', { name: /Day total/ })
    expect(within(totals).getAllByRole('cell').map((c) => c.textContent))
      .toEqual(['5h', '2h', '', '', '1h 30m', '', '15m', '8h 45m'])
  })

  it('marks today’s column', async () => {
    serve(week())
    open(`/weeks/${MONDAY}`)

    expect(await screen.findByRole('columnheader', { name: 'Wed 9 Dec' })).toHaveClass('today')
    expect(screen.getByRole('columnheader', { name: 'Tue 8 Dec' })).not.toHaveClass('today')
  })

  it('totals by project, with non-billable marked', async () => {
    serve(week())
    open(`/weeks/${MONDAY}`)

    const byProject = await screen.findByRole('region', { name: 'Totals by project' })
    expect(within(byProject).getAllByRole('listitem').map((li) => li.textContent))
      .toEqual(['ACME Website7h 15m', 'INTERNAL Internal (non-billable)1h 30m'])
  })

  it('an empty week says so', async () => {
    serve(week({ rows: [], projects: [], totalMinutes: 0, days: daysOfWeek(MONDAY).map((d) => day(d, 0)) }))
    open(`/weeks/${MONDAY}`)

    expect(await screen.findByText('No time logged this week yet.')).toBeInTheDocument()
    expect(screen.queryByRole('region', { name: 'Totals by project' })).not.toBeInTheDocument()
  })

  it('a submitted week says so, and its days are shaded with the reason', async () => {
    serve(week({ status: 'SUBMITTED', days: week().days.map((d) => ({ ...d, editable: false })) }))
    open(`/weeks/${MONDAY}`)

    expect(await screen.findByText('Submitted')).toBeInTheDocument()
    const monday = screen.getByRole('columnheader', { name: 'Mon 7 Dec' })
    expect(monday).toHaveClass('closed')
    expect(monday).toHaveAttribute('title', 'Week submitted')
  })

  it('locked days say the books are closed', async () => {
    const days = week().days.map((d, i) => (i < 3 ? { ...d, locked: true, editable: false } : d))
    serve(week({ lockedThrough: '2026-12-09', days }))
    open(`/weeks/${MONDAY}`)

    expect(await screen.findByText('Books closed through Wed 9 Dec')).toBeInTheDocument()
    expect(screen.getByRole('columnheader', { name: 'Tue 8 Dec' })).toHaveAttribute('title', 'Books closed for this day')
    expect(screen.getByRole('columnheader', { name: 'Thu 10 Dec' })).not.toHaveClass('closed')
  })

  it('previous and next move a week at a time, and "This week" appears when you leave it', async () => {
    serve(week())
    open(`/weeks/${MONDAY}`)
    await screen.findByRole('table')
    expect(screen.queryByRole('link', { name: 'This week' })).not.toBeInTheDocument()

    await userEvent.click(screen.getByRole('link', { name: 'Next week' }))
    expect(screen.getByTestId('where')).toHaveTextContent('/weeks/2026-12-14')

    await userEvent.click(screen.getByRole('link', { name: 'This week' }))
    expect(screen.getByTestId('where')).toHaveTextContent('/weeks/2026-12-07')

    await userEvent.click(screen.getByRole('link', { name: 'Previous week' }))
    expect(screen.getByTestId('where')).toHaveTextContent('/weeks/2026-11-30')
  })

  it('a load failure says what went wrong and offers to try again', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () =>
      new Response(JSON.stringify({ status: 404, code: 'not_found', detail: 'Week not found.' }), { status: 404 }))
    open(`/weeks/${MONDAY}`)

    expect(await screen.findByRole('alert')).toHaveTextContent('Week not found.')
    expect(screen.getByRole('button', { name: 'Try again' })).toBeInTheDocument()
  })
})

describe('addresses', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date(2026, 11, 9, 10, 0))
    serve(week())
  })
  afterEach(() => {
    vi.useRealTimers()
  })

  it.each([
    ['/', '/weeks/2026-12-07'],                       // home is this week
    ['/weeks/2026-12-10', '/weeks/2026-12-07'],       // a Thursday goes to its Monday
    ['/weeks/2027-01-01', '/weeks/2026-12-28'],       // across the new year
    ['/weeks/rubbish', '/weeks/2026-12-07'],          // nonsense goes home, then to this week
    ['/somewhere/else', '/weeks/2026-12-07'],
  ])('%s → %s', async (from, to) => {
    open(from)
    await waitFor(() => expect(screen.getByTestId('where')).toHaveTextContent(to))
  })
})
