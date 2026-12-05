import { useCallback, useEffect, useMemo, useRef, useState, type FormEvent } from 'react'
import { ApiError } from '../api/client'
import { useDiscardTimer, useStartTimer, useStopTimer, useTimer, type Timer } from '../api/timer'
import { useProjects } from '../api/timesheet'
import { formatDay, formatMinutes, today } from '../dates'
import { useShortcuts } from '../week/useShortcuts'
import { clock, rounded, spoken } from './timeFormat'
import './timer.css'

const LAST_USED = 'timesheet.timer.last'

/**
 * The timer, in the header on every page. Start it on a project and task, stop it and the time is
 * logged (rounded up to 15 minutes) on the day it started. `s` starts or stops it.
 */
export default function HeaderTimer() {
  const timer = useTimer()
  const stop = useStopTimer()
  const [starting, setStarting] = useState(false)
  const [logged, setLogged] = useState<string | null>(null)
  const startButton = useRef<HTMLButtonElement>(null)

  const doStop = useCallback((t: Timer, duration?: string) => {
    setLogged(null)
    stop.mutate({ date: today(new Date(t.startedAt)), duration }, {
      onSuccess: (entry) => setLogged(`Logged ${formatMinutes(entry.minutes)} on ${formatDay(entry.date)}`),
    })
  }, [stop])

  const closeForm = useCallback(() => {
    setStarting(false)
    requestAnimationFrame(() => startButton.current?.focus())
  }, [])

  const shortcuts = useMemo(() => ({
    s: () => {
      if (anotherDialogOpen()) return
      if (timer.data) {
        if (!stop.isPending) doStop(timer.data)
      } else if (timer.data === null) {
        stop.reset()
        setLogged(null)
        setStarting(true)
      }
    },
  }), [timer.data, stop, doStop])
  useShortcuts(shortcuts, !starting)

  useEffect(() => {
    if (!logged) return
    const id = setTimeout(() => setLogged(null), 6000)
    return () => clearTimeout(id)
  }, [logged])

  if (timer.data === undefined) return null // loading, or the server is unreachable: no timer to show

  return (
    <div className="header-timer">
      {timer.data ? (
        <Running key={timer.data.startedAt} timer={timer.data} stopping={stop.isPending} stopError={stop.error} onStop={doStop} />
      ) : (
        <>
          <button ref={startButton} type="button" aria-expanded={starting} aria-keyshortcuts="s"
            onClick={() => { setLogged(null); stop.reset(); setStarting(!starting) }}>
            ▶ Start timer
          </button>
          {starting && <StartForm onClose={closeForm} />}
        </>
      )}
      {logged && <span role="status" className="timer-logged">{logged}</span>}
    </div>
  )
}

function Running({ timer, stopping, stopError, onStop }: {
  timer: Timer
  stopping: boolean
  stopError: unknown
  onStop: (t: Timer, duration?: string) => void
}) {
  const seconds = useElapsedSeconds(timer)
  const discard = useDiscardTimer()
  const [confirmDiscard, setConfirmDiscard] = useState(false)
  const [duration, setDuration] = useState('')
  const tooLong = stopError instanceof ApiError && stopError.code === 'timer_too_long'
  const what = `${timer.projectCode} · ${timer.taskName}`

  const logInstead = (e: FormEvent) => {
    e.preventDefault()
    if (duration.trim()) onStop(timer, duration.trim())
  }

  return (
    <>
      <span className="timer-running" title={timer.note || undefined}>
        <span className="timer-dot" aria-hidden="true" />
        <span className="timer-what">{what}</span>
        <span role="timer" aria-label={`Timer for ${what}: ${spoken(seconds)}`} className="timer-clock">{clock(seconds)}</span>
      </span>
      {!tooLong && (
        <button type="button" className="primary" disabled={stopping} aria-keyshortcuts="s"
          onClick={() => onStop(timer)}
          aria-label={`Stop the timer and log ${formatMinutes(rounded(seconds))}`}>
          {stopping ? 'Logging…' : `■ Stop · log ${formatMinutes(rounded(seconds))}`}
        </button>
      )}
      {confirmDiscard ? (
        <span role="group" aria-label="Confirm discarding" className="timer-confirm">
          <span>Throw this time away?</span>
          <button type="button" className="danger" disabled={discard.isPending}
            onClick={() => discard.mutate(undefined, { onSuccess: () => setConfirmDiscard(false) })}>
            Discard
          </button>
          <button type="button" onClick={() => setConfirmDiscard(false)}>Keep it</button>
        </span>
      ) : (
        <button type="button" className="link-button" onClick={() => setConfirmDiscard(true)}>Discard…</button>
      )}
      {tooLong ? (
        <form className="timer-popover" onSubmit={logInstead} aria-label="Log a forgotten timer">
          <p role="alert">{stopError.detail}</p>
          <label htmlFor="timer-instead">Time to log</label>
          <input id="timer-instead" autoFocus placeholder="e.g. 2:30" value={duration}
            onChange={(e) => setDuration(e.target.value)} />
          <button type="submit" className="primary" disabled={!duration.trim() || stopping}>Log it</button>
        </form>
      ) : (
        stopError != null && <span role="alert" className="timer-error">{message(stopError, "Couldn't log the timer.")}</span>
      )}
      {discard.error != null && <span role="alert" className="timer-error">{message(discard.error, "Couldn't discard the timer.")}</span>}
    </>
  )
}

function StartForm({ onClose }: { onClose: () => void }) {
  const projects = useProjects()
  const start = useStartTimer()
  const options = projects.data ?? []
  // Starts on whatever was timed last, if it can still be logged against; chosen values replace it.
  const [chosen, setChosen] = useState<{ projectId?: number; taskId?: number } | null>(null)
  const [note, setNote] = useState('')
  const [last] = useState(readLastUsed)
  const lastStillThere = options.some((p) => p.id === last?.projectId && p.tasks.some((t) => t.id === last?.taskId))
  const { projectId, taskId } = chosen ?? (lastStillThere && last ? last : {})
  const tasks = options.find((p) => p.id === projectId)?.tasks ?? []

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose()
    }
    document.addEventListener('keydown', onKey)
    return () => document.removeEventListener('keydown', onKey)
  }, [onClose])

  const submit = (e: FormEvent) => {
    e.preventDefault()
    if (projectId === undefined || taskId === undefined) return
    start.mutate({ projectId, taskId, note: note.trim() }, {
      onSuccess: () => {
        localStorage.setItem(LAST_USED, JSON.stringify({ projectId, taskId }))
        onClose()
      },
    })
  }

  return (
    <form className="timer-popover" role="dialog" aria-label="Start a timer" onSubmit={submit}>
      <label htmlFor="timer-project">Project</label>
      <select id="timer-project" autoFocus required value={projectId ?? ''}
        onChange={(e) => {
          const id = Number(e.target.value)
          setChosen({ projectId: id, taskId: options.find((p) => p.id === id)?.tasks[0]?.id })
        }}>
        <option value="" disabled>{projects.isPending ? 'Loading…' : 'Choose a project'}</option>
        {options.map((p) => <option key={p.id} value={p.id}>{p.code} · {p.name}</option>)}
      </select>
      <label htmlFor="timer-task">Task</label>
      <select id="timer-task" required disabled={tasks.length === 0} value={taskId ?? ''}
        onChange={(e) => setChosen({ projectId, taskId: Number(e.target.value) })}>
        <option value="" disabled>{tasks.length === 0 ? 'Choose a project first' : 'Choose a task'}</option>
        {tasks.map((t) => <option key={t.id} value={t.id}>{t.name}</option>)}
      </select>
      <label htmlFor="timer-note">Note <span className="muted">(optional)</span></label>
      <input id="timer-note" maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} />
      {start.error != null && <p role="alert" className="notice notice-error">{message(start.error, "Couldn't start the timer.")}</p>}
      <div className="form-actions">
        <button type="submit" className="primary" disabled={taskId === undefined || start.isPending}>
          {start.isPending ? 'Starting…' : 'Start'}
        </button>
        <button type="button" onClick={onClose}>Cancel</button>
      </div>
    </form>
  )
}

/** Seconds since the timer started, ticking. Allows for this device's clock being wrong. */
function useElapsedSeconds(timer: Timer): number {
  const compute = useCallback(
    () => Math.max(0, Math.floor((Date.now() + timer.clockOffsetMs - Date.parse(timer.startedAt)) / 1000)),
    [timer.clockOffsetMs, timer.startedAt],
  )
  const [seconds, setSeconds] = useState(compute)
  useEffect(() => {
    const id = setInterval(() => setSeconds(compute()), 1000)
    return () => clearInterval(id)
  }, [compute])
  return seconds
}

function message(error: unknown, fallback: string): string {
  return error instanceof ApiError ? error.detail : fallback
}

function readLastUsed(): { projectId: number; taskId: number } | null {
  try {
    return JSON.parse(localStorage.getItem(LAST_USED) ?? 'null')
  } catch {
    return null
  }
}

/** The week's entry panel or the shortcuts list is open: `s` belongs to them, not the timer. */
function anotherDialogOpen(): boolean {
  return document.querySelector('[role="dialog"], [role="alertdialog"]') !== null
}
