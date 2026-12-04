import { useEffect, useState } from 'react'

type BackendStatus = 'checking' | 'up' | 'down'

// Phase 0 placeholder: proves the page and the backend are wired together.
// Replaced by the week view in Phase 5.
export default function App() {
  const [status, setStatus] = useState<BackendStatus>('checking')

  useEffect(() => {
    let cancelled = false
    fetch('/actuator/health')
      .then((res) => (res.ok ? res.json() : Promise.reject(new Error(String(res.status)))))
      .then((body: { status?: string }) => {
        if (!cancelled) setStatus(body.status === 'UP' ? 'up' : 'down')
      })
      .catch(() => {
        if (!cancelled) setStatus('down')
      })
    return () => {
      cancelled = true
    }
  }, [])

  return (
    <main>
      <h1>Timesheet</h1>
      <p role="status">
        Backend:{' '}
        {status === 'checking' ? 'checking…' : status === 'up' ? 'up' : 'unreachable'}
      </p>
    </main>
  )
}
