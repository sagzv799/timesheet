import { useId, useMemo, useState, type FormEvent } from 'react'
import { ApiError } from '../api/client'
import { useCreateEntry, useProjects, useUpdateEntry } from '../api/timesheet'
import type { IsoDate, ProjectView } from '../api/types'
import { formatDay } from '../dates'

export interface EntryFormValues {
  projectId?: number
  taskId?: number
  date: IsoDate
  duration: string
  note: string
}

/** What the form edits: a new entry, or an existing one at a known version. */
export type EntryFormTarget =
  | { kind: 'new' }
  | { kind: 'existing'; id: number; version: number; projectId: number; projectCode: string; taskId: number; taskName: string }

interface Props {
  target: EntryFormTarget
  initial: EntryFormValues
  /** Days the viewer may put time on, in order. */
  days: IsoDate[]
  onSaved: () => void
  onCancel?: () => void
}

/**
 * Adding or changing one entry. The duration is sent as typed ("1.5", "1:30", "90m"): the server reads
 * and rounds it, so there's one set of rules. Whatever the server refuses is shown here in its words.
 */
export default function EntryForm({ target, initial, days, onSaved, onCancel }: Props) {
  const ids = { project: useId(), task: useId(), date: useId(), duration: useId(), note: useId() }
  const projects = useProjects()
  const create = useCreateEntry()
  const update = useUpdateEntry()
  const [values, setValues] = useState<EntryFormValues>(initial)
  const [error, setError] = useState<ApiError | null>(null)

  const options = useMemo(() => projectOptions(projects.data ?? [], target), [projects.data, target])
  const tasks = options.find((p) => p.id === values.projectId)?.tasks ?? []
  const saving = create.isPending || update.isPending

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (values.projectId === undefined || values.taskId === undefined) return
    setError(null)
    const body = {
      projectId: values.projectId, taskId: values.taskId, date: values.date,
      duration: values.duration, note: values.note,
    }
    try {
      if (target.kind === 'existing') {
        await update.mutateAsync({ id: target.id, version: target.version, ...body })
      } else {
        await create.mutateAsync(body)
      }
      onSaved()
    } catch (e) {
      setError(e instanceof ApiError ? e : new ApiError(0, 'network', "Couldn't reach the server. Try again."))
    }
  }

  return (
    <form className="entry-form" onSubmit={(e) => void submit(e)} aria-label={target.kind === 'new' ? 'Add time' : 'Change entry'}>
      {error && <FormError error={error} />}

      <div className="field">
        <label htmlFor={ids.project}>Project</label>
        <select
          id={ids.project}
          value={values.projectId ?? ''}
          required
          onChange={(e) => {
            const projectId = Number(e.target.value)
            const firstTask = options.find((p) => p.id === projectId)?.tasks[0]?.id
            setValues({ ...values, projectId, taskId: firstTask })
          }}
        >
          <option value="" disabled>Choose a project</option>
          {options.map((p) => (
            <option key={p.id} value={p.id}>
              {p.code} · {p.name}{p.archived ? ' (archived)' : ''}
            </option>
          ))}
        </select>
      </div>

      <div className="field">
        <label htmlFor={ids.task}>Task</label>
        <select
          id={ids.task}
          value={values.taskId ?? ''}
          required
          disabled={tasks.length === 0}
          onChange={(e) => setValues({ ...values, taskId: Number(e.target.value) })}
        >
          <option value="" disabled>{tasks.length === 0 ? 'Choose a project first' : 'Choose a task'}</option>
          {tasks.map((t) => (
            <option key={t.id} value={t.id}>{t.name}{t.archived ? ' (archived)' : ''}</option>
          ))}
        </select>
      </div>

      <div className="field">
        <label htmlFor={ids.date}>Day</label>
        <select id={ids.date} value={values.date} onChange={(e) => setValues({ ...values, date: e.target.value })}>
          {days.map((d) => (
            <option key={d} value={d}>{formatDay(d)}</option>
          ))}
        </select>
      </div>

      <div className="field">
        <label htmlFor={ids.duration}>Time</label>
        <input
          id={ids.duration}
          value={values.duration}
          required
          inputMode="decimal"
          placeholder="1.5, 1:30 or 90m"
          aria-describedby={`${ids.duration}-hint`}
          onChange={(e) => setValues({ ...values, duration: e.target.value })}
        />
        <small id={`${ids.duration}-hint`} className="muted">Rounded up to the next 15 minutes.</small>
      </div>

      <div className="field">
        <label htmlFor={ids.note}>Note</label>
        <textarea
          id={ids.note}
          value={values.note}
          maxLength={500}
          rows={2}
          onChange={(e) => setValues({ ...values, note: e.target.value })}
        />
      </div>

      <div className="form-actions">
        <button type="submit" className="primary" disabled={saving}>
          {saving ? 'Saving…' : target.kind === 'new' ? 'Add' : 'Save'}
        </button>
        {onCancel && <button type="button" onClick={onCancel}>Cancel</button>}
      </div>
    </form>
  )
}

/**
 * Active projects and tasks, plus (when editing) the entry's own project and task even if they've
 * been archived since: you can still correct an entry there, you just can't move new time onto it.
 */
function projectOptions(active: ProjectView[], target: EntryFormTarget): ProjectView[] {
  if (target.kind === 'new') return active
  const project = active.find((p) => p.id === target.projectId)
  if (!project) {
    // The whole project has been archived: offer just it and the entry's task.
    return [...active, {
      id: target.projectId, code: target.projectCode, name: '', client: '', billable: true, archived: true,
      tasks: [{ id: target.taskId, name: target.taskName, archived: true }],
    }]
  }
  if (!project.tasks.some((t) => t.id === target.taskId)) {
    // Only the task has been archived.
    return active.map((p) => p === project
      ? { ...p, tasks: [...p.tasks, { id: target.taskId, name: target.taskName, archived: true }] }
      : p)
  }
  return active
}

function FormError({ error }: { error: ApiError }) {
  return (
    <p role="alert" className="notice notice-error">
      {error.code === 'stale'
        ? 'Someone else changed this since you opened it. The latest version is shown now.'
        : error.detail}
    </p>
  )
}
