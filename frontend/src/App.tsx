import { useEffect, useState, type ReactNode } from 'react'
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

    let cancelled = false
    fetchMe()
      .then((me) => {
        if (cancelled) return
        // Only now, once this answer is the one used: in development React runs this effect twice, and
        // clearing the address straight away would leave the second run nothing to explain, so it would
        // send a refused person straight back to sign-in, over and over.
        clearAuthParams()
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
      return (
        <Welcome>
          <p role="status" className="welcome-status">Loading…</p>
        </Welcome>
      )
    case 'unavailable':
      return (
        <Welcome>
          <p role="alert" className="notice notice-error">Can't reach the server right now. Try again in a moment.</p>
          <button type="button" className="primary welcome-button" onClick={() => window.location.reload()}>Retry</button>
        </Welcome>
      )
    case 'signedOut':
      return <SignedOut notice={state.notice} />
    case 'signedIn':
      return <SignedIn me={state.me} />
  }
}

/** The page around signing in: the logo, what the app is, and whatever comes next. */
function Welcome({ children }: { children: ReactNode }) {
  return (
    <main className="welcome">
      <div className="welcome-card">
        <img src="/logo.svg" alt="" className="welcome-logo" width={56} height={56} />
        <h1>Timesheet</h1>
        <p className="welcome-tagline">Log your hours, see your week add up, and submit it on Friday.</p>
        {children}
      </div>
    </main>
  )
}

function SignedOut({ notice }: { notice?: Notice }) {
  return (
    <Welcome>
      {notice && (
        <p role={notice.tone === 'error' ? 'alert' : 'status'} className={`notice notice-${notice.tone}`}>
          {notice.text}
        </p>
      )}
      <button type="button" className="primary welcome-button" onClick={signIn} autoFocus>
        Sign in
      </button>
      <p className="welcome-footnote">Use your work account. Ask an admin if you haven't been added yet.</p>
    </Welcome>
  )
}

function SignedIn({ me }: { me: Me }) {
  const [signingOut, setSigningOut] = useState(false)

  return (
    <BrowserRouter>
      <a href="#main" className="skip-link">Skip to content</a>
      <header className="app-header">
        <span className="app-nav">
          <Link to="/" className="app-name">
            <img src="/logo.svg" alt="" width={24} height={24} />
            Timesheet
          </Link>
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
