import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { api, ApiError } from './client'

function respond(body: unknown, init: ResponseInit = {}) {
  return vi.spyOn(globalThis, 'fetch').mockResolvedValue(
    new Response(body === undefined ? null : JSON.stringify(body), init),
  )
}

function sentHeaders(fetchSpy: ReturnType<typeof respond>): Headers {
  const [, init] = fetchSpy.mock.calls[0]
  return init?.headers as Headers
}

describe('api', () => {
  beforeEach(() => {
    document.cookie = 'XSRF-TOKEN=token-123; path=/'
  })
  afterEach(() => {
    document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/'
  })

  it('echoes the XSRF cookie in a header on writes', async () => {
    const fetchSpy = respond({ ok: true })
    await api('/api/things', { method: 'POST', body: JSON.stringify({ a: 1 }) })

    const headers = sentHeaders(fetchSpy)
    expect(headers.get('X-XSRF-TOKEN')).toBe('token-123')
    expect(headers.get('Content-Type')).toBe('application/json')
  })

  it.each(['PUT', 'PATCH', 'DELETE'])('does it for %s too', async (method) => {
    const fetchSpy = respond({}, { status: 200 })
    await api('/api/things/1', { method })
    expect(sentHeaders(fetchSpy).get('X-XSRF-TOKEN')).toBe('token-123')
  })

  it('leaves it off reads', async () => {
    const fetchSpy = respond({ id: 1 })
    await api('/api/me')
    expect(sentHeaders(fetchSpy).has('X-XSRF-TOKEN')).toBe(false)
  })

  it('turns a problem response into an ApiError with its code and detail', async () => {
    respond(
      { status: 403, code: 'forbidden', detail: "You don't have permission to do that.", title: 'Forbidden' },
      { status: 403, headers: { 'Content-Type': 'application/problem+json' } },
    )

    const error = await api('/api/admin/x').catch((e: unknown) => e)

    expect(error).toBeInstanceOf(ApiError)
    expect(error).toMatchObject({ status: 403, code: 'forbidden', detail: "You don't have permission to do that." })
  })

  it('copes with an error that has no JSON body', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response('<html>Bad Gateway</html>', { status: 502 }))

    const error = await api('/api/me').catch((e: unknown) => e)

    expect(error).toMatchObject({ status: 502, code: 'http_502', detail: 'The server had a problem. Try again in a moment.' })
  })

  it('explains a request that never reached the server', async () => {
    vi.spyOn(globalThis, 'fetch').mockRejectedValue(new TypeError('Failed to fetch'))

    const error = await api('/api/me').catch((e: unknown) => e)

    expect(error).toBeInstanceOf(ApiError)
    expect(error).toMatchObject({ status: 0, code: 'network', detail: "Can't reach the server. Check your connection and try again." })
  })

  it('returns nothing for 204 No Content', async () => {
    respond(undefined, { status: 204 })
    await expect(api('/api/things/1', { method: 'DELETE' })).resolves.toBeUndefined()
  })
})
