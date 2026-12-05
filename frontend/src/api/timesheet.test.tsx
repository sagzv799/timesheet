import { QueryClientProvider } from '@tanstack/react-query'
import { renderHook, waitFor } from '@testing-library/react'
import type { ReactNode } from 'react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { goTo } from '../auth/navigation'
import { createQueryClient } from './queryClient'
import { queryKeys, useCreateEntry, useDeleteEntry, useSubmitWeek, useUpdateEntry, useWeek } from './timesheet'
import type { WeekView } from './types'

vi.mock('../auth/navigation', () => ({ goTo: vi.fn(), clearAuthParams: vi.fn() }))

const week = (weekStart: string, status: WeekView['status'] = 'OPEN'): WeekView => ({
  weekStart, weekEnd: '2026-12-13', person: { id: 1, name: 'Alice' }, status,
  submittedAt: null, reopenedAt: null, lockedThrough: null, days: [], rows: [], projects: [],
  totalMinutes: 0, totalHours: 0, entries: [],
})

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status })

function setup() {
  const client = createQueryClient()
  const wrapper = ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={client}>{children}</QueryClientProvider>
  )
  return { client, wrapper }
}

interface FetchCall {
  url: string
  init: RequestInit
}

/** URL and options of each fetch the hooks made. */
function calls(spy: { mock: { calls: unknown[][] } }): FetchCall[] {
  return spy.mock.calls.map(([url, init]) => ({ url: String(url), init: (init ?? {}) as RequestInit }))
}

describe('timesheet hooks', () => {
  beforeEach(() => {
    vi.mocked(goTo).mockClear()
    document.cookie = 'XSRF-TOKEN=tok-1; path=/'
  })
  afterEach(() => {
    document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/'
  })

  it('loads your week, or (admins) someone else’s', async () => {
    const spy = vi.spyOn(globalThis, 'fetch').mockImplementation(async () => json(week('2026-12-07')))
    const { wrapper } = setup()

    const mine = renderHook(() => useWeek('2026-12-07'), { wrapper })
    await waitFor(() => expect(mine.result.current.isSuccess).toBe(true))
    const bobs = renderHook(() => useWeek('2026-12-07', 2), { wrapper })
    await waitFor(() => expect(bobs.result.current.isSuccess).toBe(true))

    expect(calls(spy).map((c) => c.url)).toEqual(['/api/weeks/2026-12-07', '/api/weeks/2026-12-07?userId=2'])
  })

  it('logging time posts the entry with the CSRF token, then refetches the week', async () => {
    const spy = vi.spyOn(globalThis, 'fetch').mockImplementation(async (url) =>
      String(url) === '/api/entries' ? json({ id: 9, version: 0 }, 201) : json(week('2026-12-07')))
    const { wrapper } = setup()
    const weekHook = renderHook(() => useWeek('2026-12-07'), { wrapper })
    await waitFor(() => expect(weekHook.result.current.isSuccess).toBe(true))

    const create = renderHook(() => useCreateEntry(), { wrapper })
    await create.result.current.mutateAsync({ projectId: 1, taskId: 2, date: '2026-12-07', duration: '1:30' })

    const post = calls(spy).find((c) => c.init?.method === 'POST')!
    expect(JSON.parse(String(post.init.body))).toEqual({ projectId: 1, taskId: 2, date: '2026-12-07', duration: '1:30' })
    expect(new Headers(post.init.headers).get('X-XSRF-TOKEN')).toBe('tok-1')
    await waitFor(() => expect(calls(spy).filter((c) => c.url === '/api/weeks/2026-12-07')).toHaveLength(2))
  })

  it('an edit goes to the entry’s URL with its version, and the id stays out of the body', async () => {
    const spy = vi.spyOn(globalThis, 'fetch').mockImplementation(async () => json({ id: 5, version: 4 }))
    const { wrapper } = setup()
    const update = renderHook(() => useUpdateEntry(), { wrapper })

    await update.result.current.mutateAsync({ id: 5, projectId: 1, taskId: 2, date: '2026-12-08', duration: '2', version: 3 })

    const put = calls(spy)[0]
    expect(put.url).toBe('/api/entries/5')
    expect(put.init.method).toBe('PUT')
    expect(JSON.parse(String(put.init.body))).toEqual({ projectId: 1, taskId: 2, date: '2026-12-08', duration: '2', version: 3 })
  })

  it('a stale edit still refetches, so the screen shows the newer copy', async () => {
    const spy = vi.spyOn(globalThis, 'fetch').mockImplementation(async (url) =>
      String(url).startsWith('/api/entries')
        ? json({ status: 409, code: 'stale', detail: 'Someone else changed this.' }, 409)
        : json(week('2026-12-07')))
    const { wrapper } = setup()
    const weekHook = renderHook(() => useWeek('2026-12-07'), { wrapper })
    await waitFor(() => expect(weekHook.result.current.isSuccess).toBe(true))

    const update = renderHook(() => useUpdateEntry(), { wrapper })
    await expect(update.result.current.mutateAsync({
      id: 5, projectId: 1, taskId: 2, date: '2026-12-07', duration: '2', version: 0,
    })).rejects.toMatchObject({ code: 'stale' })

    await waitFor(() => expect(calls(spy).filter((c) => c.url === '/api/weeks/2026-12-07')).toHaveLength(2))
  })

  it('delete sends the version', async () => {
    const spy = vi.spyOn(globalThis, 'fetch').mockImplementation(async () => new Response(null, { status: 204 }))
    const { wrapper } = setup()
    const remove = renderHook(() => useDeleteEntry(), { wrapper })

    await remove.result.current.mutateAsync({ id: 5, version: 2 })

    expect(calls(spy)[0]).toMatchObject({ url: '/api/entries/5?version=2', init: { method: 'DELETE' } })
  })

  it('submitting puts the server’s answer straight into the cache', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () => json(week('2026-12-07', 'SUBMITTED')))
    const { client, wrapper } = setup()
    const submit = renderHook(() => useSubmitWeek(), { wrapper })

    await submit.result.current.mutateAsync('2026-12-07')

    expect(client.getQueryData<WeekView>(queryKeys.week('2026-12-07'))?.status).toBe('SUBMITTED')
  })

  it('a session that expired mid-use sends the person to sign in', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () =>
      json({ status: 401, code: 'signed_out', detail: 'Please sign in.' }, 401))
    const { wrapper } = setup()

    renderHook(() => useWeek('2026-12-07'), { wrapper })

    await waitFor(() => expect(goTo).toHaveBeenCalledWith('/login'))
  })

  it('does not retry our own mistakes (4xx)', async () => {
    const spy = vi.spyOn(globalThis, 'fetch').mockImplementation(async () =>
      json({ status: 404, code: 'not_found', detail: 'Week not found.' }, 404))
    const { wrapper } = setup()

    const result = renderHook(() => useWeek('2026-12-07', 99), { wrapper })

    await waitFor(() => expect(result.result.current.isError).toBe(true))
    expect(spy).toHaveBeenCalledTimes(1)
  })
})
