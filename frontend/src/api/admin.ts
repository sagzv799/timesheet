import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { api } from './client'
import { queryKeys } from './timesheet'
import type { Role } from '../auth/session'
import type { IsoDate, ProjectView, TaskView, TimesheetStatus, WeekView } from './types'

// The admin API (everything under /api/admin). The server refuses all of it to members; the screens
// are only shown to admins, but that's a convenience, not the protection.

export type { Role }

export interface WeekCell {
  weekStart: IsoDate
  status: TimesheetStatus
  submittedAt: string | null
  minutes: number
  hours: number
  /** The week is over and still not submitted. */
  overdue: boolean
}

export interface PersonRow {
  userId: number
  name: string
  email: string
  active: boolean
  weeks: WeekCell[]
  totalMinutes: number
  totalHours: number
  overdueWeeks: number
}

export interface Overview {
  from: IsoDate
  to: IsoDate
  weeks: IsoDate[]
  people: PersonRow[]
  weekTotals: number[]
  totalMinutes: number
  totalHours: number
}

export interface Person {
  id: number
  name: string
  email: string
  role: Role
  active: boolean
  createdAt: string
}

export interface Lock {
  lockedThrough: IsoDate | null
  lockedBy: string | null
  lockedAt: string | null
}

export interface ProjectFields {
  name: string
  client: string
  billable: boolean
}

export const adminKeys = {
  all: ['admin'] as const,
  overview: (from: IsoDate, to: IsoDate) => ['admin', 'overview', from, to] as const,
  people: ['admin', 'people'] as const,
  projects: ['admin', 'projects'] as const,
  lock: ['admin', 'lock'] as const,
}

export function exportUrl(from: IsoDate, to: IsoDate): string {
  return `/api/admin/export.csv?from=${from}&to=${to}`
}

export function useOverview(from: IsoDate, to: IsoDate) {
  return useQuery({
    queryKey: adminKeys.overview(from, to),
    queryFn: () => api<Overview>(`/api/admin/overview?from=${from}&to=${to}`),
  })
}

/** Reopens a submitted week so its owner can fix it. The reason is kept in the audit trail. */
export function useReopenWeek(userId: number, weekStart: IsoDate) {
  const client = useQueryClient()
  return useMutation({
    mutationFn: (reason: string) =>
      api<WeekView>(`/api/admin/weeks/${weekStart}/reopen?userId=${userId}`, {
        method: 'POST',
        body: JSON.stringify({ reason }),
      }),
    onSuccess: (week) => {
      client.setQueryData(queryKeys.week(weekStart, userId), week)
      void client.invalidateQueries({ queryKey: adminKeys.all })
    },
    onError: () => client.invalidateQueries({ queryKey: queryKeys.week(weekStart, userId) }),
  })
}

// ---- people ----

export function usePeople() {
  return useQuery({ queryKey: adminKeys.people, queryFn: () => api<Person[]>('/api/admin/people') })
}

export type PersonChange = { id: number } & ({ role: Role } | { active: boolean })

export function useChangePerson() {
  const client = useQueryClient()
  return useMutation({
    mutationFn: (change: PersonChange) =>
      'role' in change
        ? api<Person>(`/api/admin/people/${change.id}/role`, { method: 'PUT', body: JSON.stringify({ role: change.role }) })
        : api<Person>(`/api/admin/people/${change.id}/${change.active ? 'activate' : 'deactivate'}`, { method: 'POST' }),
    onSettled: () => client.invalidateQueries({ queryKey: adminKeys.all }),
  })
}

// ---- lock date ----

export function useLock() {
  return useQuery({ queryKey: adminKeys.lock, queryFn: () => api<Lock>('/api/admin/lock') })
}

function useRefreshAfterLock() {
  const client = useQueryClient()
  return () => {
    void client.invalidateQueries({ queryKey: adminKeys.lock })
    void client.invalidateQueries({ queryKey: queryKeys.weeks }) // which days are editable changes
  }
}

export function useSetLock() {
  const refresh = useRefreshAfterLock()
  return useMutation({
    mutationFn: (lock: { lockedThrough: IsoDate; reason: string }) =>
      api<Lock>('/api/admin/lock', { method: 'PUT', body: JSON.stringify(lock) }),
    onSettled: refresh,
  })
}

export function useClearLock() {
  const refresh = useRefreshAfterLock()
  return useMutation({
    mutationFn: (reason: string) =>
      api<void>(`/api/admin/lock${reason ? `?reason=${encodeURIComponent(reason)}` : ''}`, { method: 'DELETE' }),
    onSettled: refresh,
  })
}

// ---- projects and tasks ----

/** Every project, archived ones included, with all their tasks. */
export function useAllProjects() {
  return useQuery({ queryKey: adminKeys.projects, queryFn: () => api<ProjectView[]>('/api/admin/projects') })
}

function useRefreshProjects() {
  const client = useQueryClient()
  return () => {
    void client.invalidateQueries({ queryKey: adminKeys.projects })
    void client.invalidateQueries({ queryKey: queryKeys.projects }) // what time can be logged against
  }
}

export function useCreateProject() {
  const refresh = useRefreshProjects()
  return useMutation({
    mutationFn: (project: ProjectFields & { code: string }) =>
      api<ProjectView>('/api/admin/projects', { method: 'POST', body: JSON.stringify(project) }),
    onSuccess: refresh,
  })
}

export function useUpdateProject() {
  const refresh = useRefreshProjects()
  return useMutation({
    mutationFn: ({ id, ...fields }: ProjectFields & { id: number }) =>
      api<ProjectView>(`/api/admin/projects/${id}`, { method: 'PUT', body: JSON.stringify(fields) }),
    onSuccess: refresh,
  })
}

export function useArchiveProject() {
  const refresh = useRefreshProjects()
  return useMutation({
    mutationFn: ({ id, archived }: { id: number; archived: boolean }) =>
      api<ProjectView>(`/api/admin/projects/${id}/${archived ? 'archive' : 'unarchive'}`, { method: 'POST' }),
    onSettled: refresh,
  })
}

export function useAddTask() {
  const refresh = useRefreshProjects()
  return useMutation({
    mutationFn: ({ projectId, name }: { projectId: number; name: string }) =>
      api<TaskView>(`/api/admin/projects/${projectId}/tasks`, { method: 'POST', body: JSON.stringify({ name }) }),
    onSuccess: refresh,
  })
}

export function useRenameTask() {
  const refresh = useRefreshProjects()
  return useMutation({
    mutationFn: ({ id, name }: { id: number; name: string }) =>
      api<TaskView>(`/api/admin/tasks/${id}`, { method: 'PUT', body: JSON.stringify({ name }) }),
    onSuccess: refresh,
  })
}

export function useArchiveTask() {
  const refresh = useRefreshProjects()
  return useMutation({
    mutationFn: ({ id, archived }: { id: number; archived: boolean }) =>
      api<TaskView>(`/api/admin/tasks/${id}/${archived ? 'archive' : 'unarchive'}`, { method: 'POST' }),
    onSettled: refresh,
  })
}
