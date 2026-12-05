import { useEffect, useRef } from 'react'

const SHORTCUTS: [keys: string[], what: string][] = [
  [['/', 'n'], 'Quick add'],
  [['['], 'Previous week'],
  [[']'], 'Next week'],
  [['t'], 'This week'],
  [['s'], 'Start or stop the timer'],
  [['←', '↑', '→', '↓'], 'Move between days and rows in the grid'],
  [['Enter'], 'Open the cell'],
  [['Esc'], 'Close a panel or this list'],
  [['?'], 'Show this list'],
]

/** The list of shortcuts, opened with "?". */
export default function ShortcutsHelp({ onClose }: { onClose: () => void }) {
  const close = useRef<HTMLButtonElement>(null)

  useEffect(() => {
    close.current?.focus()
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose()
    }
    document.addEventListener('keydown', onKey)
    return () => document.removeEventListener('keydown', onKey)
  }, [onClose])

  return (
    <div role="dialog" aria-labelledby="shortcuts-title" className="shortcuts-help">
      <h2 id="shortcuts-title">Keyboard shortcuts</h2>
      <dl>
        {SHORTCUTS.map(([keys, what]) => (
          <div key={what}>
            <dt>{keys.map((k) => <kbd key={k}>{k}</kbd>)}</dt>
            <dd>{what}</dd>
          </div>
        ))}
      </dl>
      <p className="muted">Shortcuts don't fire while you're typing in a field.</p>
      <button ref={close} type="button" onClick={onClose}>Close</button>
    </div>
  )
}
