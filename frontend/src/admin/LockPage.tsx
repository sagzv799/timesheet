import { useState, type FormEvent } from 'react'
import { useClearLock, useLock, useSetLock } from '../api/admin'
import { addDays, formatDay, today } from '../dates'
import AdminNav from './AdminNav'
import ErrorNotice from './ErrorNotice'
import { month } from './period'
import { usePageTitle } from '../usePageTitle'
import './admin.css'

/**
 * Close the books: no time on or before the date can be added, changed or deleted, by anyone. Up to
 * today at the latest. Moving it back or clearing it is allowed, and every change is audited.
 */
export default function LockPage() {
  const lock = useLock()
  usePageTitle('Close books', 'Admin')
  const set = useSetLock()
  const clear = useClearLock()
  const now = today()
  const endOfLastMonth = addDays(month(now).from, -1)
  const [date, setDate] = useState(endOfLastMonth)
  const [reason, setReason] = useState('')
  const [confirmClear, setConfirmClear] = useState(false)

  const submit = (e: FormEvent) => {
    e.preventDefault()
    clear.reset()
    set.mutate({ lockedThrough: date, reason: reason.trim() }, { onSuccess: () => setReason('') })
  }

  return (
    <section aria-labelledby="lock-title" className="admin">
      <AdminNav />
      <header className="admin-header">
        <h1 id="lock-title">Close books</h1>
      </header>
      {lock.isPending && <p role="status">Loading…</p>}
      <ErrorNotice error={lock.error} fallback="Couldn't load the lock date." />
      {lock.data && (
        <div className="admin-card" aria-live="polite">
          {lock.data.lockedThrough ? (
            <>
              <p className="lock-current">Books closed through <strong>{formatDay(lock.data.lockedThrough)} {lock.data.lockedThrough.slice(0, 4)}</strong></p>
              <p className="muted">
                Set by {lock.data.lockedBy ?? 'someone'}
                {lock.data.lockedAt && ` on ${new Date(lock.data.lockedAt).toLocaleString('en-GB')}`}.
                Nobody can add, change or delete time on or before that day.
              </p>
              {confirmClear ? (
                <div className="form-actions" role="group" aria-label="Confirm reopening">
                  <span>Reopen everything for changes?</span>
                  <button type="button" className="danger" disabled={clear.isPending}
                    onClick={() => clear.mutate(reason.trim(), { onSuccess: () => { setConfirmClear(false); setReason('') } })}>
                    {clear.isPending ? 'Clearing…' : 'Yes, clear it'}
                  </button>
                  <button type="button" onClick={() => setConfirmClear(false)}>Cancel</button>
                </div>
              ) : (
                <button type="button" onClick={() => { set.reset(); setConfirmClear(true) }}>Clear lock date</button>
              )}
              <ErrorNotice error={clear.error} />
            </>
          ) : (
            <p>No period is closed. Anyone can still change any of their open weeks.</p>
          )}
        </div>
      )}
      <form className="admin-card entry-form" onSubmit={submit} aria-label="Close books through a date">
        <h2>{lock.data?.lockedThrough ? 'Move the lock date' : 'Close the books'}</h2>
        <div className="field">
          <label htmlFor="lock-date">Closed through</label>
          <input id="lock-date" type="date" required max={now} value={date} onChange={(e) => setDate(e.target.value)} />
        </div>
        <div className="field">
          <label htmlFor="lock-reason">Reason <span className="muted">(optional, kept in the audit trail)</span></label>
          <input id="lock-reason" type="text" maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)}
            placeholder="November invoiced" />
        </div>
        <ErrorNotice error={set.error} />
        <div className="form-actions">
          <button type="submit" className="primary" disabled={!date || set.isPending}>
            {set.isPending ? 'Saving…' : `Close through ${date ? formatDay(date) : '…'}`}
          </button>
        </div>
      </form>
    </section>
  )
}
