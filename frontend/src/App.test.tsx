import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import App from './App'
import { goTo } from './auth/navigation'

vi.mock('./auth/navigation', () => ({
  goTo: vi.fn(),
  clearAuthParams: vi.fn(),
}))

const alice = { id: 1, name: 'Alice Martin', email: 'alice@firm.test', role: 'MEMBER', admin: false }
const dana = { id: 3, name: 'Dana Reyes', email: 'dana@firm.test', role: 'ADMIN', admin: true }

const signedOut = { status: 401, code: 'signed_out', detail: 'Please sign in to continue.' }

/** Answers fetch by URL, like the backend would. */
function backend(routes: Record<string, () => Response>) {
  return vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
    const url = typeof input === 'string' ? input : (input as Request).url
    const route = routes[url]
    if (!route) throw new Error(`unexpected fetch ${url}`)
    return route()
  })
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

  it('marks admins', async () => {
    backend({ '/api/me': json(dana) })
    render(<App />)

    expect(await screen.findByText('Admin')).toBeInTheDocument()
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
