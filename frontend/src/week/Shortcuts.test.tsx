import { QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, useLocation } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createQueryClient } from '../api/queryClient'
import type { ProjectView, WeekView } from '../api/types'
import AppRoutes from '../AppRoutes'
import { daysOfWeek } from '../dates'

vi.mock('../auth/navigation', () => ({ goTo: vi.fn(), clearAuthParams: vi.fn() }))

const MONDAY = '2026-12-07'

const projects: ProjectView[] = [{ id: 1, code: 'ACME', name: 'Website', client: 'Acme', billable: true, archived: false,
  tasks: [{ id: 10, name: 'Development', archived: false }, { id: 11, name: 'Design', archived: false }] }]

/** Two rows; Monday to Friday open, the weekend closed. */
function weekFor(monday: string): WeekView {
  const days = daysOfWeek(monday)
  return {
    weekStart: monday, weekEnd: days[6], person: { id: 1, name: 'Alice' }, status: 'OPEN',
    submittedAt: null, reopenedAt: null, lockedThrough: null,
    days: days.map((date, i) => ({ date, minutes: 0, hours: 0, locked: false, editable: i < 5 })),
    rows: [
      { projectId: 1, projectCode: 'ACME', taskId: 11, taskName: 'Design', days: [60, 0, 0, 0, 0, 0, 0], minutes: 60, hours: 1 },
      { projectId: 1, projectCode: 'ACME', taskId: 10, taskName: 'Development', days: [0, 120, 0, 0, 0, 0, 0], minutes: 120, hours: 2 },
    ],
    projects: [], totalMinutes: 180, totalHours: 3, entries: [],
  }
}

function Where() {
  return <span data-testid="where">{useLocation().pathname}</span>
}

async function open() {
  vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
    const url = String(input)
    if (url === '/api/projects') return new Response(JSON.stringify(projects))
    const monday = url.match(/\/api\/weeks\/([\d-]+)/)?.[1]
    if (monday) return new Response(JSON.stringify(weekFor(monday)))
    throw new Error(`unexpected ${url}`)
  })
  render(
    <QueryClientProvider client={createQueryClient()}>
      <MemoryRouter initialEntries={[`/weeks/${MONDAY}`]}>
        <AppRoutes />
        <Where />
      </MemoryRouter>
    </QueryClientProvider>,
  )
  await screen.findByRole('table')
}

const where = () => screen.getByTestId('where').textContent
const cell = (name: RegExp) => screen.getByRole('button', { name })

describe('keyboard shortcuts', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date(2026, 11, 9, 10, 0)) // Wednesday
  })
  afterEach(() => {
    vi.useRealTimers()
  })

  it('[ and ] move a week, t comes back to this week', async () => {
    await open()

    await userEvent.keyboard(']')
    expect(where()).toBe('/weeks/2026-12-14')
    await userEvent.keyboard(']')
    expect(where()).toBe('/weeks/2026-12-21')
    await userEvent.keyboard('t')
    expect(where()).toBe('/weeks/2026-12-07')
    await userEvent.keyboard('[[') // user-event writes a literal "[" as "[["
    expect(where()).toBe('/weeks/2026-11-30')
  })

  it('/ and n jump to quick add, and the key isn’t typed into it', async () => {
    await open()
    const box = screen.getByRole('combobox', { name: 'Quick add' })

    await userEvent.keyboard('/')
    expect(box).toHaveFocus()
    expect(box).toHaveValue('')

    box.blur()
    await userEvent.keyboard('n')
    expect(box).toHaveFocus()
    expect(box).toHaveValue('')
  })

  it('does nothing while you’re typing, or with Ctrl/⌘ held (the browser’s own shortcuts)', async () => {
    await open()
    const box = screen.getByRole('combobox', { name: 'Quick add' })

    await userEvent.click(box)
    await userEvent.keyboard('[[t]') // types "[t]"
    expect(box).toHaveValue('[t]')
    expect(where()).toBe('/weeks/2026-12-07')

    box.blur()
    await userEvent.keyboard('{Control>}]{/Control}{Meta>}[[{/Meta}')
    expect(where()).toBe('/weeks/2026-12-07')
  })

  it('? lists the shortcuts; Esc closes the list; nothing else fires while it’s open', async () => {
    await open()

    await userEvent.keyboard('?')
    const help = screen.getByRole('dialog', { name: 'Keyboard shortcuts' })
    expect(help).toHaveTextContent('Previous week')
    await userEvent.keyboard(']')
    expect(where()).toBe('/weeks/2026-12-07')

    await userEvent.keyboard('{Escape}')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  it('the grid is a single tab stop; arrows move between rows and open days only', async () => {
    await open()
    const tabbable = () => screen.getAllByRole('button').filter((b) => b.classList.contains('cell') && b.tabIndex === 0)
    expect(tabbable()).toHaveLength(1)
    expect(tabbable()[0]).toBe(cell(/Design, Mon 7 Dec/))

    cell(/Design, Mon 7 Dec/).focus()
    await userEvent.keyboard('{ArrowRight}')
    expect(cell(/Design, Tue 8 Dec/)).toHaveFocus()
    await userEvent.keyboard('{ArrowDown}')
    expect(cell(/Development, Tue 8 Dec/)).toHaveFocus()
    await userEvent.keyboard('{End}')
    expect(cell(/Development, Fri 11 Dec/)).toHaveFocus()
    await userEvent.keyboard('{ArrowRight}') // the weekend is closed: stays on Friday
    expect(cell(/Development, Fri 11 Dec/)).toHaveFocus()
    await userEvent.keyboard('{ArrowDown}') // last row: stays
    expect(cell(/Development, Fri 11 Dec/)).toHaveFocus()
    await userEvent.keyboard('{Home}{ArrowUp}')
    expect(cell(/Design, Mon 7 Dec/)).toHaveFocus()

    // The tab stop follows you.
    await userEvent.keyboard('{ArrowRight}{ArrowRight}')
    expect(tabbable()).toEqual([cell(/Design, Wed 9 Dec/)])
  })

  it('Enter opens the cell, shortcuts sleep while it’s open, and closing puts you back on the cell', async () => {
    await open()
    cell(/Development, Tue 8 Dec/).focus()

    await userEvent.keyboard('{Enter}')
    expect(screen.getByRole('dialog')).toHaveAccessibleName(/ACME · Development · Tue 8 Dec/)
    screen.getByRole('dialog').focus()
    await userEvent.keyboard(']')
    expect(where()).toBe('/weeks/2026-12-07')

    await userEvent.keyboard('{Escape}')
    await waitFor(() => expect(cell(/Development, Tue 8 Dec/)).toHaveFocus())
  })
})
