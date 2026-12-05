import { useEffect } from 'react'

/**
 * Page-wide single-key shortcuts. Ignored while typing in a field, while a modifier is held (so the
 * browser's own Ctrl/⌘ shortcuts still work), and whenever `enabled` is false (a panel is open).
 */
export function useShortcuts(handlers: Record<string, () => void>, enabled: boolean) {
  useEffect(() => {
    if (!enabled) return
    const onKey = (e: KeyboardEvent) => {
      if (e.defaultPrevented || e.ctrlKey || e.metaKey || e.altKey || isTyping(e.target)) return
      const handler = handlers[e.key]
      if (handler) {
        e.preventDefault() // e.g. "/" shouldn't also be typed into the box it focuses
        handler()
      }
    }
    document.addEventListener('keydown', onKey)
    return () => document.removeEventListener('keydown', onKey)
  }, [handlers, enabled])
}

function isTyping(target: EventTarget | null): boolean {
  if (!(target instanceof HTMLElement)) return false
  return target.isContentEditable || ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName)
}
