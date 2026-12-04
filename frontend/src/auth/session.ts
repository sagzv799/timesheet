import { api, ApiError } from '../api/client'
import { goTo } from './navigation'

export type Role = 'MEMBER' | 'ADMIN'

export interface Me {
  id: number
  name: string
  email: string
  role: Role
  admin: boolean
}

/** Who is signed in, or null if nobody is. Other failures (server down) are thrown. */
export async function fetchMe(): Promise<Me | null> {
  try {
    return await api<Me>('/api/me')
  } catch (e) {
    if (e instanceof ApiError && (e.status === 401 || e.status === 403)) return null
    throw e
  }
}

/** The backend sends the browser on to this environment's sign-in provider. */
export function signIn(): void {
  goTo('/login')
}

/**
 * Ends our session, then goes where the backend says: the provider's logout page when it has one
 * (so its session ends too), otherwise straight back to /?signed_out.
 */
export async function signOut(): Promise<void> {
  try {
    const { redirectUrl } = await api<{ redirectUrl: string }>('/logout', { method: 'POST' })
    goTo(redirectUrl)
  } catch {
    // Session already gone or token stale: either way they're signed out as far as we're concerned.
    goTo('/?signed_out')
  }
}

/** Why the last sign-in was refused, in words, from the backend's ?signin_error code. */
export function signInErrorMessage(code: string): string {
  switch (code) {
    case 'domain_not_allowed':
    case 'not_a_company_account':
      return "That account isn't part of this company. Sign in with your work account."
    case 'not_invited':
      return "Your account hasn't been invited yet. Ask an admin to add your email address."
    case 'email_not_verified':
      return "Your sign-in provider hasn't verified your email address yet."
    case 'email_missing':
      return "Your sign-in provider didn't share an email address, so we can't tell who you are."
    case 'account_disabled':
      return 'Your account has been deactivated. Ask an admin if you think this is a mistake.'
    case 'account_conflict':
      return 'Your email address is already linked to a different sign-in. An admin needs to sort this out.'
    case 'issuer_not_allowed':
      return "That sign-in provider isn't one this app trusts."
    default:
      return "Sign-in didn't work. Please try again."
  }
}
