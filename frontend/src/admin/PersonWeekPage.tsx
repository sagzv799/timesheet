import { useState, type FormEvent } from 'react'
import { Link } from 'react-router'
import { useReopenWeek } from '../api/admin'
import { useWeek } from '../api/timesheet'
import type { IsoDate, WeekView } from '../api/types'
import { addDays, formatDay, formatMinutes, formatWeek, today } from '../dates'
import WeekGrid from '../week/WeekGrid'
import '../week/week.css'
import AdminNav from './AdminNav'
import ErrorNotice from './ErrorNotice'
import { usePageTitle } from '../usePageTitle'
import './admin.css'

/** Someone else's week, read-only. A submitted week can be reopened, with a reason, so they can fix it. */
export default function PersonWeekPage({ userId, monday }: { userId: number; monday: IsoDate }) {
  const week = useWeek(monday, userId)
  const base = `/admin/people/${userId}/weeks`
  usePageTitle(week.data?.person.name, formatWeek(monday), 'Admin')
  return (
    <section aria-labelledby="person-week-title" className="admin week">
      <AdminNav />
      <header className="week-header">
        <div>
          <h1 id="person-week-title">
            {week.data ? `${week.data.person.name} · ` : ''}{formatWeek(monday)}
          </h1>
          {week.data && (
            <p className="week-status">
              <span className={`pill pill-${week.data.status === 'SUBMITTED' ? 'submitted' : 'open'}`}>
                {week.data.status === 'SUBMITTED' ? 'Submitted' : 'Open'}
              </span>
              {week.data.submittedAt && week.data.status === 'SUBMITTED' && (
                <span className="muted">on {new Date(week.data.submittedAt).toLocaleString('en-GB')}</span>
              )}
              <span className="muted">Total {formatMinutes(week.data.totalMinutes)}</span>
            </p>
          )}
        </div>
        <nav aria-label="Weeks" className="week-nav">
          <Link to={`${base}/${addDays(monday, -7)}`} aria-label="Previous week">← Previous</Link>
          <Link to="/admin">Overview</Link>
          <Link to={`${base}/${addDays(monday, 7)}`} aria-label="Next week">Next →</Link>
        </nav>
      </header>
      {week.isPending && <p role="status">Loading the week…</p>}
      <ErrorNotice error={week.error} fallback="Couldn't load this week." />
      {week.data && (
        <>
          <div className="table-scroll"><WeekGrid week={week.data} today={today()} /></div>
          {week.data.status === 'SUBMITTED' && <Reopen key={week.data.submittedAt} week={week.data} />}
          <Entries week={week.data} />
        </>
      )}
    </section>
  )
}

function Reopen({ week }: { week: WeekView }) {
  const reopen = useReopenWeek(week.person.id, week.weekStart)
  const [reason, setReason] = useState('')
  const submit = (e: FormEvent) => {
    e.preventDefault()
    if (reason.trim()) reopen.mutate(reason.trim())
  }
  return (
    <form className="admin-card entry-form" onSubmit={submit} aria-label="Reopen this week">
      <h2>Reopen for changes</h2>
      <p className="muted">
        {week.person.name} will be able to change this week and submit it again. The reason goes in the audit trail.
      </p>
      <div className="field">
        <label htmlFor="reopen-reason">Reason</label>
        <textarea id="reopen-reason" required maxLength={500} rows={2} value={reason}
          onChange={(e) => setReason(e.target.value)} />
      </div>
      <ErrorNotice error={reopen.error} />
      <div className="form-actions">
        <button type="submit" disabled={!reason.trim() || reopen.isPending}>
          {reopen.isPending ? 'Reopening…' : 'Reopen week'}
        </button>
      </div>
    </form>
  )
}

function Entries({ week }: { week: WeekView }) {
  if (week.entries.length === 0) return <p className="muted">No time logged this week.</p>
  return (
    <section aria-label="Entries" className="admin-card">
      <h2>Entries</h2>
      <ul className="plain-list">
        {week.entries.map((e) => (
          <li key={e.id}>
            <span>{formatDay(e.date)}</span>
            <span><span className="code">{e.projectCode}</span> {e.taskName}</span>
            <span className="hours">{formatMinutes(e.minutes)}</span>
            {e.note && <span className="muted">{e.note}</span>}
          </li>
        ))}
      </ul>
    </section>
  )
}
