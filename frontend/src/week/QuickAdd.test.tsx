import { QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createQueryClient } from '../api/queryClient'
import type { ProjectView, WeekView } from '../api/types'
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

const week: WeekView = {
  weekStart: MONDAY, weekEnd: DAYS[6], person: { id: 1, name: 'Alice' }, status: 'OPEN',
  submittedAt: null, reopenedAt: null, lockedThrough: null,
  days: DAYS.map((date, i) => ({ date, minutes: 0, hours: 0, locked: false, editable: i < 5 })),
  rows: [], projects: [], totalMinutes: 0, totalHours: 0, entries: [],
}

function server(post: (body: Record<string, unknown>) => Response) {
  const posts: unknown[] = []
  vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
    const url = String(input)
    if (url === '/api/projects') return new Response(JSON.stringify(projects))
    if (url.startsWith('/api/weeks/')) return new Response(JSON.stringify(week))
    if (url === '/api/entries' && init?.method === 'POST') {
      const body = JSON.parse(String(init.body))
      posts.push(body)
      return post(body)
    }
    throw new Error(`unexpected ${url}`)
  })
  return posts
}

const accept = (body: Record<string, unknown>) =>
  new Response(JSON.stringify({ id: 1, userId: 1, ...body, minutes: 90, hours: 1.5, version: 0 }), { status: 201 })

async function openQuickAdd() {
  render(
    <QueryClientProvider client={createQueryClient()}>
      <MemoryRouter initialEntries={[`/weeks/${MONDAY}`]}>
        <AppRoutes />
      </MemoryRouter>
    </QueryClientProvider>,
  )
  const box = await screen.findByRole('combobox', { name: 'Quick add' })
  // wait for the projects to arrive, or suggestions and parsing have nothing to work with
  await userEvent.type(box, 'a')
  await screen.findByRole('listbox')
  await userEvent.clear(box)
  return box
}

describe('quick add', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date(2026, 11, 9, 10, 0)) // Wednesday
  })
  afterEach(() => {
    vi.useRealTimers()
  })

  it('previews exactly what Enter will log, then logs it, clears, and keeps focus for the next one', async () => {
    const posts = server(accept)
    const box = await openQuickAdd()

    await userEvent.type(box, 'acme/dev 1.5 fixed login bug')
    expect(screen.getByText(/Enter logs/)).toHaveTextContent('Enter logs 1.5 on Wed 9 Dec to ACME · Development · “fixed login bug”')

    await userEvent.keyboard('{Enter}')

    await waitFor(() => expect(posts).toEqual([
      { date: '2026-12-09', projectId: 1, taskId: 10, duration: '1.5', note: 'fixed login bug' },
    ]))
    expect(await screen.findByRole('status', { name: '' })).toHaveTextContent('Logged 1:30 on Wed 9 Dec to ACME · Development.')
    expect(box).toHaveValue('')
    expect(box).toHaveFocus()
    // jsdom keeps focus on a disabled field where real browsers don't, so check the box is never disabled.
    expect(box).not.toBeDisabled()
  })

  it('while saving, the box is read-only but never disabled, so a real browser keeps the focus', async () => {
    let finish: (r: Response) => void = () => {}
    const held = new Promise<Response>((resolve) => { finish = resolve })
    server(() => new Response()) // replaced below for the POST
    const fetchSpy = vi.mocked(globalThis.fetch)
    const answer = fetchSpy.getMockImplementation()!
    fetchSpy.mockImplementation(async (input, init) =>
      init?.method === 'POST' ? held : answer(input, init))
    const box = await openQuickAdd()

    await userEvent.type(box, 'acme/dev 1{Enter}')

    await waitFor(() => expect(box).toHaveAttribute('readonly'))
    expect(box).not.toBeDisabled()
    expect(box).toHaveFocus()
    finish(accept({ date: '2026-12-09', projectId: 1, taskId: 10, duration: '1', note: '' }))
    await waitFor(() => expect(box).not.toHaveAttribute('readonly'))
    expect(box).toHaveFocus()
  })

  it('Tab completes the project, then the task; arrows choose between suggestions', async () => {
    server(accept)
    const box = await openQuickAdd()

    await userEvent.type(box, 'ac')
    expect(within(screen.getByRole('listbox')).getAllByRole('option').map((o) => o.textContent))
      .toEqual(['acme/ ACME · Website'])
    await userEvent.keyboard('{Tab}')
    expect(box).toHaveValue('acme/')
    expect(box).toHaveFocus()

    const options = within(screen.getByRole('listbox')).getAllByRole('option')
    expect(options.map((o) => o.textContent?.split(' ')[0])).toEqual(['acme/development', 'acme/design'])
    expect(options[0]).toHaveAttribute('aria-selected', 'true')
    await userEvent.keyboard('{ArrowDown}')
    expect(within(screen.getByRole('listbox')).getAllByRole('option')[1]).toHaveAttribute('aria-selected', 'true')
    await userEvent.keyboard('{Tab}')
    expect(box).toHaveValue('acme/design ')
  })

  it('a leading day goes to that day of the week on screen', async () => {
    const posts = server(accept)
    const box = await openQuickAdd()

    await userEvent.type(box, 'mon internal 45m{Enter}')

    await waitFor(() => expect(posts).toEqual([
      { date: '2026-12-07', projectId: 2, taskId: 20, duration: '45m', note: '' },
    ]))
  })

  it('a line it can’t read is explained, not sent', async () => {
    const posts = server(accept)
    const box = await openQuickAdd()

    await userEvent.type(box, 'acme/d 2')
    expect(screen.getByText('"d" could be Development or Design. Type a bit more.')).toBeInTheDocument()
    await userEvent.keyboard('{Enter}')

    expect(await screen.findByRole('alert')).toHaveTextContent('"d" could be Development or Design')
    expect(posts).toEqual([])
    expect(box).toHaveValue('acme/d 2') // nothing lost
  })

  it('a refusal from the server is shown and the text kept, to fix and retry', async () => {
    server(() => new Response(JSON.stringify({ status: 409, code: 'day_over_24h',
      detail: 'That would put 2026-12-09 over 24 hours (20:00 already logged).' }), { status: 409 }))
    const box = await openQuickAdd()

    await userEvent.type(box, 'acme/dev 8{Enter}')

    expect(await screen.findByRole('alert')).toHaveTextContent('over 24 hours (20:00 already logged)')
    expect(box).toHaveValue('acme/dev 8')
  })

  it('Esc closes the suggestions without clearing the line', async () => {
    server(accept)
    const box = await openQuickAdd()

    await userEvent.type(box, 'ac')
    await userEvent.keyboard('{Escape}')

    expect(screen.queryByRole('listbox')).not.toBeInTheDocument()
    expect(box).toHaveValue('ac')
    expect(box).toHaveAttribute('aria-expanded', 'false')
  })
})
