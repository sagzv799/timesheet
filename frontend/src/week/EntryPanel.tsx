import { useEffect, useRef, useState } from 'react'
import { ApiError } from '../api/client'
import { useDeleteEntry } from '../api/timesheet'
import type { IsoDate, WeekEntry, WeekView } from '../api/types'
import { formatDay, formatMinutes } from '../dates'
import EntryForm from './EntryForm'

/** What the panel was opened for: a grid cell (a day in a project/task row), or a blank "Add time". */
export interface PanelTarget {
  date: IsoDate
  projectId?: number
  taskId?: number
}

interface Props {
  week: WeekView
  target: PanelTarget
  onClose: () => void
}

/**
 * The entries in one cell, with edit and delete for each, and a form to add more. Esc or ✕ closes it;
 * saving closes it too. Everything is read from the week the server sent, so after any change (or a
 * refusal) the panel shows the server's latest.
 */
export default function EntryPanel({ week, target, onClose }: Props) {
  const panel = useRef<HTMLElement>(null)
  const [editing, setEditing] = useState<number | null>(null)

  const cellEntries = target.projectId === undefined ? [] : week.entries.filter((e) =>
    e.date === target.date && e.projectId === target.projectId && e.taskId === target.taskId)
  const editableDays = week.days.filter((d) => d.editable).map((d) => d.date)
  const row = week.rows.find((r) => r.projectId === target.projectId && r.taskId === target.taskId)
  const title = row ? `${row.projectCode} · ${row.taskName}` : 'Add time'

  useEffect(() => {
    panel.current?.focus()
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose()
    }
    document.addEventListener('keydown', onKey)
    return () => document.removeEventListener('keydown', onKey)
  }, [onClose])

  return (
    <aside ref={panel} tabIndex={-1} role="dialog" aria-labelledby="panel-title" className="entry-panel">
      <header className="panel-header">
        <h2 id="panel-title">
          {title}{' '}
          <span className="muted">· {formatDay(target.date)}</span>
        </h2>
        <button type="button" className="close" aria-label="Close" onClick={onClose}>✕</button>
      </header>

      {cellEntries.length > 0 && (
        <ul className="cell-entries" aria-label="Entries">
          {cellEntries.map((entry) =>
            editing === entry.id ? (
              <li key={entry.id}>
                <EntryForm
                  target={{
                    kind: 'existing', id: entry.id, version: entry.version, projectId: entry.projectId,
                    projectCode: entry.projectCode, taskId: entry.taskId, taskName: entry.taskName,
                  }}
                  initial={{ projectId: entry.projectId, taskId: entry.taskId, date: entry.date,
                    duration: formatMinutes(entry.minutes), note: entry.note }}
                  days={editableDays}
                  onSaved={onClose}
                  onCancel={() => setEditing(null)}
                />
              </li>
            ) : (
              <EntryLine key={entry.id} entry={entry} onEdit={() => setEditing(entry.id)} />
            ))}
        </ul>
      )}

      {editing === null && (
        <section aria-label="Add time">
          {cellEntries.length > 0 && <h3>Add more</h3>}
          <EntryForm
            target={{ kind: 'new' }}
            initial={{ projectId: target.projectId, taskId: target.taskId,
              date: editableDays.includes(target.date) ? target.date : editableDays[0], duration: '', note: '' }}
            days={editableDays}
            onSaved={onClose}
          />
        </section>
      )}
    </aside>
  )
}

/** One entry: its time and note, Edit, and a Delete that asks once more. */
function EntryLine({ entry, onEdit }: { entry: WeekEntry; onEdit: () => void }) {
  const remove = useDeleteEntry()
  const [confirming, setConfirming] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function confirmDelete() {
    setError(null)
    try {
      await remove.mutateAsync({ id: entry.id, version: entry.version })
    } catch (e) {
      setConfirming(false)
      setError(e instanceof ApiError
        ? (e.code === 'stale' ? 'Someone else changed this since you opened it. The latest version is shown now.' : e.detail)
        : "Couldn't reach the server. Try again.")
    }
  }

  return (
    <li className="entry-line">
      <span className="hours">{formatMinutes(entry.minutes)}</span>
      <span className="note">{entry.note || <span className="muted">No note</span>}</span>
      <span className="actions">
        <button type="button" onClick={onEdit} aria-label={`Edit ${formatMinutes(entry.minutes)} entry`}>Edit</button>
        {confirming ? (
          <button type="button" className="danger" disabled={remove.isPending} onClick={() => void confirmDelete()}>
            {remove.isPending ? 'Deleting…' : 'Confirm delete'}
          </button>
        ) : (
          <button type="button" onClick={() => setConfirming(true)} aria-label={`Delete ${formatMinutes(entry.minutes)} entry`}>
            Delete
          </button>
        )}
      </span>
      {error && <p role="alert" className="notice notice-error">{error}</p>}
    </li>
  )
}
