import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { api } from './client'
import type { EntryRequest, EntryUpdate, EntryView, IsoDate, ProjectView, WeekView } from './types'

// Every screen gets its data through these hooks, never by calling fetch itself. Each change says
// which cached data it makes stale, so the screen refreshes from the server instead of guessing.

export const queryKeys = {
  projects: ['projects'] as const,
  weeks: ['week'] as const,
  week: (weekStart: IsoDate, userId?: number) => ['week', userId ?? 'me', weekStart] as const,
}

/** Active projects with their active tasks: what time can be logged against. */
export function useProjects() {
  return useQuery({
    queryKey: queryKeys.projects,
    queryFn: () => api<ProjectView[]>('/api/projects'),
    staleTime: 5 * 60_000, // projects change rarely
  })
}

/** A week: your own, or (admins) someone else's. */
export function useWeek(weekStart: IsoDate, userId?: number) {
  return useQuery({
    queryKey: queryKeys.week(weekStart, userId),
    queryFn: () => api<WeekView>(`/api/weeks/${weekStart}${userId ? `?userId=${userId}` : ''}`),
  })
}

/**
 * After any change to an entry, refetch every cached week: an edit can move an entry from one week to
 * another, and a week's totals, rows and editable days all come from the server.
 */
function useRefreshWeeks() {
  const client = useQueryClient()
  return () => client.invalidateQueries({ queryKey: queryKeys.weeks })
}

export function useCreateEntry() {
  const refresh = useRefreshWeeks()
  return useMutation({
    mutationFn: (entry: EntryRequest) =>
      api<EntryView>('/api/entries', { method: 'POST', body: JSON.stringify(entry) }),
    onSuccess: refresh,
  })
}

export function useUpdateEntry() {
  const refresh = useRefreshWeeks()
  return useMutation({
    mutationFn: ({ id, ...entry }: EntryUpdate & { id: number }) =>
      api<EntryView>(`/api/entries/${id}`, { method: 'PUT', body: JSON.stringify(entry) }),
    // Refresh on failure too: a "stale" error means our copy is out of date.
    onSettled: refresh,
  })
}

export function useDeleteEntry() {
  const refresh = useRefreshWeeks()
  return useMutation({
    mutationFn: ({ id, version }: { id: number; version: number }) =>
      api<void>(`/api/entries/${id}?version=${version}`, { method: 'DELETE' }),
    onSettled: refresh,
  })
}

/**
 * Submits your week. The server answers with the week, now read-only, so it goes straight into the
 * cache. If it refuses (say, already submitted in another tab), refetch: our copy is out of date.
 */
export function useSubmitWeek() {
  const client = useQueryClient()
  return useMutation({
    mutationFn: (weekStart: IsoDate) => api<WeekView>(`/api/weeks/${weekStart}/submit`, { method: 'POST' }),
    onSuccess: (week) => client.setQueryData(queryKeys.week(week.weekStart), week),
    onError: () => client.invalidateQueries({ queryKey: queryKeys.weeks }),
  })
}
