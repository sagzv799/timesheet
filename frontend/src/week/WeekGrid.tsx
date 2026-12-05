import type { IsoDate, WeekDay, WeekRow, WeekView } from '../api/types'
import { formatDay, formatMinutes } from '../dates'
import type { PanelTarget } from './EntryPanel'

/**
 * The week as a timesheet: a row per project and task, a column per day, totals on the right and
 * along the bottom. A real <table>, so screen readers announce row and column headers and it copies
 * cleanly into a spreadsheet. Empty cells stay blank so the time that *was* logged stands out.
 */
export default function WeekGrid({ week, today, onOpen }: {
  week: WeekView
  today: IsoDate
  /** Opens a cell. Only cells on days the viewer can change are buttons. */
  onOpen?: (target: PanelTarget) => void
}) {
  return (
    <table className="week-grid">
      <caption className="visually-hidden">Hours for the week of {formatDay(week.weekStart)}</caption>
      <thead>
        <tr>
          <th scope="col" className="row-head">Project · task</th>
          {week.days.map((day) => (
            <th scope="col" key={day.date} className={dayClass(day, today)} title={closedReason(day, week)}>
              {formatDay(day.date)}
            </th>
          ))}
          <th scope="col" className="total">Total</th>
        </tr>
      </thead>
      <tbody>
        {week.rows.length === 0 ? (
          <tr>
            <td colSpan={9} className="empty">No time logged this week yet.</td>
          </tr>
        ) : (
          week.rows.map((row) => (
            <tr key={`${row.projectId}-${row.taskId}`}>
              <th scope="row" className="row-head">
                <span className="code">{row.projectCode}</span> · {row.taskName}
              </th>
              {row.days.map((minutes, i) => (
                <td key={week.days[i].date} className={dayClass(week.days[i], today)}>
                  <Cell row={row} day={week.days[i]} minutes={minutes} onOpen={onOpen} />
                </td>
              ))}
              <td className="total">{formatMinutes(row.minutes)}</td>
            </tr>
          ))
        )}
      </tbody>
      <tfoot>
        <tr>
          <th scope="row" className="row-head">Day total</th>
          {week.days.map((day) => (
            <td key={day.date} className={dayClass(day, today)}>
              {day.minutes > 0 ? formatMinutes(day.minutes) : ''}
            </td>
          ))}
          <td className="total" aria-label={`Week total ${formatMinutes(week.totalMinutes)}`}>
            {formatMinutes(week.totalMinutes)}
          </td>
        </tr>
      </tfoot>
    </table>
  )
}

/** A cell's time; on a day the viewer can change, a button that opens it. */
function Cell({ row, day, minutes, onOpen }: {
  row: WeekRow; day: WeekDay; minutes: number; onOpen?: (target: PanelTarget) => void
}) {
  const text = minutes > 0 ? formatMinutes(minutes) : ''
  if (!day.editable || !onOpen) return <>{text}</>
  return (
    <button
      type="button"
      className="cell"
      aria-label={`${row.projectCode} ${row.taskName}, ${formatDay(day.date)}: ${minutes > 0 ? text : 'no time'}`}
      onClick={() => onOpen({ date: day.date, projectId: row.projectId, taskId: row.taskId })}
    >
      {text}
    </button>
  )
}

function dayClass(day: WeekDay, today: IsoDate): string {
  return [day.date === today && 'today', !day.editable && 'closed'].filter(Boolean).join(' ')
}

/** Why a day can't be changed, for the hover title. */
function closedReason(day: WeekDay, week: WeekView): string | undefined {
  if (day.editable) return undefined
  if (day.locked) return 'Books closed for this day'
  if (week.status === 'SUBMITTED') return 'Week submitted'
  return "You can't change this day"
}
