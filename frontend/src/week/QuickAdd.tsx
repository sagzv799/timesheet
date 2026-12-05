import { useId, useMemo, useRef, useState, type KeyboardEvent, type RefObject } from 'react'
import { ApiError } from '../api/client'
import { useCreateEntry, useProjects } from '../api/timesheet'
import type { IsoDate, WeekView } from '../api/types'
import { formatDay, formatMinutes } from '../dates'
import { parseQuickEntry, suggest, type QuickContext } from './quickAddParser'

/**
 * One line, one entry: "acme/dev 1.5 fixed login bug", Enter. The box clears and keeps focus, so the
 * next entry can be typed straight away. A preview underneath says exactly what Enter will log.
 *
 * Keyboard: ↑/↓ move through suggestions, Tab completes, Esc closes the list, Enter saves.
 */
export default function QuickAdd({ week, today, inputRef }: {
  week: WeekView
  today: IsoDate
  /** Lets the page focus the box (the "/" and "n" shortcuts). */
  inputRef?: RefObject<HTMLInputElement | null>
}) {
  const ids = { input: useId(), list: useId(), help: useId() }
  const ownRef = useRef<HTMLInputElement>(null)
  const input = inputRef ?? ownRef
  const projects = useProjects()
  const create = useCreateEntry()

  const [text, setText] = useState('')
  const [listOpen, setListOpen] = useState(false)
  const [active, setActive] = useState(0)
  const [error, setError] = useState<string | null>(null)
  const [logged, setLogged] = useState<string | null>(null)

  const ctx: QuickContext = useMemo(() => ({
    projects: projects.data ?? [],
    weekStart: week.weekStart,
    editableDays: week.days.filter((d) => d.editable).map((d) => d.date),
    today,
  }), [projects.data, week, today])

  const suggestions = useMemo(() => (listOpen ? suggest(text, ctx) : { start: 0, items: [] }), [text, ctx, listOpen])
  const showList = suggestions.items.length > 0
  const parsed = text.trim() ? parseQuickEntry(text, ctx) : null

  function complete(index: number) {
    const item = suggestions.items[index]
    if (!item) return
    // A task completes the word, so move on to the duration; a project waits for its task.
    setText(text.slice(0, suggestions.start) + item.completion + (item.completion.endsWith('/') ? '' : ' '))
    setActive(0)
    input.current?.focus()
  }

  async function save() {
    setLogged(null)
    const result = parseQuickEntry(text, ctx)
    if (!result.ok) {
      setError(result.error)
      return
    }
    const { label, ...entry } = result.entry
    try {
      const saved = await create.mutateAsync(entry)
      setText('')
      setError(null)
      setListOpen(false)
      setLogged(`Logged ${formatMinutes(saved.minutes)} on ${formatDay(saved.date)} to ${label}.`)
      input.current?.focus()
    } catch (e) {
      setError(e instanceof ApiError ? e.detail : "Couldn't reach the server. Try again.")
    }
  }

  function onKeyDown(e: KeyboardEvent<HTMLInputElement>) {
    if (showList && (e.key === 'ArrowDown' || e.key === 'ArrowUp')) {
      e.preventDefault()
      const n = suggestions.items.length
      setActive((i) => (e.key === 'ArrowDown' ? (i + 1) % n : (i - 1 + n) % n))
    } else if (showList && e.key === 'Tab') {
      e.preventDefault()
      complete(active)
    } else if (e.key === 'Escape' && showList) {
      e.preventDefault()
      setListOpen(false)
    } else if (e.key === 'Enter') {
      e.preventDefault()
      void save()
    }
  }

  return (
    <div className="quick-add">
      <label htmlFor={ids.input} className="visually-hidden">Quick add</label>
      <input
        ref={input}
        id={ids.input}
        role="combobox"
        aria-autocomplete="list"
        aria-expanded={showList}
        aria-controls={ids.list}
        aria-activedescendant={showList ? `${ids.list}-${active}` : undefined}
        aria-describedby={ids.help}
        autoComplete="off"
        spellCheck={false}
        placeholder="Quick add: acme/dev 1.5 fixed login bug"
        value={text}
        // Read-only, not disabled, while saving: browsers take focus away from a disabled field, and the
        // whole point is to type the next line straight after this one.
        readOnly={create.isPending}
        aria-busy={create.isPending}
        onChange={(e) => {
          setText(e.target.value)
          setListOpen(true)
          setActive(0)
          setError(null)
          setLogged(null)
        }}
        onKeyDown={onKeyDown}
        onBlur={() => setListOpen(false)}
      />
      {showList && (
        <ul id={ids.list} role="listbox" aria-label="Suggestions" className="quick-suggestions">
          {suggestions.items.map((item, i) => (
            <li
              key={item.completion}
              id={`${ids.list}-${i}`}
              role="option"
              aria-selected={i === active}
              // mousedown, not click: the input would lose focus (and close the list) before a click lands
              onMouseDown={(e) => {
                e.preventDefault()
                complete(i)
              }}
            >
              <span className="code">{item.completion}</span> <span className="muted">{item.label}</span>
            </li>
          ))}
        </ul>
      )}

      <p id={ids.help} className="quick-help">
        {parsed?.ok ? (
          <span className="preview">
            Enter logs <strong>{parsed.entry.duration}</strong> on {formatDay(parsed.entry.date)} to {parsed.entry.label}
            {parsed.entry.note && <> · “{parsed.entry.note}”</>}
          </span>
        ) : parsed && !error ? (
          <span className="muted">{parsed.error}</span>
        ) : !error && !logged ? (
          <span className="muted">[day] project/task time [note]. ↑↓ choose, Tab completes, Enter saves.</span>
        ) : null}
      </p>
      {error && <p role="alert" className="notice notice-error">{error}</p>}
      {logged && <p role="status" className="quick-logged">{logged}</p>}
    </div>
  )
}
