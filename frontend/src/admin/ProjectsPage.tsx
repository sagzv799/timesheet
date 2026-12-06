import { useState, type FormEvent } from 'react'
import {
  useAddTask, useAllProjects, useArchiveProject, useArchiveTask, useCreateProject, useRenameTask, useUpdateProject,
  type ProjectFields,
} from '../api/admin'
import type { ProjectView, TaskView } from '../api/types'
import AdminNav from './AdminNav'
import ErrorNotice from './ErrorNotice'
import { usePageTitle } from '../usePageTitle'
import './admin.css'

/**
 * What time can be logged against. Projects and tasks are archived, never deleted: logged time keeps
 * pointing at them, and archiving only stops new time being logged.
 */
export default function ProjectsPage() {
  const projects = useAllProjects()
  usePageTitle('Projects', 'Admin')
  const [showArchived, setShowArchived] = useState(false)
  const shown = projects.data?.filter((p) => showArchived || !p.archived) ?? []
  const archivedCount = projects.data?.filter((p) => p.archived).length ?? 0

  return (
    <section aria-labelledby="projects-title" className="admin">
      <AdminNav />
      <header className="admin-header">
        <h1 id="projects-title">Projects</h1>
        {archivedCount > 0 && (
          <label className="toggle">
            <input type="checkbox" checked={showArchived} onChange={(e) => setShowArchived(e.target.checked)} />
            Show archived ({archivedCount})
          </label>
        )}
      </header>
      <NewProject />
      {projects.isPending && <p role="status">Loading…</p>}
      <ErrorNotice error={projects.error} fallback="Couldn't load projects." />
      {projects.data?.length === 0 && (
        <p className="muted">No projects yet. Create the first one, then add its tasks: people log time against a project and task.</p>
      )}
      {shown.map((p) => <ProjectCard key={p.id} project={p} />)}
    </section>
  )
}

function NewProject() {
  const create = useCreateProject()
  const [open, setOpen] = useState(false)
  const [code, setCode] = useState('')
  const [fields, setFields] = useState<ProjectFields>({ name: '', client: '', billable: true })

  if (!open) {
    return <p><button type="button" className="primary" onClick={() => setOpen(true)}>New project</button></p>
  }
  const submit = (e: FormEvent) => {
    e.preventDefault()
    create.mutate({ code: code.trim(), ...fields, name: fields.name.trim(), client: fields.client.trim() }, {
      onSuccess: () => {
        setOpen(false)
        setCode('')
        setFields({ name: '', client: '', billable: true })
      },
    })
  }
  return (
    <form className="admin-card entry-form" onSubmit={submit} aria-label="New project">
      <h2>New project</h2>
      <div className="field">
        <label htmlFor="new-code">Code</label>
        <input id="new-code" required autoFocus maxLength={20} pattern="[A-Za-z0-9][A-Za-z0-9\-]{1,19}"
          title="2 to 20 letters, digits or dashes" aria-describedby="new-code-hint"
          value={code} onChange={(e) => setCode(e.target.value.toUpperCase())} />
        <small id="new-code-hint" className="muted">
          A short, unique tag people type when logging time, like ACME in <code>acme/dev 1.5</code>. 2 to 20
          letters, digits or dashes. It can't be changed later.
        </small>
      </div>
      <Fields idPrefix="new" fields={fields} onChange={setFields} />
      <ErrorNotice error={create.error} />
      <div className="form-actions">
        <button type="submit" className="primary" disabled={create.isPending}>{create.isPending ? 'Saving…' : 'Create project'}</button>
        <button type="button" onClick={() => { create.reset(); setOpen(false) }}>Cancel</button>
      </div>
    </form>
  )
}

function Fields({ idPrefix, fields, onChange }: { idPrefix: string; fields: ProjectFields; onChange: (f: ProjectFields) => void }) {
  return (
    <>
      <div className="field">
        <label htmlFor={`${idPrefix}-name`}>Name</label>
        <input id={`${idPrefix}-name`} required maxLength={100} value={fields.name} aria-describedby={`${idPrefix}-name-hint`}
          onChange={(e) => onChange({ ...fields, name: e.target.value })} />
        <small id={`${idPrefix}-name-hint`} className="muted">
          What the work is, like "Website rebuild". People see it next to the code when they pick a project.
        </small>
      </div>
      <div className="field">
        <label htmlFor={`${idPrefix}-client`}>Client</label>
        <input id={`${idPrefix}-client`} required maxLength={100} value={fields.client} aria-describedby={`${idPrefix}-client-hint`}
          onChange={(e) => onChange({ ...fields, client: e.target.value })} />
        <small id={`${idPrefix}-client-hint`} className="muted">
          Who the work is for, like "Acme Corp". For internal work, use the firm's own name. It's a column in
          the CSV export used for billing.
        </small>
      </div>
      <div className="field">
        <label className="toggle">
          <input type="checkbox" checked={fields.billable} aria-describedby={`${idPrefix}-billable-hint`}
            onChange={(e) => onChange({ ...fields, billable: e.target.checked })} />
          Billable
        </label>
        <small id={`${idPrefix}-billable-hint`} className="muted">
          Untick for time the client isn't charged for, like internal work or training. The CSV export marks
          each line billable or not.
        </small>
      </div>
    </>
  )
}

function ProjectCard({ project }: { project: ProjectView }) {
  const update = useUpdateProject()
  const archive = useArchiveProject()
  const [editing, setEditing] = useState(false)
  const [fields, setFields] = useState<ProjectFields>(project)
  const titleId = `project-${project.id}`

  const save = (e: FormEvent) => {
    e.preventDefault()
    update.mutate({ id: project.id, name: fields.name.trim(), client: fields.client.trim(), billable: fields.billable }, {
      onSuccess: () => setEditing(false),
    })
  }

  return (
    <article aria-labelledby={titleId} className={`admin-card project-card${project.archived ? ' inactive' : ''}`}>
      {editing ? (
        <form className="entry-form" onSubmit={save} aria-label={`Edit ${project.code}`}>
          <h2 id={titleId}><span className="code">{project.code}</span></h2>
          <Fields idPrefix={`edit-${project.id}`} fields={fields} onChange={setFields} />
          <ErrorNotice error={update.error} />
          <div className="form-actions">
            <button type="submit" className="primary" disabled={update.isPending}>{update.isPending ? 'Saving…' : 'Save'}</button>
            <button type="button" onClick={() => { update.reset(); setFields(project); setEditing(false) }}>Cancel</button>
          </div>
        </form>
      ) : (
        <div className="project-head">
          <h2 id={titleId}>
            <span className="code">{project.code}</span> {project.name}
            {project.archived && <span className="pill pill-archived">Archived</span>}
          </h2>
          <p className="muted">{project.client} · {project.billable ? 'Billable' : 'Non-billable'}</p>
          <div className="form-actions">
            {!project.archived && <button type="button" onClick={() => { setFields(project); setEditing(true) }}>Edit</button>}
            <button type="button" disabled={archive.isPending}
              onClick={() => archive.mutate({ id: project.id, archived: !project.archived })}>
              {project.archived ? 'Unarchive' : 'Archive'}
            </button>
          </div>
          <ErrorNotice error={archive.error} />
        </div>
      )}
      <ul className="task-list" aria-label={`${project.code} tasks`}>
        {project.tasks.map((t) => <TaskLine key={t.id} task={t} readOnly={project.archived} />)}
      </ul>
      {!project.archived && <AddTask projectId={project.id} code={project.code} />}
    </article>
  )
}

function TaskLine({ task, readOnly }: { task: TaskView; readOnly: boolean }) {
  const rename = useRenameTask()
  const archive = useArchiveTask()
  const [editing, setEditing] = useState(false)
  const [name, setName] = useState(task.name)

  if (editing) {
    const save = (e: FormEvent) => {
      e.preventDefault()
      rename.mutate({ id: task.id, name: name.trim() }, { onSuccess: () => setEditing(false) })
    }
    return (
      <li>
        <form onSubmit={save} className="inline-form" aria-label={`Rename ${task.name}`}>
          <input aria-label="Task name" required autoFocus maxLength={100} value={name} onChange={(e) => setName(e.target.value)} />
          <button type="submit" disabled={rename.isPending}>Save</button>
          <button type="button" onClick={() => { rename.reset(); setName(task.name); setEditing(false) }}>Cancel</button>
        </form>
        <ErrorNotice error={rename.error} />
      </li>
    )
  }
  return (
    <li className={task.archived ? 'inactive' : undefined}>
      <span>{task.name}{task.archived && <span className="muted"> (archived)</span>}</span>
      {!readOnly && (
        <span className="row-actions">
          {!task.archived && <button type="button" onClick={() => { setName(task.name); setEditing(true) }} aria-label={`Rename ${task.name}`}>Rename</button>}
          <button type="button" disabled={archive.isPending} aria-label={`${task.archived ? 'Unarchive' : 'Archive'} ${task.name}`}
            onClick={() => archive.mutate({ id: task.id, archived: !task.archived })}>
            {task.archived ? 'Unarchive' : 'Archive'}
          </button>
        </span>
      )}
      <ErrorNotice error={archive.error} />
    </li>
  )
}

function AddTask({ projectId, code }: { projectId: number; code: string }) {
  const add = useAddTask()
  const [name, setName] = useState('')
  const submit = (e: FormEvent) => {
    e.preventDefault()
    add.mutate({ projectId, name: name.trim() }, { onSuccess: () => setName('') })
  }
  return (
    <form onSubmit={submit} className="inline-form" aria-label={`Add a task to ${code}`}>
      <input aria-label={`New ${code} task`} placeholder="New task" required maxLength={100} value={name}
        onChange={(e) => setName(e.target.value)} />
      <button type="submit" disabled={!name.trim() || add.isPending}>Add task</button>
      <ErrorNotice error={add.error} />
    </form>
  )
}
