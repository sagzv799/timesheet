import { QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createQueryClient } from '../api/queryClient'
import type { ProjectView, WeekEntry, WeekView } from '../api/types'
import AppRoutes from '../AppRoutes'
import { daysOfWeek } from '../dates'

vi.mock('../auth/navigation', () => ({ goTo: vi.fn(), clearAuthParams: vi.fn() }))

const MONDAY = '2026-12-07'
const DAYS = daysOfWeek(MONDAY)

const projects: ProjectView[] = [
  { id: 1, code: 'ACME', name: 'Website', client: 'Acme', billable: true, archived: false,
    tasks: [{ id: 10, name: 'Development', archived: false }, { id: 11, name: 'Design', archived: false }] },
  { id: 2, code: 'INTERNAL', name: 'Internal', client: 'Firm', billable: false, archived: false,
    tasks: [{ id: 20, name: 'Training', archived: false }] },
]

/**
 * A small stand-in for the backend that keeps state: entries live in a list, the week is computed
 * from them, and every request is recorded. Saturday and Sunday are "submitted" (not editable).
 */
function fakeServer(initial: WeekEntry[]) {
  let entries = [...initial]
  let nextId = 100
  const requests: { method: string; url: string; body?: unknown }[] = []
  const refusals: Record<string, { status: number; code: string; detail: string }> = {}
  const extraProjects: Record<number, { code: string; task: string }> = { 9: { code: 'OLD', task: 'Support' } }

  const week = (): WeekView => {
    const rowsByKey = new Map<string, WeekView['rows'][number]>()
    for (const e of entries) {
      const key = `${e.projectId}-${e.taskId}`
      const row = rowsByKey.get(key) ?? { projectId: e.projectId, projectCode: e.projectCode, taskId: e.taskId,
        taskName: e.taskName, days: [0, 0, 0, 0, 0, 0, 0], minutes: 0, hours: 0 }
      row.days[DAYS.indexOf(e.date)] += e.minutes
      row.minutes += e.minutes
      rowsByKey.set(key, row)
    }
    return {
      weekStart: MONDAY, weekEnd: DAYS[6], person: { id: 1, name: 'Alice' }, status: 'OPEN',
      submittedAt: null, reopenedAt: null, lockedThrough: null,
      days: DAYS.map((date, i) => ({ date, minutes: entries.filter((e) => e.date === date).reduce((s, e) => s + e.minutes, 0),
        hours: 0, locked: false, editable: i < 5 })),
      rows: [...rowsByKey.values()], projects: [],
      totalMinutes: entries.reduce((s, e) => s + e.minutes, 0), totalHours: 0, entries,
    }
  }

  const named = (projectId: number, taskId: number) => {
    const p = projects.find((x) => x.id === projectId)
    return p
      ? { projectCode: p.code, taskName: p.tasks.find((t) => t.id === taskId)!.name }
      : { projectCode: extraProjects[projectId].code, taskName: extraProjects[projectId].task }
  }

  const json = (body: unknown, status = 200) => new Response(body === undefined ? null : JSON.stringify(body), { status })

  vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
    const url = String(input)
    const method = init?.method ?? 'GET'
    const body = init?.body ? JSON.parse(String(init.body)) : undefined
    requests.push({ method, url, body })
    if (refusals[method]) return json(refusals[method], refusals[method].status)
    if (url === '/api/projects') return json(projects)
    if (url.startsWith('/api/weeks/')) return json(week())
    if (method === 'POST' && url === '/api/entries') {
      const entry: WeekEntry = { id: nextId++, date: body.date, projectId: body.projectId, taskId: body.taskId,
        ...named(body.projectId, body.taskId), minutes: 90, hours: 1.5, note: body.note ?? '', version: 0 }
      entries.push(entry)
      return json(entry, 201)
    }
    const id = Number(url.match(/\/api\/entries\/(\d+)/)?.[1])
    if (method === 'PUT') {
      entries = entries.map((e) => (e.id === id ? { ...e, ...named(body.projectId, body.taskId), ...body,
        minutes: 120, version: e.version + 1 } : e))
      return json(entries.find((e) => e.id === id))
    }
    if (method === 'DELETE') {
      entries = entries.filter((e) => e.id !== id)
      return json(undefined, 204)
    }
    throw new Error(`unexpected ${method} ${url}`)
  })

  return {
    requests,
    writes: () => requests.filter((r) => r.method !== 'GET'),
    refuse: (method: string, code: string, detail: string, status = 409) => { refusals[method] = { status, code, detail } },
  }
}

const entry = (over: Partial<WeekEntry>): WeekEntry => ({
  id: 1, date: DAYS[0], projectId: 1, projectCode: 'ACME', taskId: 10, taskName: 'Development',
  minutes: 240, hours: 4, note: 'kickoff', version: 3, ...over,
})

function open() {
  render(
    <QueryClientProvider client={createQueryClient()}>
      <MemoryRouter initialEntries={[`/weeks/${MONDAY}`]}>
        <AppRoutes />
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

const panel = () => screen.getByRole('dialog')

describe('editing time from the grid', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date(2026, 11, 9, 10, 0)) // Wednesday
  })
  afterEach(() => {
    vi.useRealTimers()
  })

  it('a cell on an open day opens its entries; a submitted day is not clickable', async () => {
    fakeServer([entry({}), entry({ id: 2, minutes: 60, note: 'review', version: 0 }), entry({ id: 3, date: DAYS[5], minutes: 30 })])
    open()

    await userEvent.click(await screen.findByRole('button', { name: 'ACME Development, Mon 7 Dec: 5:00' }))

    expect(within(panel()).getByRole('heading', { name: /ACME · Development · Mon 7 Dec/ })).toBeInTheDocument()
    const lines = within(within(panel()).getByRole('list', { name: 'Entries' })).getAllByRole('listitem')
    expect(lines.map((l) => l.textContent)).toEqual([
      expect.stringContaining('4:00kickoff'), expect.stringContaining('1:00review'),
    ])
    expect(screen.queryByRole('button', { name: /Sat 12 Dec/ })).not.toBeInTheDocument()
  })

  it('editing sends the entry’s version, and the panel closes when the server accepts it', async () => {
    const server = fakeServer([entry({})])
    open()
    await userEvent.click(await screen.findByRole('button', { name: /ACME Development, Mon 7 Dec/ }))

    await userEvent.click(within(panel()).getByRole('button', { name: 'Edit 4:00 entry' }))
    const time = within(panel()).getByLabelText('Time')
    expect(time).toHaveValue('4:00')
    await userEvent.clear(time)
    await userEvent.type(time, '2h')
    await userEvent.click(within(panel()).getByRole('button', { name: 'Save' }))

    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(server.writes()).toEqual([{ method: 'PUT', url: '/api/entries/1',
      body: { projectId: 1, taskId: 10, date: DAYS[0], duration: '2h', note: 'kickoff', version: 3 } }])
    expect(await screen.findByRole('button', { name: /ACME Development, Mon 7 Dec: 2:00/ })).toBeInTheDocument()
  })

  it('adding more to a cell starts with that project, task and day', async () => {
    const server = fakeServer([entry({})])
    open()
    await userEvent.click(await screen.findByRole('button', { name: /ACME Development, Mon 7 Dec/ }))

    const add = within(panel()).getByRole('form', { name: 'Add time' })
    await userEvent.type(within(add).getByLabelText('Time'), '1:30')
    await userEvent.type(within(add).getByLabelText('Note'), 'standup')
    await userEvent.click(within(add).getByRole('button', { name: 'Add' }))

    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(server.writes()).toEqual([{ method: 'POST', url: '/api/entries',
      body: { projectId: 1, taskId: 10, date: DAYS[0], duration: '1:30', note: 'standup' } }])
  })

  it('"Add time" starts blank on today; picking a project picks its first task; only open days are offered', async () => {
    const server = fakeServer([])
    open()
    await userEvent.click(await screen.findByRole('button', { name: 'Add time' }))

    const form = within(panel()).getByRole('form', { name: 'Add time' })
    const day = within(form).getByLabelText('Day')
    expect(day).toHaveDisplayValue('Wed 9 Dec')
    expect(within(day).getAllByRole('option').map((o) => o.textContent))
      .toEqual(['Mon 7 Dec', 'Tue 8 Dec', 'Wed 9 Dec', 'Thu 10 Dec', 'Fri 11 Dec'])
    await waitFor(() => expect(within(form).getAllByRole('option', { name: /INTERNAL/ })).toHaveLength(1))

    await userEvent.selectOptions(within(form).getByLabelText('Project'), 'INTERNAL · Internal')
    expect(within(form).getByLabelText('Task')).toHaveDisplayValue('Training')
    await userEvent.type(within(form).getByLabelText('Time'), '.75')
    await userEvent.click(within(form).getByRole('button', { name: 'Add' }))

    await waitFor(() => expect(server.writes()).toEqual([{ method: 'POST', url: '/api/entries',
      body: { projectId: 2, taskId: 20, date: DAYS[2], duration: '.75', note: '' } }]))
  })

  it('delete asks once more, then sends the version', async () => {
    const server = fakeServer([entry({})])
    open()
    await userEvent.click(await screen.findByRole('button', { name: /ACME Development, Mon 7 Dec/ }))

    await userEvent.click(within(panel()).getByRole('button', { name: 'Delete 4:00 entry' }))
    expect(server.writes()).toEqual([])
    await userEvent.click(within(panel()).getByRole('button', { name: 'Confirm delete' }))

    await waitFor(() => expect(server.writes()).toEqual([{ method: 'DELETE', url: '/api/entries/1?version=3', body: undefined }]))
  })

  it('a refusal is shown in the server’s words and the panel stays open', async () => {
    const server = fakeServer([entry({})])
    server.refuse('POST', 'invalid_duration', "Couldn't read \"lots\". Try 1.5, 1:30 or 90m", 400)
    open()
    await userEvent.click(await screen.findByRole('button', { name: 'Add time' }))

    const form = within(panel()).getByRole('form', { name: 'Add time' })
    await waitFor(() => expect(within(form).getAllByRole('option', { name: /ACME/ })).toHaveLength(1))
    await userEvent.selectOptions(within(form).getByLabelText('Project'), 'ACME · Website')
    await userEvent.type(within(form).getByLabelText('Time'), 'lots')
    await userEvent.click(within(form).getByRole('button', { name: 'Add' }))

    expect(await within(panel()).findByRole('alert')).toHaveTextContent('Try 1.5, 1:30 or 90m')
    expect(screen.getByRole('dialog')).toBeInTheDocument()
  })

  it('a stale save says someone else changed it', async () => {
    const server = fakeServer([entry({})])
    server.refuse('PUT', 'stale', 'Someone else changed this since you loaded it.')
    open()
    await userEvent.click(await screen.findByRole('button', { name: /ACME Development, Mon 7 Dec/ }))
    await userEvent.click(within(panel()).getByRole('button', { name: 'Edit 4:00 entry' }))
    await userEvent.click(within(panel()).getByRole('button', { name: 'Save' }))

    expect(await within(panel()).findByRole('alert')).toHaveTextContent('Someone else changed this since you opened it')
  })

  it('an entry on a project archived since can still be edited, and says so', async () => {
    fakeServer([entry({ projectId: 9, projectCode: 'OLD', taskId: 90, taskName: 'Support' })])
    open()
    await userEvent.click(await screen.findByRole('button', { name: /OLD Support, Mon 7 Dec/ }))
    await userEvent.click(within(panel()).getByRole('button', { name: 'Edit 4:00 entry' }))

    await waitFor(() => expect(within(panel()).getByLabelText('Project')).toHaveDisplayValue(/OLD · .*\(archived\)/))
    expect(within(panel()).getByLabelText('Task')).toHaveDisplayValue('Support (archived)')
  })

  it('Esc and ✕ close the panel', async () => {
    fakeServer([entry({})])
    open()
    await userEvent.click(await screen.findByRole('button', { name: 'Add time' }))
    await userEvent.keyboard('{Escape}')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'Add time' }))
    await userEvent.click(within(panel()).getByRole('button', { name: 'Close' }))
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })
})
