import { QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createQueryClient } from '../api/queryClient'
import type { TimerView } from '../api/timer'
import type { ProjectView } from '../api/types'
import { today } from '../dates'
import HeaderTimer from './HeaderTimer'
import { clock, rounded } from './timeFormat'

vi.mock('../auth/navigation', () => ({ goTo: vi.fn(), clearAuthParams: vi.fn() }))

type Handler = (body: unknown) => Response
const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status })
const problem = (status: number, code: string, detail: string) => json({ status, code, detail }, status)

const projects: ProjectView[] = [
  { id: 1, code: 'ACME', name: 'Website', client: 'Acme', billable: true, archived: false,
    tasks: [{ id: 10, name: 'Development', archived: false }, { id: 11, name: 'Design', archived: false }] },
  { id: 2, code: 'INTERNAL', name: 'Internal', client: 'Firm', billable: false, archived: false,
    tasks: [{ id: 20, name: 'Training', archived: false }] },
]

function running(minutesAgo: number, extra: Partial<TimerView> = {}): TimerView {
  return {
    projectId: 1, projectCode: 'ACME', projectName: 'Website', taskId: 10, taskName: 'Development', note: '',
    startedAt: new Date(Date.now() - minutesAgo * 60_000).toISOString(), now: new Date().toISOString(), ...extra,
  }
}

function backend(routes: Record<string, Handler>) {
  const calls: { key: string; body: unknown }[] = []
  vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init = {}) => {
    const key = `${(init.method ?? 'GET').toUpperCase()} ${String(input)}`
    const body = init.body ? JSON.parse(String(init.body)) : undefined
    calls.push({ key, body })
    const handler = routes[key]
    if (!handler) throw new Error(`unexpected ${key}`)
    return handler(body)
  })
  return calls
}

function show() {
  return render(<QueryClientProvider client={createQueryClient()}><HeaderTimer /></QueryClientProvider>)
}

describe('the header timer', () => {
  beforeEach(() => localStorage.clear())
  afterEach(() => vi.restoreAllMocks())

  it('starts on a project and task, then shows what is running', async () => {
    let timer: TimerView | null = null
    const calls = backend({
      'GET /api/timer': () => (timer ? json(timer) : new Response(null, { status: 204 })),
      'GET /api/projects': () => json(projects),
      'POST /api/timer': () => {
        timer = running(0, { note: 'standup' })
        return json(timer, 201)
      },
    })
    show()

    await userEvent.click(await screen.findByRole('button', { name: /Start timer/ }))
    const form = screen.getByRole('dialog', { name: 'Start a timer' })
    await userEvent.selectOptions(await within(form).findByLabelText('Project'), 'ACME · Website')
    expect(within(form).getByLabelText('Task')).toHaveValue('10') // the project's first task
    await userEvent.selectOptions(within(form).getByLabelText('Task'), 'Design')
    await userEvent.type(within(form).getByLabelText(/Note/), 'standup')
    await userEvent.click(within(form).getByRole('button', { name: 'Start' }))

    expect(await screen.findByRole('timer')).toHaveTextContent('0:00:0')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(calls.find((c) => c.key === 'POST /api/timer')?.body).toEqual({ projectId: 1, taskId: 11, note: 'standup' })
    expect(screen.getByRole('button', { name: 'Stop the timer and log 0:15' })).toBeInTheDocument()
  })

  it('remembers what was timed last', async () => {
    localStorage.setItem('timesheet.timer.last', JSON.stringify({ projectId: 2, taskId: 20 }))
    backend({ 'GET /api/timer': () => new Response(null, { status: 204 }), 'GET /api/projects': () => json(projects) })
    show()
    await userEvent.click(await screen.findByRole('button', { name: /Start timer/ }))
    await waitFor(() => expect(screen.getByLabelText('Project')).toHaveValue('2'))
    expect(screen.getByLabelText('Task')).toHaveValue('20')
  })

  it('picks up a timer that was already running (after a reload, or from another tab)', async () => {
    backend({ 'GET /api/timer': () => json(running(45)) })
    show()
    const timer = await screen.findByRole('timer')
    expect(timer).toHaveTextContent(/^0:45:0\d$/)
    expect(timer).toHaveAccessibleName('Timer for ACME · Development: 45 minutes')
    expect(screen.getByRole('button', { name: 'Stop the timer and log 0:45' })).toBeInTheDocument()
  })

  it("allows for this device's clock being wrong", async () => {
    // The server's clock is 10 minutes ahead of ours: the timer started 5 of its minutes ago.
    const serverNow = Date.now() + 10 * 60_000
    backend({
      'GET /api/timer': () => json(running(0, {
        startedAt: new Date(serverNow - 5 * 60_000).toISOString(), now: new Date(serverNow).toISOString(),
      })),
    })
    show()
    expect(await screen.findByRole('timer')).toHaveTextContent(/^0:05:0\d$/)
  })

  it('stops, logging the time on the day it started, and says so', async () => {
    const timer = running(50)
    const calls = backend({
      'GET /api/timer': () => json(timer),
      'POST /api/timer/stop': () => json({ id: 7, userId: 1, projectId: 1, taskId: 10, date: today(new Date(timer.startedAt)),
        minutes: 60, hours: 1, note: '', version: 0 }, 201),
    })
    show()
    await userEvent.click(await screen.findByRole('button', { name: /Stop the timer/ }))

    expect(await screen.findByRole('status')).toHaveTextContent(/^Logged 1:00 on /)
    expect(calls.find((c) => c.key === 'POST /api/timer/stop')?.body).toEqual({ date: today(new Date(timer.startedAt)) })
    expect(screen.getByRole('button', { name: /Start timer/ })).toBeInTheDocument()
  })

  it('asks how much to log when a timer was forgotten for over a day', async () => {
    const calls = backend({
      'GET /api/timer': () => json(running(30 * 60)),
      'POST /api/timer/stop': (body) => ((body as { duration?: string }).duration
        ? json({ id: 8, userId: 1, projectId: 1, taskId: 10, date: '2026-12-01', minutes: 150, hours: 2.5, note: '', version: 0 }, 201)
        : problem(409, 'timer_too_long', 'This timer has been running for over 24 hours. Say how much time to log instead.')),
    })
    show()
    await userEvent.click(await screen.findByRole('button', { name: /Stop the timer/ }))

    const form = await screen.findByRole('form', { name: 'Log a forgotten timer' })
    expect(within(form).getByRole('alert')).toHaveTextContent('over 24 hours')
    await userEvent.type(within(form).getByLabelText('Time to log'), '2:30')
    await userEvent.click(within(form).getByRole('button', { name: 'Log it' }))

    expect(await screen.findByRole('status')).toHaveTextContent('Logged 2:30')
    expect(calls.at(-1)?.body).toMatchObject({ duration: '2:30' })
  })

  it("shows the server's refusal and keeps the timer running", async () => {
    backend({
      'GET /api/timer': () => json(running(20)),
      'POST /api/timer/stop': () => problem(409, 'week_submitted', 'This week has been submitted.'),
    })
    show()
    await userEvent.click(await screen.findByRole('button', { name: /Stop the timer/ }))
    expect(await screen.findByRole('alert')).toHaveTextContent('This week has been submitted.')
    expect(screen.getByRole('timer')).toBeInTheDocument()
  })

  it('discards only after confirming', async () => {
    let timer: TimerView | null = running(10)
    const calls = backend({
      'GET /api/timer': () => (timer ? json(timer) : new Response(null, { status: 204 })),
      'DELETE /api/timer': () => {
        timer = null
        return new Response(null, { status: 204 })
      },
    })
    show()
    await userEvent.click(await screen.findByRole('button', { name: 'Discard…' }))
    await userEvent.click(screen.getByRole('button', { name: 'Keep it' }))
    expect(calls.some((c) => c.key === 'DELETE /api/timer')).toBe(false)

    await userEvent.click(screen.getByRole('button', { name: 'Discard…' }))
    await userEvent.click(screen.getByRole('button', { name: 'Discard' }))
    expect(await screen.findByRole('button', { name: /Start timer/ })).toBeInTheDocument()
  })

  describe('the s key', () => {
    it('opens the start form when no timer is running, and Esc closes it', async () => {
      backend({ 'GET /api/timer': () => new Response(null, { status: 204 }), 'GET /api/projects': () => json(projects) })
      show()
      await screen.findByRole('button', { name: /Start timer/ })
      await userEvent.keyboard('s')
      expect(screen.getByRole('dialog', { name: 'Start a timer' })).toBeInTheDocument()
      expect(screen.getByLabelText('Project')).toHaveFocus()
      await userEvent.keyboard('{Escape}')
      expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    })

    it('stops a running timer', async () => {
      const calls = backend({
        'GET /api/timer': () => json(running(5)),
        'POST /api/timer/stop': () => json({ id: 9, userId: 1, projectId: 1, taskId: 10, date: '2026-12-01', minutes: 15, hours: 0.25, note: '', version: 0 }, 201),
      })
      show()
      await screen.findByRole('timer')
      await userEvent.keyboard('s')
      await waitFor(() => expect(calls.some((c) => c.key === 'POST /api/timer/stop')).toBe(true))
    })

    it('does nothing while a panel is open or while typing', async () => {
      const calls = backend({ 'GET /api/timer': () => json(running(5)) })
      render(
        <QueryClientProvider client={createQueryClient()}>
          <HeaderTimer />
          <div role="dialog" aria-label="Entry panel"><input aria-label="Note" /></div>
        </QueryClientProvider>,
      )
      await screen.findByRole('timer')
      await userEvent.keyboard('s')
      await userEvent.type(screen.getByLabelText('Note'), 'so')
      expect(calls.some((c) => c.key === 'POST /api/timer/stop')).toBe(false)
    })
  })
})

describe('timer arithmetic', () => {
  it('rounds up to quarter hours, never to nothing', () => {
    expect(rounded(0)).toBe(15)
    expect(rounded(20)).toBe(15)
    expect(rounded(15 * 60)).toBe(15)
    expect(rounded(15 * 60 + 1)).toBe(30)
    expect(rounded(50 * 60)).toBe(60)
  })

  it('shows hours, minutes and seconds', () => {
    expect(clock(0)).toBe('0:00:00')
    expect(clock(2712)).toBe('0:45:12')
    expect(clock(3 * 3600 + 5)).toBe('3:00:05')
  })
})
