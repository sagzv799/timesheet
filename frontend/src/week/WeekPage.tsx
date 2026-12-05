import { useCallback, useState } from 'react'
import { Link } from 'react-router'
import { ApiError } from '../api/client'
import { useWeek } from '../api/timesheet'
import type { IsoDate, WeekView } from '../api/types'
import { addDays, formatDay, formatMinutes, formatWeek, today, weekStart } from '../dates'
import EntryPanel, { type PanelTarget } from './EntryPanel'
import QuickAdd from './QuickAdd'
import WeekGrid from './WeekGrid'
import './week.css'

/** One week: where you are, how to move, the grid, and totals per project. */
export default function WeekPage({ monday }: { monday: IsoDate }) {
  const week = useWeek(monday)
  const [panel, setPanel] = useState<PanelTarget | null>(null)
  const close = useCallback(() => setPanel(null), [])
  const editableDays = week.data?.days.filter((d) => d.editable).map((d) => d.date) ?? []
  const todayInWeek = today()

  return (
    <section aria-labelledby="week-title" className="week">
      <WeekHeader monday={monday} week={week.data} />
      {week.isPending && <p role="status">Loading the week…</p>}
      {week.isError && (
        <p role="alert" className="notice notice-error">
          {week.error instanceof ApiError ? week.error.detail : "Couldn't load this week."}{' '}
          <button type="button" onClick={() => void week.refetch()}>Try again</button>
        </p>
      )}
      {week.data && (
        <>
          {editableDays.length > 0 && (
            <div className="week-actions">
              <QuickAdd week={week.data} today={todayInWeek} />
              <button
                type="button"
                className="primary"
                onClick={() => setPanel({ date: editableDays.includes(todayInWeek) ? todayInWeek : editableDays[0] })}
              >
                Add time
              </button>
            </div>
          )}
          <WeekGrid week={week.data} today={todayInWeek} onOpen={setPanel} />
          <ProjectTotals week={week.data} />
          {panel && <EntryPanel key={JSON.stringify(panel)} week={week.data} target={panel} onClose={close} />}
        </>
      )}
    </section>
  )
}

function WeekHeader({ monday, week }: { monday: IsoDate; week?: WeekView }) {
  const thisWeek = weekStart(today())
  return (
    <header className="week-header">
      <div>
        <h1 id="week-title">{formatWeek(monday)}</h1>
        {week && <WeekStatus week={week} />}
      </div>
      <nav aria-label="Weeks" className="week-nav">
        <Link to={`/weeks/${addDays(monday, -7)}`} aria-label="Previous week">← Previous</Link>
        {monday !== thisWeek && <Link to={`/weeks/${thisWeek}`}>This week</Link>}
        <Link to={`/weeks/${addDays(monday, 7)}`} aria-label="Next week">Next →</Link>
      </nav>
    </header>
  )
}

function WeekStatus({ week }: { week: WeekView }) {
  return (
    <p className="week-status">
      {week.status === 'SUBMITTED' ? (
        <span className="pill pill-submitted">Submitted</span>
      ) : (
        <span className="pill pill-open">Open</span>
      )}
      {week.reopenedAt && week.status === 'OPEN' && <span className="muted">Reopened by an admin</span>}
      {week.lockedThrough && week.days.some((d) => d.locked) && (
        <span className="muted">Books closed through {formatDay(week.lockedThrough)}</span>
      )}
    </p>
  )
}

function ProjectTotals({ week }: { week: WeekView }) {
  if (week.projects.length === 0) return null
  return (
    <section aria-label="Totals by project" className="project-totals">
      <h2>By project</h2>
      <ul>
        {week.projects.map((p) => (
          <li key={p.projectId}>
            <span className="code">{p.code}</span> {p.name}
            {!p.billable && <span className="muted"> (non-billable)</span>}
            <span className="hours">{formatMinutes(p.minutes)}</span>
          </li>
        ))}
      </ul>
    </section>
  )
}
