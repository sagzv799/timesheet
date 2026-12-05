import { useEffect, useRef, useState } from 'react'
import { ApiError } from '../api/client'
import { useSubmitWeek } from '../api/timesheet'
import type { WeekView } from '../api/types'
import { dayOfWeek, formatMinutes, formatWeek } from '../dates'

const WEEKDAY_NAMES = ['Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday']

/**
 * "Submit week", for your own open week. Asks first, saying what you're about to hand in: the total,
 * and any weekday (Monday to Friday) you can still change that has nothing logged, since that's the
 * usual mistake. After submitting, the server's answer replaces the week on screen: everything becomes
 * read-only, and only an admin can reopen it.
 */
export default function SubmitWeek({ week }: { week: WeekView }) {
  const submit = useSubmitWeek()
  const [confirming, setConfirming] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [done, setDone] = useState(false)
  const confirmButton = useRef<HTMLButtonElement>(null)

  useEffect(() => {
    if (!confirming) return
    confirmButton.current?.focus()
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setConfirming(false)
    }
    document.addEventListener('keydown', onKey)
    return () => document.removeEventListener('keydown', onKey)
  }, [confirming])

  if (week.status !== 'OPEN') {
    // Keep saying what happened: a refused submit reloads the week, which may now be submitted.
    if (done) return <p role="status" className="quick-logged">Week submitted.</p>
    if (error) return <p role="alert" className="notice notice-error">{error}</p>
    return null
  }

  const emptyWeekdays = week.days
    .filter((d) => dayOfWeek(d.date) < 5 && d.editable && d.minutes === 0)
    .map((d) => WEEKDAY_NAMES[dayOfWeek(d.date)])

  async function confirm() {
    setError(null)
    try {
      await submit.mutateAsync(week.weekStart)
      setDone(true)
      setConfirming(false)
    } catch (e) {
      setConfirming(false)
      setError(e instanceof ApiError ? e.detail : "Couldn't reach the server. Try again.")
    }
  }

  return (
    <div className="submit-week">
      {!confirming && (
        <button type="button" onClick={() => { setError(null); setConfirming(true) }}>
          Submit week…
        </button>
      )}
      {confirming && (
        <div role="alertdialog" aria-labelledby="submit-title" aria-describedby="submit-detail" className="submit-confirm">
          <p id="submit-title">
            <strong>Submit {formatMinutes(week.totalMinutes)} for {formatWeek(week.weekStart)}?</strong>
          </p>
          <div id="submit-detail">
            {week.totalMinutes === 0 && <p className="warning">Nothing is logged this week.</p>}
            {week.totalMinutes > 0 && emptyWeekdays.length > 0 && (
              <p className="warning">{listOf(emptyWeekdays)} {emptyWeekdays.length === 1 ? 'has' : 'have'} no time logged.</p>
            )}
            <p className="muted">Once submitted, only an admin can reopen it.</p>
          </div>
          <div className="form-actions">
            <button ref={confirmButton} type="button" className="primary" disabled={submit.isPending} onClick={() => void confirm()}>
              {submit.isPending ? 'Submitting…' : 'Submit'}
            </button>
            <button type="button" onClick={() => setConfirming(false)}>Cancel</button>
          </div>
        </div>
      )}
      {error && <p role="alert" className="notice notice-error">{error}</p>}
    </div>
  )
}

/** ["Thursday"] → "Thursday"; ["Thursday", "Friday"] → "Thursday and Friday"; three or more with commas. */
function listOf(names: string[]): string {
  return names.length <= 2 ? names.join(' and ') : `${names.slice(0, -1).join(', ')} and ${names[names.length - 1]}`
}
