import { QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createQueryClient } from '../api/queryClient'
import type { WeekView } from '../api/types'
import AppRoutes from '../AppRoutes'
import { daysOfWeek } from '../dates'

vi.mock('../auth/navigation', () => ({ goTo: vi.fn(), clearAuthParams: vi.fn() }))

const MONDAY = '2026-12-07'

/** Mon–Wed logged, Thu–Fri empty, weekend empty (weekend gaps aren't warned about). */
function weekWith(minutesPerDay: number[], status: WeekView['status'] = 'OPEN'): WeekView {
  const days = daysOfWeek(MONDAY)
  const total = minutesPerDay.reduce((a, b) => a + b, 0)
  return {
    weekStart: MONDAY, weekEnd: days[6], person: { id: 1, name: 'Alice' }, status,
    submittedAt: status === 'SUBMITTED' ? '2026-12-11T17:00:00Z' : null, reopenedAt: null, lockedThrough: null,
    days: days.map((date, i) => ({ date, minutes: minutesPerDay[i], hours: 0, locked: false, editable: status === 'OPEN' })),
    rows: total ? [{ projectId: 1, projectCode: 'ACME', taskId: 10, taskName: 'Development', days: minutesPerDay, minutes: total, hours: 0 }] : [],
    projects: [], totalMinutes: total, totalHours: total / 60, entries: [],
  }
}

/** A server whose week becomes SUBMITTED when submitted, or which refuses with `refusal`. */
function server(initial: WeekView, refusal?: { code: string; detail: string }) {
  let current = initial
  const submits: string[] = []
  vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
    const url = String(input)
    if (url === '/api/projects') {
      return new Response(JSON.stringify([{ id: 1, code: 'ACME', name: 'Website', client: 'Acme', billable: true,
        archived: false, tasks: [{ id: 10, name: 'Development', archived: false }] }]))
    }
    if (url.endsWith('/submit') && init?.method === 'POST') {
      submits.push(url)
      if (refusal) {
        current = { ...current, status: 'SUBMITTED', days: current.days.map((d) => ({ ...d, editable: false })) }
        return new Response(JSON.stringify({ status: 409, ...refusal }), { status: 409 })
      }
      current = { ...current, status: 'SUBMITTED', submittedAt: '2026-12-09T10:00:00Z', days: current.days.map((d) => ({ ...d, editable: false })) }
      return new Response(JSON.stringify(current))
    }
    if (url.startsWith('/api/weeks/')) return new Response(JSON.stringify(current))
    throw new Error(`unexpected ${url}`)
  })
  return submits
}

async function open() {
  render(
    <QueryClientProvider client={createQueryClient()}>
      <MemoryRouter initialEntries={[`/weeks/${MONDAY}`]}>
        <AppRoutes />
      </MemoryRouter>
    </QueryClientProvider>,
  )
  await screen.findByRole('table')
}

describe('submitting a week', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date(2026, 11, 11, 16, 0)) // Friday afternoon
  })
  afterEach(() => {
    vi.useRealTimers()
  })

  it('asks first, naming the total and any weekday with nothing logged', async () => {
    const submits = server(weekWith([480, 480, 450, 0, 0, 0, 0]))
    await open()

    await userEvent.click(screen.getByRole('button', { name: 'Submit week…' }))

    const confirm = screen.getByRole('alertdialog')
    expect(confirm).toHaveAccessibleName('Submit 23h 30m for 7 – 13 Dec 2026?')
    expect(confirm).toHaveTextContent('Thursday and Friday have no time logged.')
    expect(confirm).toHaveTextContent('only an admin can reopen it')
    expect(screen.getByRole('button', { name: 'Submit' })).toHaveFocus()
    expect(submits).toEqual([])
  })

  it('submitting makes the whole week read-only and removes the ways to add time', async () => {
    const submits = server(weekWith([480, 480, 480, 480, 480, 0, 0]))
    await open()
    expect(screen.getByRole('combobox', { name: 'Quick add' })).toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'Submit week…' }))
    expect(screen.getByRole('alertdialog')).not.toHaveTextContent('no time logged') // a full week: no warning
    await userEvent.click(screen.getByRole('button', { name: 'Submit' }))

    expect(await screen.findByText('Submitted')).toBeInTheDocument()
    expect(submits).toEqual(['/api/weeks/2026-12-07/submit'])
    expect(screen.getByRole('status')).toHaveTextContent('Week submitted.')
    expect(screen.queryByRole('combobox', { name: 'Quick add' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Add time' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /ACME Development, Mon/ })).not.toBeInTheDocument() // cells read-only
    expect(screen.queryByRole('button', { name: 'Submit week…' })).not.toBeInTheDocument()
  })

  it('an empty week gets its own warning', async () => {
    server(weekWith([0, 0, 0, 0, 0, 0, 0]))
    await open()

    await userEvent.click(screen.getByRole('button', { name: 'Submit week…' }))

    expect(screen.getByRole('alertdialog')).toHaveTextContent('Nothing is logged this week.')
  })

  it('three or more missing days read naturally', async () => {
    server(weekWith([480, 0, 0, 0, 480, 0, 0]))
    await open()
    await userEvent.click(screen.getByRole('button', { name: 'Submit week…' }))
    expect(screen.getByRole('alertdialog')).toHaveTextContent('Tuesday, Wednesday and Thursday have no time logged.')
  })

  it('Cancel or Esc backs out without sending anything', async () => {
    const submits = server(weekWith([480, 0, 0, 0, 0, 0, 0]))
    await open()

    await userEvent.click(screen.getByRole('button', { name: 'Submit week…' }))
    await userEvent.click(screen.getByRole('button', { name: 'Cancel' }))
    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'Submit week…' }))
    await userEvent.keyboard('{Escape}')
    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument()
    expect(submits).toEqual([])
  })

  it('a refusal is shown in the server’s words and the week is reloaded', async () => {
    server(weekWith([480, 0, 0, 0, 0, 0, 0]), { code: 'already_submitted', detail: 'This week is already submitted.' })
    await open()

    await userEvent.click(screen.getByRole('button', { name: 'Submit week…' }))
    await userEvent.click(screen.getByRole('button', { name: 'Submit' }))

    // Submitted in another tab: the reload shows it, and the message says why nothing happened.
    await waitFor(() => expect(screen.getByText('Submitted')).toBeInTheDocument())
    expect(screen.getByRole('alert')).toHaveTextContent('This week is already submitted.')
    expect(screen.queryByRole('button', { name: 'Submit week…' })).not.toBeInTheDocument()
  })

  it('a submitted week has no submit button', async () => {
    server(weekWith([480, 480, 480, 480, 480, 0, 0], 'SUBMITTED'))
    await open()

    expect(screen.queryByRole('button', { name: 'Submit week…' })).not.toBeInTheDocument()
  })
})
