import { useState, type FormEvent } from 'react'
import { Link, useSearchParams } from 'react-router'
import { exportUrl, useOverview, type PersonRow, type WeekCell } from '../api/admin'
import { formatDay, formatMinutes, today } from '../dates'
import AdminNav from './AdminNav'
import ErrorNotice from './ErrorNotice'
import { month, monthName, periodFrom, type Period } from './period'
import { usePageTitle } from '../usePageTitle'
import './admin.css'

/**
 * Everyone's time for a period: a row per person, a column per week. Each cell links to that person's
 * week. "Missing" marks a week that's over and still not submitted: who to chase.
 */
export default function OverviewPage() {
  const [params, setParams] = useSearchParams()
  const now = today()
  const period = periodFrom(params, month(now))
  const overview = useOverview(period.from, period.to)
  const choose = (p: Period) => setParams({ from: p.from, to: p.to })
  const heading = monthName(period) ?? `${formatDay(period.from)} – ${formatDay(period.to)}`
  usePageTitle(heading, 'Admin')
  const missing = overview.data?.people.reduce((n, p) => n + p.overdueWeeks, 0) ?? 0

  return (
    <section aria-labelledby="overview-title" className="admin">
      <AdminNav />
      <header className="admin-header">
        <h1 id="overview-title">{heading}</h1>
        <PeriodPicker period={period} today={now} onChange={choose} />
      </header>
      {overview.isPending && <p role="status">Loading…</p>}
      <ErrorNotice error={overview.error} fallback="Couldn't load the overview." />
      {overview.data && (
        <>
          <p className="admin-summary">
            <span>{overview.data.people.length} people</span>
            <span>{formatMinutes(overview.data.totalMinutes)} hours logged</span>
            <span className={missing > 0 ? 'missing-count' : undefined}>
              {missing === 0 ? 'No missing timesheets' : `${missing} missing timesheet${missing === 1 ? '' : 's'}`}
            </span>
            <a className="button-link" href={exportUrl(period.from, period.to)} download>Export CSV</a>
          </p>
          <div className="table-scroll">
            <table className="overview-grid">
              <thead>
                <tr>
                  <th scope="col">Person</th>
                  {overview.data.weeks.map((w) => <th scope="col" key={w}>w/c {formatDay(w)}</th>)}
                  <th scope="col" className="total">Total</th>
                </tr>
              </thead>
              <tbody>
                {overview.data.people.map((p) => <PersonLine key={p.userId} person={p} />)}
                {overview.data.people.length === 0 && (
                  <tr><td colSpan={overview.data.weeks.length + 2} className="muted">Nobody yet.</td></tr>
                )}
              </tbody>
              <tfoot>
                <tr>
                  <th scope="row">Total</th>
                  {overview.data.weekTotals.map((m, i) => <td key={overview.data.weeks[i]}>{formatMinutes(m)}</td>)}
                  <td className="total">{formatMinutes(overview.data.totalMinutes)}</td>
                </tr>
              </tfoot>
            </table>
          </div>
        </>
      )}
    </section>
  )
}

function PersonLine({ person }: { person: PersonRow }) {
  return (
    <tr>
      <th scope="row">
        {person.name}
        {!person.active && <span className="muted"> (deactivated)</span>}
      </th>
      {person.weeks.map((w) => <td key={w.weekStart}><Cell person={person} week={w} /></td>)}
      <td className="total">{formatMinutes(person.totalMinutes)}</td>
    </tr>
  )
}

function Cell({ person, week }: { person: PersonRow; week: WeekCell }) {
  const state = week.status === 'SUBMITTED' ? 'Submitted' : week.overdue ? 'Missing' : 'Open'
  return (
    <Link
      to={`/admin/people/${person.userId}/weeks/${week.weekStart}`}
      className={`overview-cell is-${state.toLowerCase()}`}
      aria-label={`${person.name}, week of ${formatDay(week.weekStart)}: ${formatMinutes(week.minutes)}, ${state}`}
    >
      <span className="hours">{formatMinutes(week.minutes)}</span>
      {state !== 'Open' && <span className={`pill pill-${state.toLowerCase()}`}>{state}</span>}
    </Link>
  )
}

function PeriodPicker({ period, today, onChange }: { period: Period; today: string; onChange: (p: Period) => void }) {
  const [custom, setCustom] = useState(period)
  const presets = [
    { label: 'This month', period: month(today) },
    { label: 'Last month', period: month(today, -1) },
  ]
  const submit = (e: FormEvent) => {
    e.preventDefault()
    onChange(custom)
  }
  return (
    <div className="period-picker">
      {presets.map((p) => (
        <button
          key={p.label}
          type="button"
          aria-pressed={p.period.from === period.from && p.period.to === period.to}
          onClick={() => {
            setCustom(p.period)
            onChange(p.period)
          }}
        >
          {p.label}
        </button>
      ))}
      <form onSubmit={submit} className="period-custom" aria-label="Custom period">
        <label>From <input type="date" required value={custom.from} onChange={(e) => setCustom({ ...custom, from: e.target.value })} /></label>
        <label>To <input type="date" required min={custom.from} value={custom.to} onChange={(e) => setCustom({ ...custom, to: e.target.value })} /></label>
        <button type="submit">Show</button>
      </form>
    </div>
  )
}
