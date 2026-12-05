import { useRef, useState, type KeyboardEvent } from 'react'
import type { IsoDate, WeekDay, WeekRow, WeekView } from '../api/types'
import { formatDay, formatMinutes } from '../dates'
import type { PanelTarget } from './EntryPanel'

/**
 * The week as a timesheet: a row per project and task, a column per day, totals on the right and
 * along the bottom. A real <table>, so screen readers announce row and column headers and it copies
 * cleanly into a spreadsheet. Empty cells stay blank so the time that *was* logged stands out.
 *
 * Keyboard: the cells are one tab stop ("roving focus"), so Tab moves past the grid in one press.
 * Arrow keys move between rows and between days that can be changed; Home/End go to the first/last
 * open day; Enter opens the cell.
 */
export default function WeekGrid({ week, today, onOpen }: {
  week: WeekView
  today: IsoDate
  /** Opens a cell. Only cells on days the viewer can change are buttons. */
  onOpen?: (target: PanelTarget) => void
}) {
  const table = useRef<HTMLTableElement>(null)
  const openCols = week.days.flatMap((d, i) => (d.editable ? [i] : []))
  const [active, setActive] = useState<{ row: number; col: number } | null>(null)
  // The tab stop: the last cell used, if it still exists; otherwise the first open cell.
  const current = active && active.row < week.rows.length && openCols.includes(active.col)
    ? active
    : week.rows.length > 0 && openCols.length > 0 ? { row: 0, col: openCols[0] } : null

  function onKeyDown(e: KeyboardEvent<HTMLTableElement>) {
    const cell = e.target as HTMLElement
    if (!cell.classList.contains('cell')) return
    const row = Number(cell.dataset.row)
    const col = Number(cell.dataset.col)
    const next = { row, col }
    switch (e.key) {
      case 'ArrowLeft': next.col = [...openCols].reverse().find((c) => c < col) ?? col; break
      case 'ArrowRight': next.col = openCols.find((c) => c > col) ?? col; break
      case 'ArrowUp': next.row = Math.max(0, row - 1); break
      case 'ArrowDown': next.row = Math.min(week.rows.length - 1, row + 1); break
      case 'Home': next.col = openCols[0]; break
      case 'End': next.col = openCols[openCols.length - 1]; break
      default: return
    }
    e.preventDefault()
    setActive(next)
    table.current?.querySelector<HTMLButtonElement>(`button.cell[data-row="${next.row}"][data-col="${next.col}"]`)?.focus()
  }

  return (
    <table ref={table} className="week-grid" onKeyDown={onKeyDown}>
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
          week.rows.map((row, r) => (
            <tr key={`${row.projectId}-${row.taskId}`}>
              <th scope="row" className="row-head">
                <span className="code">{row.projectCode}</span> · {row.taskName}
              </th>
              {row.days.map((minutes, i) => (
                <td key={week.days[i].date} className={dayClass(week.days[i], today)}>
                  <Cell
                    row={row} day={week.days[i]} minutes={minutes} onOpen={onOpen}
                    position={{ row: r, col: i }}
                    tabbable={current?.row === r && current?.col === i}
                    onFocus={() => setActive({ row: r, col: i })}
                  />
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
function Cell({ row, day, minutes, onOpen, position, tabbable, onFocus }: {
  row: WeekRow; day: WeekDay; minutes: number; onOpen?: (target: PanelTarget) => void
  position: { row: number; col: number }; tabbable: boolean; onFocus: () => void
}) {
  const text = minutes > 0 ? formatMinutes(minutes) : ''
  if (!day.editable || !onOpen) return <>{text}</>
  return (
    <button
      type="button"
      className="cell"
      tabIndex={tabbable ? 0 : -1}
      data-row={position.row}
      data-col={position.col}
      onFocus={onFocus}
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
