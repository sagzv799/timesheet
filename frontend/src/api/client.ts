// The one way the app talks to the backend.
//
// - Same origin, so the session cookie goes along on its own; no tokens in JavaScript.
// - Every write (POST/PUT/PATCH/DELETE) echoes the XSRF-TOKEN cookie in the X-XSRF-TOKEN header.
//   Another site can make the browser send our cookies but can't read them, so it can't do this.
// - Errors come back as RFC 9457 problems with a `code`; they're thrown as ApiError so screens can
//   branch on `error.code` ('signed_out', 'csrf', 'forbidden', validation codes). A request that
//   never reached the server is an ApiError too (status 0, code 'network'), with a message for people.

export class ApiError extends Error {
  readonly status: number
  readonly code: string
  readonly detail: string

  constructor(status: number, code: string, detail: string) {
    super(detail)
    this.name = 'ApiError'
    this.status = status
    this.code = code
    this.detail = detail
  }
}

const SAFE_METHODS = new Set(['GET', 'HEAD', 'OPTIONS'])

export function readCookie(name: string): string | undefined {
  const prefix = `${name}=`
  const found = document.cookie.split('; ').find((c) => c.startsWith(prefix))
  return found ? decodeURIComponent(found.slice(prefix.length)) : undefined
}

export async function api<T>(path: string, init: RequestInit = {}): Promise<T> {
  const method = (init.method ?? 'GET').toUpperCase()
  const headers = new Headers(init.headers)
  headers.set('Accept', 'application/json')
  if (init.body !== undefined && !(init.body instanceof FormData)) {
    headers.set('Content-Type', 'application/json')
  }
  if (!SAFE_METHODS.has(method)) {
    const token = readCookie('XSRF-TOKEN')
    if (token) headers.set('X-XSRF-TOKEN', token)
  }

  let response: Response
  try {
    response = await fetch(path, { ...init, method, headers, credentials: 'same-origin' })
  } catch {
    // Offline, DNS, a dropped connection: the browser's own message ("Failed to fetch") means nothing.
    throw new ApiError(0, 'network', "Can't reach the server. Check your connection and try again.")
  }

  if (!response.ok) {
    throw await toApiError(response)
  }
  if (response.status === 204) {
    return undefined as T
  }
  return (await response.json()) as T
}

async function toApiError(response: Response): Promise<ApiError> {
  try {
    const problem = (await response.json()) as { code?: string; detail?: string; title?: string }
    return new ApiError(
      response.status,
      problem.code ?? `http_${response.status}`,
      problem.detail ?? problem.title ?? response.statusText,
    )
  } catch {
    // Not one of our problems: a proxy's error page, say mid-deploy. Its wording isn't for people.
    const detail = response.status >= 500
      ? 'The server had a problem. Try again in a moment.'
      : response.statusText || 'Request failed'
    return new ApiError(response.status, `http_${response.status}`, detail)
  }
}
