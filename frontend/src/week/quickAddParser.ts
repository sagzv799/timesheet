import type { IsoDate, ProjectView, TaskView } from '../api/types'
import { addDays, formatDay } from '../dates'

/**
 * The quick-add line: one line of text becomes one entry.
 *
 *     [day] CODE[/task] duration [note...]
 *
 *     acme/dev 1.5 fixed login bug
 *     tue acme/design 2
 *     yesterday internal 45m training
 *
 * - day: mon..sun (two letters or more), "today", "yesterday". A weekday means that day of the week
 *   on screen. Without one: today, if it's in this week and open; otherwise we ask rather than guess.
 * - CODE/task: prefixes, ignoring case; an exact match beats a longer one; spaces and dashes in task
 *   names don't matter. A project with one active task doesn't need the task. Ambiguity is reported.
 * - duration: anything that looks like one. The server reads and rounds it (one set of rules).
 * - note: the rest.
 *
 * Plain functions, no React, so they're tested on their own.
 */

export interface QuickEntry {
  date: IsoDate
  projectId: number
  taskId: number
  duration: string
  note: string
  /** For the preview: "ACME · Development". */
  label: string
}

export type ParseResult = { ok: true; entry: QuickEntry } | { ok: false; error: string }

export interface QuickContext {
  projects: ProjectView[]
  /** Monday of the week on screen. */
  weekStart: IsoDate
  /** Days the person may put time on. */
  editableDays: IsoDate[]
  today: IsoDate
}

const WEEKDAYS = ['monday', 'tuesday', 'wednesday', 'thursday', 'friday', 'saturday', 'sunday']
const DURATION = /^(\d+(\.\d+)?|\.\d+|\d+:\d{2}|\d+h(\d+m?)?|\d+m)$/i

/** Lower-case, no spaces or dashes: "Data migration" and "data-mig" compare as "datamigration"/"datamig". */
const squash = (s: string) => s.toLowerCase().replace(/[\s-]+/g, '')

export function parseQuickEntry(text: string, ctx: QuickContext): ParseResult {
  const tokens = text.trim().split(/\s+/).filter(Boolean)
  if (tokens.length === 0) return fail('Type something like: acme/dev 1.5 fixed login bug')

  // 1. An optional day.
  let date: IsoDate | undefined
  const day = dayFromToken(tokens[0], ctx)
  if (day !== undefined) {
    tokens.shift()
    date = day
  }

  // 2. The project (and task).
  const where = tokens.shift()
  if (!where) return fail('Which project? e.g. acme/dev 1.5')
  const [projectPart, taskPart] = where.split('/', 2)
  const project = pickOne(ctx.projects, projectPart, (p) => p.code, 'project')
  if ('error' in project) return fail(project.error)
  const task = pickTask(project.match, taskPart)
  if ('error' in task) return fail(task.error)

  // 3. The duration.
  const duration = tokens.shift()
  if (!duration) return fail(`How long on ${project.match.code}? e.g. 1.5, 1:30 or 90m`)
  if (!DURATION.test(duration)) return fail(`"${duration}" doesn't look like a duration. Try 1.5, 1:30 or 90m`)

  // 4. The day, if none was given: today, when that makes sense.
  if (date === undefined) {
    if (!ctx.editableDays.includes(ctx.today)) {
      return fail('Start with a day (mon–sun): today isn’t an open day in this week.')
    }
    date = ctx.today
  }
  if (!ctx.editableDays.includes(date)) {
    return fail(`${formatDay(date)} can't be changed (submitted, closed, or not in this week).`)
  }

  return {
    ok: true,
    entry: {
      date, projectId: project.match.id, taskId: task.match.id, duration,
      note: tokens.join(' '), label: `${project.match.code} · ${task.match.name}`,
    },
  }
}

/** A weekday, "today" or "yesterday" → a date; anything else → undefined (it's not a day). */
function dayFromToken(token: string, ctx: QuickContext): IsoDate | undefined {
  const t = token.toLowerCase()
  if (t === 'today') return ctx.today
  if (t === 'yesterday') return addDays(ctx.today, -1)
  if (t.length < 2 || !/^[a-z]+$/.test(t)) return undefined
  const index = WEEKDAYS.findIndex((d) => d.startsWith(t))
  // "t" alone would be ambiguous anyway; with two letters every weekday is unique (mo tu we th fr sa su).
  return index >= 0 && WEEKDAYS.filter((d) => d.startsWith(t)).length === 1 ? addDays(ctx.weekStart, index) : undefined
}

function pickTask(project: ProjectView, prefix: string | undefined): { match: TaskView } | { error: string } {
  const active = project.tasks.filter((t) => !t.archived)
  if (prefix === undefined || prefix === '') {
    if (active.length === 1) return { match: active[0] }
    return { error: `Which ${project.code} task? ${active.map((t) => `${project.code.toLowerCase()}/${slug(t.name)}`).join(', ')}` }
  }
  return pickOne(active, prefix, (t) => t.name, `${project.code} task`)
}

/** Exact match first, then a unique prefix; otherwise say what's wrong. */
function pickOne<T>(items: T[], typed: string, name: (item: T) => string, what: string): { match: T } | { error: string } {
  const key = squash(typed)
  if (!key) return { error: `Which ${what}?` }
  const exact = items.filter((i) => squash(name(i)) === key)
  if (exact.length === 1) return { match: exact[0] }
  const prefixed = items.filter((i) => squash(name(i)).startsWith(key))
  if (prefixed.length === 1) return { match: prefixed[0] }
  if (prefixed.length === 0) return { error: `No ${what} matches "${typed}".` }
  return { error: `"${typed}" could be ${prefixed.map(name).join(' or ')}. Type a bit more.` }
}

/** How a task name is typed: lower case, dashes for spaces. */
export function slug(name: string): string {
  return name.toLowerCase().replace(/\s+/g, '-')
}

function fail(error: string): ParseResult {
  return { ok: false, error }
}

// ---- suggestions -----------------------------------------------------------------------------------

export interface Suggestion {
  /** What the token becomes: "acme/" while choosing a project, "acme/development" for a task. */
  completion: string
  /** What the list shows. */
  label: string
}

/**
 * Suggestions for the word being typed at the end of the line, when that word is the project/task one.
 * Returns the suggestions and where that word starts, so it can be replaced.
 */
export function suggest(text: string, ctx: Pick<QuickContext, 'projects'>): { start: number; items: Suggestion[] } {
  const match = /(\S*)$/.exec(text)!
  const word = match[1]
  const start = match.index
  const before = text.slice(0, start).trim().split(/\s+/).filter(Boolean)
  // Only the first word, or the second after a day, is the project/task word.
  const isWhereWord = before.length === 0 || (before.length === 1 && /^[a-z]+$/i.test(before[0]))
  if (!isWhereWord || word === '' || /^\d/.test(word)) return { start, items: [] }

  const [projectPart, taskPart] = word.split('/', 2)
  if (taskPart === undefined) {
    // Still typing the project.
    const items = ctx.projects
      .filter((p) => squash(p.code).startsWith(squash(projectPart)))
      .map((p) => ({ completion: `${p.code.toLowerCase()}/`, label: `${p.code} · ${p.name}` }))
    return { start, items }
  }
  const project = ctx.projects.find((p) => squash(p.code) === squash(projectPart))
  if (!project) return { start, items: [] }
  const items = project.tasks
    .filter((t) => !t.archived && squash(t.name).startsWith(squash(taskPart)))
    .map((t) => ({ completion: `${project.code.toLowerCase()}/${slug(t.name)}`, label: `${project.code} · ${t.name}` }))
  return { start, items }
}
