import { QueryClientProvider } from '@tanstack/react-query'
import { render as rtlRender, screen, waitFor } from '@testing-library/react'
import type { ReactElement } from 'react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import App from './App'
import { createQueryClient } from './api/queryClient'
import { goTo } from './auth/navigation'

vi.mock('./auth/navigation', () => ({
  goTo: vi.fn(),
  clearAuthParams: vi.fn(),
}))

const alice = { id: 1, name: 'Alice Martin', email: 'alice@firm.test', role: 'MEMBER', admin: false }
const dana = { id: 3, name: 'Dana Reyes', email: 'dana@firm.test', role: 'ADMIN', admin: true }

const signedOut = { status: 401, code: 'signed_out', detail: 'Please sign in to continue.' }

/** Answers fetch by URL, like the backend would. Any week is an empty one. */
function backend(routes: Record<string, () => Response>) {
  return vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
    const url = typeof input === 'string' ? input : (input as Request).url
    const route = routes[url]
    if (route) return route()
    if (url.startsWith('/api/weeks/')) return emptyWeek()
    if (url === '/api/timer') return new Response(null, { status: 204 }) // no timer running
    throw new Error(`unexpected fetch ${url}`)
  })
}

function emptyWeek() {
  return new Response(JSON.stringify({
    weekStart: '2026-12-07', weekEnd: '2026-12-13', person: { id: 1, name: 'Alice' }, status: 'OPEN',
    submittedAt: null, reopenedAt: null, lockedThrough: null, days: [], rows: [], projects: [],
    totalMinutes: 0, totalHours: 0, entries: [],
  }))
}

/** The app as main.tsx mounts it. */
function render(ui: ReactElement) {
  return rtlRender(<QueryClientProvider client={createQueryClient()}>{ui}</QueryClientProvider>)
}

const json = (body: unknown, status = 200) => () => new Response(JSON.stringify(body), { status })

function visit(path: string) {
  window.history.replaceState(null, '', path)
}

describe('App', () => {
  beforeEach(() => {
    vi.mocked(goTo).mockClear()
    visit('/')
  })
  afterEach(() => {
    document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/'
  })

  it('shows who is signed in', async () => {
    backend({ '/api/me': json(alice) })
    render(<App />)

    expect(await screen.findByText('Alice Martin')).toBeInTheDocument()
    expect(screen.queryByText('Admin')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Sign out' })).toBeInTheDocument()
  })

  it('lets keyboard users skip the header', async () => {
    backend({ '/api/me': json(alice) })
    render(<App />)
    await screen.findByText('Alice Martin')

    await userEvent.tab()
    expect(screen.getByRole('link', { name: 'Skip to content' })).toHaveFocus()
    expect(screen.getByRole('link', { name: 'Skip to content' })).toHaveAttribute('href', '#main')
    expect(screen.getByRole('main')).toHaveAttribute('id', 'main')
  })

  it('names the page in the browser tab', async () => {
    visit('/weeks/2026-12-07')
    backend({ '/api/me': json(alice), '/api/projects': json([]) })
    render(<App />)
    await waitFor(() => expect(document.title).toBe('7 – 13 Dec 2026 · Timesheet'))
  })

  it('explains an empty project list instead of offering empty pickers', async () => {
    visit('/weeks/2026-12-07')
    backend({ '/api/me': json(alice), '/api/projects': json([]) })
    render(<App />)
    expect(await screen.findByText(/There are no projects to log time against yet/)).toBeInTheDocument()
    expect(screen.queryByRole('combobox', { name: 'Quick add' })).not.toBeInTheDocument()
  })

  it('marks admins', async () => {
    backend({ '/api/me': json(dana) })
    render(<App />)

    expect(await screen.findByText('Admin', { selector: '.badge' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Admin' })).toHaveAttribute('href', '/admin')
  })

  it('shows members no way into the admin area', async () => {
    backend({ '/api/me': json(alice) })
    render(<App />)

    expect(await screen.findByText('Alice Martin')).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Admin' })).not.toBeInTheDocument()
  })

  it('sends a signed-out visitor straight to sign-in', async () => {
    backend({ '/api/me': json(signedOut, 401) })
    render(<App />)

    await waitFor(() => expect(goTo).toHaveBeenCalledWith('/login'))
  })

  it('explains a refused sign-in instead of bouncing back to the provider', async () => {
    visit('/?signin_error=domain_not_allowed')
    backend({ '/api/me': json(signedOut, 401) })
    render(<App />)

    expect(await screen.findByRole('alert')).toHaveTextContent("isn't part of this company")
    expect(goTo).not.toHaveBeenCalled()
    expect(screen.getByRole('button', { name: 'Sign in' })).toBeInTheDocument()
  })

  it('gives a sensible message for a code it does not know', async () => {
    visit('/?signin_error=something_new')
    backend({ '/api/me': json(signedOut, 401) })
    render(<App />)

    expect(await screen.findByRole('alert')).toHaveTextContent("Sign-in didn't work")
  })

  it('confirms a sign-out and waits for the person to sign in again', async () => {
    visit('/?signed_out')
    backend({ '/api/me': json(signedOut, 401) })
    render(<App />)

    expect(await screen.findByText("You've signed out.")).toBeInTheDocument()
    expect(goTo).not.toHaveBeenCalled()

    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(goTo).toHaveBeenCalledWith('/login')
  })

  it('signs out with the CSRF token and follows where the backend says to go', async () => {
    document.cookie = 'XSRF-TOKEN=tok-9; path=/'
    const fetchSpy = backend({
      '/api/me': json(alice),
      '/logout': json({ redirectUrl: 'http://localhost:8081/realms/timesheet/logout?x=1' }),
    })
    render(<App />)

    await userEvent.click(await screen.findByRole('button', { name: 'Sign out' }))

    await waitFor(() => expect(goTo).toHaveBeenCalledWith('http://localhost:8081/realms/timesheet/logout?x=1'))
    const logoutCall = fetchSpy.mock.calls.find(([url]) => url === '/logout')
    const init = logoutCall?.[1] ?? {}
    expect(init.method).toBe('POST')
    expect(new Headers(init.headers).get('X-XSRF-TOKEN')).toBe('tok-9')
  })

  it('says so when the server is unreachable', async () => {
    vi.spyOn(globalThis, 'fetch').mockRejectedValue(new TypeError('network down'))
    render(<App />)

    expect(await screen.findByRole('alert')).toHaveTextContent("Can't reach the server")
    expect(goTo).not.toHaveBeenCalled()
  })
})
