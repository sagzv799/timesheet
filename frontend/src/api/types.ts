// The API's JSON, as TypeScript. Mirrors the backend's records one to one (WeekView, EntryViews,
// ProjectViews); dates are ISO strings ("2026-12-07"), instants are ISO timestamps.

/** A calendar date, "YYYY-MM-DD". No time zone: Tuesday's hours are Tuesday's. */
export type IsoDate = string

export type TimesheetStatus = 'OPEN' | 'SUBMITTED'

export interface TaskView {
  id: number
  name: string
  archived: boolean
}

export interface ProjectView {
  id: number
  code: string
  name: string
  client: string
  billable: boolean
  archived: boolean
  tasks: TaskView[]
}

export interface WeekDay {
  date: IsoDate
  minutes: number
  hours: number
  locked: boolean
  /** Whether the signed-in viewer may add, change or delete time on this day (the server decides). */
  editable: boolean
}

/** One line of the weekly grid: a project + task, minutes per day Monday to Sunday. */
export interface WeekRow {
  projectId: number
  projectCode: string
  taskId: number
  taskName: string
  days: number[]
  minutes: number
  hours: number
}

export interface ProjectTotal {
  projectId: number
  code: string
  name: string
  billable: boolean
  minutes: number
  hours: number
}

export interface WeekEntry {
  id: number
  date: IsoDate
  projectId: number
  projectCode: string
  taskId: number
  taskName: string
  minutes: number
  hours: number
  note: string
  version: number
}

export interface WeekView {
  weekStart: IsoDate
  weekEnd: IsoDate
  person: { id: number; name: string }
  status: TimesheetStatus
  submittedAt: string | null
  reopenedAt: string | null
  lockedThrough: IsoDate | null
  days: WeekDay[]
  rows: WeekRow[]
  projects: ProjectTotal[]
  totalMinutes: number
  totalHours: number
  entries: WeekEntry[]
}

/** What the server returns after saving an entry. */
export interface EntryView {
  id: number
  userId: number
  projectId: number
  taskId: number
  date: IsoDate
  minutes: number
  hours: number
  note: string
  version: number
}

/** Logging time. {@code duration} is text as typed ("1.5", "1:30", "90m"); the server reads and rounds it. */
export interface EntryRequest {
  projectId: number
  taskId: number
  date: IsoDate
  duration: string
  note?: string
}

/** Changing an entry: the version it was based on, so a stale copy is refused instead of overwriting. */
export interface EntryUpdate extends EntryRequest {
  version: number
}
