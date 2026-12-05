import { useEffect, useState } from 'react'
import { BrowserRouter, Link, NavLink } from 'react-router'
import AppRoutes from './AppRoutes'
import HeaderTimer from './timer/HeaderTimer'
import { clearAuthParams } from './auth/navigation'
import { fetchMe, signIn, signInErrorMessage, signOut, type Me } from './auth/session'
import './App.css'

type Notice = { tone: 'error' | 'info'; text: string }

type State =
  | { kind: 'loading' }
  | { kind: 'signedIn'; me: Me }
  | { kind: 'signedOut'; notice?: Notice }
  | { kind: 'unavailable' }

/**
 * Works out who's signed in, then shows the app or the way in.
 *
 * A plain visit while signed out goes straight to sign-in (with single sign-on that's usually no
 * clicks at all). But right after a refused sign-in or a sign-out it stops and explains instead:
 * redirecting a refused person would just bounce them through the provider and back, forever.
 */
export default function App() {
  const [state, setState] = useState<State>({ kind: 'loading' })

  useEffect(() => {
    const params = new URLSearchParams(window.location.search)
    const signinError = params.get('signin_error')
    const justSignedOut = params.has('signed_out')
    clearAuthParams()

    let cancelled = false
    fetchMe()
      .then((me) => {
        if (cancelled) return
        if (me) {
          setState({ kind: 'signedIn', me })
        } else if (signinError) {
          setState({ kind: 'signedOut', notice: { tone: 'error', text: signInErrorMessage(signinError) } })
        } else if (justSignedOut) {
          setState({ kind: 'signedOut', notice: { tone: 'info', text: "You've signed out." } })
        } else {
          signIn()
        }
      })
      .catch(() => {
        if (!cancelled) setState({ kind: 'unavailable' })
      })
    return () => {
      cancelled = true
    }
  }, [])

  switch (state.kind) {
    case 'loading':
      return <p className="centered" role="status">Loading…</p>
    case 'unavailable':
      return (
        <main className="centered">
          <h1>Timesheet</h1>
          <p role="alert">Can't reach the server right now. Try again in a moment.</p>
          <button type="button" onClick={() => window.location.reload()}>Retry</button>
        </main>
      )
    case 'signedOut':
      return <SignedOut notice={state.notice} />
    case 'signedIn':
      return <SignedIn me={state.me} />
  }
}

function SignedOut({ notice }: { notice?: Notice }) {
  return (
    <main className="centered">
      <h1>Timesheet</h1>
      {notice && (
        <p role={notice.tone === 'error' ? 'alert' : 'status'} className={`notice notice-${notice.tone}`}>
          {notice.text}
        </p>
      )}
      <button type="button" className="primary" onClick={signIn} autoFocus>
        Sign in
      </button>
    </main>
  )
}

function SignedIn({ me }: { me: Me }) {
  const [signingOut, setSigningOut] = useState(false)

  return (
    <BrowserRouter>
      <a href="#main" className="skip-link">Skip to content</a>
      <header className="app-header">
        <span className="app-nav">
          <Link to="/" className="app-name">Timesheet</Link>
          {me.admin && (
            <nav aria-label="Main">
              <Link to="/">My week</Link>
              <NavLink to="/admin">Admin</NavLink>
            </nav>
          )}
        </span>
        <HeaderTimer />
        <span className="who">
          <span>{me.name}</span>
          {me.admin && <span className="badge">Admin</span>}
          <button
            type="button"
            disabled={signingOut}
            onClick={() => {
              setSigningOut(true)
              void signOut()
            }}
          >
            {signingOut ? 'Signing out…' : 'Sign out'}
          </button>
        </span>
      </header>
      <main id="main" tabIndex={-1}>
        <AppRoutes me={me} />
      </main>
    </BrowserRouter>
  )
}
