import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { api } from './client'
import { queryKeys } from './timesheet'
import type { EntryView, IsoDate } from './types'

/** Your running timer. `now` is the server's clock when it answered, to allow for a wrong clock here. */
export interface TimerView {
  projectId: number
  projectCode: string
  projectName: string
  taskId: number
  taskName: string
  note: string
  startedAt: string
  now: string
}

/** The timer, plus how far this device's clock is behind the server's, measured when it arrived. */
export type Timer = TimerView & { clockOffsetMs: number }

function withOffset(timer: TimerView): Timer {
  return { ...timer, clockOffsetMs: Date.parse(timer.now) - Date.now() }
}

export const timerKey = ['timer'] as const

/** The running timer, or null. It lives on the server, so it survives reloads and other tabs. */
export function useTimer() {
  return useQuery({
    queryKey: timerKey,
    queryFn: async () => {
      const timer = await api<TimerView | undefined>('/api/timer')
      return timer ? withOffset(timer) : null
    },
  })
}

export function useStartTimer() {
  const client = useQueryClient()
  return useMutation({
    mutationFn: (start: { projectId: number; taskId: number; note: string }) =>
      api<TimerView>('/api/timer', { method: 'POST', body: JSON.stringify(start) }),
    onSuccess: (timer) => client.setQueryData(timerKey, withOffset(timer)),
    onError: () => client.invalidateQueries({ queryKey: timerKey }), // e.g. started in another tab
  })
}

/** Logs the timer as an entry on `date` (the day it started, here). `duration` overrides the elapsed time. */
export function useStopTimer() {
  const client = useQueryClient()
  return useMutation({
    mutationFn: (stop: { date: IsoDate; duration?: string }) =>
      api<EntryView>('/api/timer/stop', { method: 'POST', body: JSON.stringify(stop) }),
    onSuccess: () => {
      client.setQueryData(timerKey, null)
      void client.invalidateQueries({ queryKey: queryKeys.weeks })
    },
    onError: () => client.invalidateQueries({ queryKey: timerKey }),
  })
}

export function useDiscardTimer() {
  const client = useQueryClient()
  return useMutation({
    mutationFn: () => api<void>('/api/timer', { method: 'DELETE' }),
    onSettled: () => client.invalidateQueries({ queryKey: timerKey }),
  })
}
