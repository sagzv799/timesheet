import { QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { MemoryRouter, useLocation } from 'react-router'
import type { Lock, Overview, Person } from '../api/admin'
import { createQueryClient } from '../api/queryClient'
import type { ProjectView, WeekView } from '../api/types'
import type { Me } from '../auth/session'
import AppRoutes from '../AppRoutes'
import { daysOfWeek } from '../dates'

vi.mock('../auth/navigation', () => ({ goTo: vi.fn(), clearAuthParams: vi.fn() }))

const dana: Me = { id: 3, name: 'Dana Reyes', email: 'dana@firm.test', role: 'ADMIN', admin: true }
const alice: Me = { id: 1, name: 'Alice Martin', email: 'alice@firm.test', role: 'MEMBER', admin: false }

type Handler = (init: RequestInit, url: URL) => Response | Promise<Response>
const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status })
const problem = (status: number, code: string, detail: string) => json({ status, code, detail }, status)

/** A fake backend: "METHOD /path" (no query) → handler. Records every call. */
function backend(routes: Record<string, Handler>) {
  const calls: { method: string; url: string; body: unknown }[] = []
  vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init = {}) => {
    const url = new URL(String(input), 'http://app.test')
    const method = (init.method ?? 'GET').toUpperCase()
    calls.push({ method, url: url.pathname + url.search, body: init.body ? JSON.parse(String(init.body)) : undefined })
    const handler = routes[`${method} ${url.pathname}`]
    if (!handler) throw new Error(`unexpected ${method} ${url.pathname}`)
    return handler(init, url)
  })
  return calls
}

function Where() {
  const location = useLocation()
  return <span data-testid="where">{location.pathname + location.search}</span>
}

function open(path: string, me: Me = dana) {
  return render(
    <QueryClientProvider client={createQueryClient()}>
      <MemoryRouter initialEntries={[path]}>
        <AppRoutes me={me} />
        <Where />
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

const where = () => screen.getByTestId('where').textContent

function overview(): Overview {
  const weeks = ['2026-11-30', '2026-12-07']
  return {
    from: '2026-12-01', to: '2026-12-31', weeks,
    people: [
      { userId: 1, name: 'Alice Martin', email: 'alice@firm.test', active: true, totalMinutes: 900, totalHours: 15, overdueWeeks: 0,
        weeks: [
          { weekStart: weeks[0], status: 'SUBMITTED', submittedAt: '2026-12-04T17:00:00Z', minutes: 480, hours: 8, overdue: false },
          { weekStart: weeks[1], status: 'OPEN', submittedAt: null, minutes: 420, hours: 7, overdue: false },
        ] },
      { userId: 2, name: 'Bob Okafor', email: 'bob@firm.test', active: true, totalMinutes: 90, totalHours: 1.5, overdueWeeks: 1,
        weeks: [
          { weekStart: weeks[0], status: 'OPEN', submittedAt: null, minutes: 90, hours: 1.5, overdue: true },
          { weekStart: weeks[1], status: 'OPEN', submittedAt: null, minutes: 0, hours: 0, overdue: false },
        ] },
    ],
    weekTotals: [570, 420], totalMinutes: 990, totalHours: 16.5,
  }
}

describe('the admin area', () => {
  beforeEach(() => {
    // Wednesday 9 December 2026.
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date(2026, 11, 9, 10, 0))
  })
  afterEach(() => {
    vi.useRealTimers()
    vi.restoreAllMocks()
  })

  it('is not there for members: they go home', async () => {
    backend({ 'GET /api/weeks/2026-12-07': () => json({}) })
    open('/admin/people', alice)
    await waitFor(() => expect(where()).toBe('/weeks/2026-12-07'))
  })

  describe('overview', () => {
    it('shows this month by default: people by weeks, totals, and who is missing a timesheet', async () => {
      const calls = backend({ 'GET /api/admin/overview': () => json(overview()) })
      open('/admin')

      const table = await screen.findByRole('table')
      expect(calls[0].url).toBe('/api/admin/overview?from=2026-12-01&to=2026-12-31')
      expect(screen.getByRole('heading', { level: 1 })).toHaveTextContent('December 2026')
      expect(within(table).getAllByRole('columnheader').map((h) => h.textContent))
        .toEqual(['Person', 'w/c Mon 30 Nov', 'w/c Mon 7 Dec', 'Total'])

      const bob = within(table).getByRole('row', { name: /Bob Okafor/ })
      expect(within(bob).getByRole('link', { name: /week of Mon 30 Nov: 1h 30m, Missing/ })).toBeInTheDocument()
      expect(screen.getByText('1 missing timesheet')).toBeInTheDocument()
      expect(screen.getByText('16h 30m logged')).toBeInTheDocument()
      const totals = within(table).getByRole('row', { name: /^Total/ })
      expect(within(totals).getAllByRole('cell').map((c) => c.textContent)).toEqual(['9h 30m', '7h', '16h 30m'])

      expect(screen.getByRole('link', { name: 'Export CSV' }))
        .toHaveAttribute('href', '/api/admin/export.csv?from=2026-12-01&to=2026-12-31')
    })

    it('switches period, keeping it in the address', async () => {
      const calls = backend({ 'GET /api/admin/overview': () => json(overview()) })
      open('/admin')
      await screen.findByRole('table')

      await userEvent.click(screen.getByRole('button', { name: 'Last month' }))
      await waitFor(() => expect(where()).toBe('/admin?from=2026-11-01&to=2026-11-30'))
      await waitFor(() => expect(calls.at(-1)?.url).toBe('/api/admin/overview?from=2026-11-01&to=2026-11-30'))
      expect(screen.getByRole('heading', { level: 1 })).toHaveTextContent('November 2026')
      expect(screen.getByRole('button', { name: 'Last month' })).toHaveAttribute('aria-pressed', 'true')
    })

    it('opens a custom period from the address', async () => {
      const calls = backend({ 'GET /api/admin/overview': () => json(overview()) })
      open('/admin?from=2026-10-05&to=2026-11-15')
      await screen.findByRole('table')
      expect(calls[0].url).toBe('/api/admin/overview?from=2026-10-05&to=2026-11-15')
      expect(screen.getByRole('heading', { level: 1 })).toHaveTextContent('Mon 5 Oct – Sun 15 Nov')
    })

    it("explains the server's refusal of a period", async () => {
      backend({ 'GET /api/admin/overview': () => problem(400, 'period_too_long', 'Pick at most 27 weeks.') })
      open('/admin?from=2026-01-01&to=2026-12-31')
      expect(await screen.findByRole('alert')).toHaveTextContent('Pick at most 27 weeks.')
    })

    it("a cell opens that person's week", async () => {
      backend({ 'GET /api/admin/overview': () => json(overview()), 'GET /api/weeks/2026-11-30': () => json(submittedWeek()) })
      open('/admin')
      await userEvent.click(await screen.findByRole('link', { name: /Bob Okafor, week of Mon 30 Nov/ }))
      expect(where()).toBe('/admin/people/2/weeks/2026-11-30')
    })
  })

  describe("someone's week", () => {
    it('is read-only, and a submitted week can be reopened with a reason', async () => {
      let week = submittedWeek()
      const calls = backend({
        'GET /api/weeks/2026-11-30': () => json(week),
        'POST /api/admin/weeks/2026-11-30/reopen': () => {
          week = { ...week, status: 'OPEN', reopenedAt: '2026-12-09T10:00:00Z' }
          return json(week)
        },
      })
      open('/admin/people/2/weeks/2026-11-30')

      expect(await screen.findByRole('heading', { level: 1, name: /Bob Okafor/ })).toHaveTextContent('Bob Okafor · 30 Nov – 6 Dec 2026')
      expect(calls[0].url).toBe('/api/weeks/2026-11-30?userId=2')
      expect(within(screen.getByRole('table')).queryAllByRole('button')).toHaveLength(0)

      const reopen = screen.getByRole('button', { name: 'Reopen week' })
      expect(reopen).toBeDisabled()
      await userEvent.type(screen.getByLabelText('Reason'), 'Wrong project on Tuesday')
      await userEvent.click(reopen)

      await waitFor(() => expect(screen.queryByRole('button', { name: 'Reopen week' })).not.toBeInTheDocument())
      const post = calls.find((c) => c.method === 'POST')
      expect(post?.url).toBe('/api/admin/weeks/2026-11-30/reopen?userId=2')
      expect(post?.body).toEqual({ reason: 'Wrong project on Tuesday' })
      expect(screen.getByText('Open')).toBeInTheDocument()
    })

    it('goes to the Monday when given another day', async () => {
      backend({ 'GET /api/weeks/2026-11-30': () => json(submittedWeek()) })
      open('/admin/people/2/weeks/2026-12-02')
      await waitFor(() => expect(where()).toBe('/admin/people/2/weeks/2026-11-30'))
    })
  })

  describe('people', () => {
    const people: Person[] = [
      { id: 1, name: 'Alice Martin', email: 'alice@firm.test', role: 'MEMBER', active: true, createdAt: '2026-11-01T09:00:00Z' },
      { id: 3, name: 'Dana Reyes', email: 'dana@firm.test', role: 'ADMIN', active: true, createdAt: '2026-11-01T09:00:00Z' },
    ]

    it('changes a role after confirming, and never offers to change yourself', async () => {
      const calls = backend({
        'GET /api/admin/people': () => json(people),
        'PUT /api/admin/people/1/role': () => json({ ...people[0], role: 'ADMIN' }),
      })
      open('/admin/people')

      const danaRow = await screen.findByRole('row', { name: /Dana Reyes/ })
      expect(within(danaRow).queryByRole('button')).not.toBeInTheDocument()
      expect(danaRow).toHaveTextContent('(you)')

      const aliceRow = screen.getByRole('row', { name: /Alice Martin/ })
      await userEvent.click(within(aliceRow).getByRole('button', { name: 'Make admin' }))
      expect(screen.getByRole('alertdialog')).toHaveTextContent("Make Alice Martin an admin? They'll see everyone's time")
      expect(calls.filter((c) => c.method !== 'GET')).toHaveLength(0)

      await userEvent.click(screen.getByRole('button', { name: 'Confirm' }))
      await waitFor(() => expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument())
      expect(calls.find((c) => c.method === 'PUT')).toMatchObject({ url: '/api/admin/people/1/role', body: { role: 'ADMIN' } })
    })

    it('deactivates, or cancels without doing anything', async () => {
      const calls = backend({
        'GET /api/admin/people': () => json(people),
        'POST /api/admin/people/1/deactivate': () => json({ ...people[0], active: false }),
      })
      open('/admin/people')
      const aliceRow = await screen.findByRole('row', { name: /Alice Martin/ })

      await userEvent.click(within(aliceRow).getByRole('button', { name: 'Deactivate' }))
      await userEvent.click(screen.getByRole('button', { name: 'Cancel' }))
      expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument()

      await userEvent.click(within(aliceRow).getByRole('button', { name: 'Deactivate' }))
      expect(screen.getByRole('alertdialog')).toHaveTextContent("They'll be signed out now.")
      await userEvent.click(screen.getByRole('button', { name: 'Confirm' }))
      await waitFor(() => expect(calls.some((c) => c.method === 'POST' && c.url === '/api/admin/people/1/deactivate')).toBe(true))
    })

    it("shows the server's refusal", async () => {
      backend({
        'GET /api/admin/people': () => json(people),
        'POST /api/admin/people/1/deactivate': () => problem(409, 'cannot_change_yourself', "You can't change your own role."),
      })
      open('/admin/people')
      await userEvent.click(within(await screen.findByRole('row', { name: /Alice Martin/ })).getByRole('button', { name: 'Deactivate' }))
      await userEvent.click(screen.getByRole('button', { name: 'Confirm' }))
      expect(await screen.findByRole('alert')).toHaveTextContent("You can't change your own role.")
    })
  })

  describe('close books', () => {
    it('shows who closed the books and when, and moves the date with a reason', async () => {
      let lock: Lock = { lockedThrough: '2026-10-31', lockedBy: 'Dana Reyes', lockedAt: '2026-11-03T09:30:00Z' }
      const calls = backend({
        'GET /api/admin/lock': () => json(lock),
        'PUT /api/admin/lock': (init) => {
          lock = { ...lock, lockedThrough: JSON.parse(String(init.body)).lockedThrough }
          return json(lock)
        },
      })
      open('/admin/lock')

      expect(await screen.findByText(/Books closed through/)).toHaveTextContent('Sat 31 Oct 2026')
      expect(screen.getByText(/Set by Dana Reyes/)).toBeInTheDocument()

      const date = screen.getByLabelText('Closed through')
      expect(date).toHaveValue('2026-11-30') // the end of last month
      expect(date).toHaveAttribute('max', '2026-12-09') // not the future
      await userEvent.type(screen.getByLabelText(/Reason/), 'November invoiced')
      await userEvent.click(screen.getByRole('button', { name: 'Close through Mon 30 Nov' }))

      await waitFor(() => expect(screen.getByText(/Books closed through/)).toHaveTextContent('Mon 30 Nov 2026'))
      expect(calls.find((c) => c.method === 'PUT')?.body).toEqual({ lockedThrough: '2026-11-30', reason: 'November invoiced' })
    })

    it('clears the lock only after confirming', async () => {
      let lock: Lock = { lockedThrough: '2026-10-31', lockedBy: 'Dana Reyes', lockedAt: '2026-11-03T09:30:00Z' }
      const calls = backend({
        'GET /api/admin/lock': () => json(lock),
        'DELETE /api/admin/lock': () => {
          lock = { lockedThrough: null, lockedBy: null, lockedAt: null }
          return new Response(null, { status: 204 })
        },
      })
      open('/admin/lock')

      await userEvent.click(await screen.findByRole('button', { name: 'Clear lock date' }))
      expect(calls.some((c) => c.method === 'DELETE')).toBe(false)
      await userEvent.click(screen.getByRole('button', { name: 'Yes, clear it' }))

      expect(await screen.findByText(/No period is closed/)).toBeInTheDocument()
    })

    it("explains a refused date", async () => {
      backend({
        'GET /api/admin/lock': () => json({ lockedThrough: null, lockedBy: null, lockedAt: null }),
        'PUT /api/admin/lock': () => problem(400, 'lock_in_future', 'Books can only be closed up to today.'),
      })
      open('/admin/lock')
      await userEvent.click(await screen.findByRole('button', { name: /Close through/ }))
      expect(await screen.findByRole('alert')).toHaveTextContent('Books can only be closed up to today.')
    })
  })

  describe('projects', () => {
    function projects(): ProjectView[] {
      return [
        { id: 1, code: 'ACME', name: 'Website', client: 'Acme', billable: true, archived: false,
          tasks: [{ id: 10, name: 'Development', archived: false }, { id: 11, name: 'Old', archived: true }] },
        { id: 2, code: 'GONE', name: 'Finished', client: 'Old client', billable: true, archived: true, tasks: [] },
      ]
    }

    it('lists projects with their tasks, archived ones on request', async () => {
      backend({ 'GET /api/admin/projects': () => json(projects()) })
      open('/admin/projects')

      const acme = await screen.findByRole('article', { name: /ACME/ })
      expect(within(acme).getByText('Acme · Billable')).toBeInTheDocument()
      expect(within(acme).getByRole('list', { name: 'ACME tasks' })).toHaveTextContent('Old (archived)')
      expect(screen.queryByRole('article', { name: /GONE/ })).not.toBeInTheDocument()

      await userEvent.click(screen.getByLabelText('Show archived (1)'))
      expect(screen.getByRole('article', { name: /GONE/ })).toHaveTextContent('Archived')
    })

    it('creates a project, upper-casing its code', async () => {
      const calls = backend({
        'GET /api/admin/projects': () => json(projects()),
        'POST /api/admin/projects': () => json({ id: 5, code: 'NEW', name: 'New thing', client: 'Firm', billable: false, archived: false, tasks: [] }, 201),
      })
      open('/admin/projects')
      await userEvent.click(await screen.findByRole('button', { name: 'New project' }))
      const form = screen.getByRole('form', { name: 'New project' })
      await userEvent.type(within(form).getByLabelText('Code'), 'new')
      await userEvent.type(within(form).getByLabelText('Name'), 'New thing')
      await userEvent.type(within(form).getByLabelText('Client'), 'Firm')
      await userEvent.click(within(form).getByLabelText('Billable'))
      await userEvent.click(within(form).getByRole('button', { name: 'Create project' }))

      await waitFor(() => expect(screen.queryByRole('form', { name: 'New project' })).not.toBeInTheDocument())
      expect(calls.find((c) => c.method === 'POST')?.body).toEqual({ code: 'NEW', name: 'New thing', client: 'Firm', billable: false })
    })

    it('explains each field of a new project, and keeps the hints when editing', async () => {
      backend({ 'GET /api/admin/projects': () => json(projects()) })
      open('/admin/projects')
      await userEvent.click(await screen.findByRole('button', { name: 'New project' }))
      const form = screen.getByRole('form', { name: 'New project' })

      expect(within(form).getByLabelText('Code')).toHaveAccessibleDescription(/type when logging time/)
      expect(within(form).getByLabelText('Code')).toHaveAccessibleDescription(/can't be changed later/)
      expect(within(form).getByLabelText('Name')).toHaveAccessibleDescription(/What the work is/)
      expect(within(form).getByLabelText('Client')).toHaveAccessibleDescription(/Who the work is for/)
      expect(within(form).getByLabelText('Billable')).toHaveAccessibleDescription(/isn't charged for/)

      await userEvent.click(within(form).getByRole('button', { name: 'Cancel' }))
      const acme = screen.getByRole('article', { name: /ACME/ })
      await userEvent.click(within(acme).getByRole('button', { name: 'Edit' }))
      expect(within(acme).getByLabelText('Client')).toHaveAccessibleDescription(/Who the work is for/)
    })

    it('shows why a project was refused and keeps what was typed', async () => {
      backend({
        'GET /api/admin/projects': () => json(projects()),
        'POST /api/admin/projects': () => problem(409, 'duplicate_code', 'There is already a project with code ACME.'),
      })
      open('/admin/projects')
      await userEvent.click(await screen.findByRole('button', { name: 'New project' }))
      const form = screen.getByRole('form', { name: 'New project' })
      await userEvent.type(within(form).getByLabelText('Code'), 'acme')
      await userEvent.type(within(form).getByLabelText('Name'), 'Again')
      await userEvent.type(within(form).getByLabelText('Client'), 'Acme')
      await userEvent.click(within(form).getByRole('button', { name: 'Create project' }))

      expect(await within(form).findByRole('alert')).toHaveTextContent('already a project with code ACME')
      expect(within(form).getByLabelText('Code')).toHaveValue('ACME')
    })

    it('edits and archives a project', async () => {
      const calls = backend({
        'GET /api/admin/projects': () => json(projects()),
        'PUT /api/admin/projects/1': (init) => json({ ...projects()[0], ...JSON.parse(String(init.body)) }),
        'POST /api/admin/projects/1/archive': () => json({ ...projects()[0], archived: true }),
      })
      open('/admin/projects')
      const acme = await screen.findByRole('article', { name: /ACME/ })
      await userEvent.click(within(acme).getByRole('button', { name: 'Edit' }))
      const name = within(acme).getByLabelText('Name')
      await userEvent.clear(name)
      await userEvent.type(name, 'Website, phase 2')
      await userEvent.click(within(acme).getByRole('button', { name: 'Save' }))
      await waitFor(() => expect(within(acme).queryByRole('button', { name: 'Save' })).not.toBeInTheDocument())
      expect(calls.find((c) => c.method === 'PUT')?.body).toEqual({ name: 'Website, phase 2', client: 'Acme', billable: true })

      await userEvent.click(within(acme).getByRole('button', { name: 'Archive' }))
      await waitFor(() => expect(calls.some((c) => c.url === '/api/admin/projects/1/archive')).toBe(true))
    })

    it('adds, renames and archives tasks', async () => {
      const calls = backend({
        'GET /api/admin/projects': () => json(projects()),
        'POST /api/admin/projects/1/tasks': () => json({ id: 12, name: 'Testing', archived: false }, 201),
        'PUT /api/admin/tasks/10': () => json({ id: 10, name: 'Build', archived: false }),
        'POST /api/admin/tasks/11/unarchive': () => json({ id: 11, name: 'Old', archived: false }),
      })
      open('/admin/projects')
      const acme = await screen.findByRole('article', { name: /ACME/ })

      await userEvent.type(within(acme).getByLabelText('New ACME task'), 'Testing{Enter}')
      await waitFor(() => expect(within(acme).getByLabelText('New ACME task')).toHaveValue(''))
      expect(calls.find((c) => c.url === '/api/admin/projects/1/tasks')?.body).toEqual({ name: 'Testing' })

      await userEvent.click(within(acme).getByRole('button', { name: 'Rename Development' }))
      const input = within(acme).getByLabelText('Task name')
      await userEvent.clear(input)
      await userEvent.type(input, 'Build{Enter}')
      await waitFor(() => expect(calls.find((c) => c.url === '/api/admin/tasks/10')?.body).toEqual({ name: 'Build' }))

      await userEvent.click(within(acme).getByRole('button', { name: 'Unarchive Old' }))
      await waitFor(() => expect(calls.some((c) => c.url === '/api/admin/tasks/11/unarchive')).toBe(true))
    })
  })
})

function submittedWeek(): WeekView {
  const dates = daysOfWeek('2026-11-30')
  return {
    weekStart: dates[0], weekEnd: dates[6], person: { id: 2, name: 'Bob Okafor' }, status: 'SUBMITTED',
    submittedAt: '2026-12-04T17:00:00Z', reopenedAt: null, lockedThrough: null,
    days: dates.map((date, i) => ({ date, minutes: i === 1 ? 90 : 0, hours: i === 1 ? 1.5 : 0, locked: false, editable: false })),
    rows: [{ projectId: 1, projectCode: 'ACME', taskId: 10, taskName: 'Development', days: [0, 90, 0, 0, 0, 0, 0], minutes: 90, hours: 1.5 }],
    projects: [{ projectId: 1, code: 'ACME', name: 'Website', billable: true, minutes: 90, hours: 1.5 }],
    totalMinutes: 90, totalHours: 1.5,
    entries: [{ id: 7, date: dates[1], projectId: 1, projectCode: 'ACME', taskId: 10, taskName: 'Development', minutes: 90, hours: 1.5, note: 'Fixes', version: 0 }],
  }
}
