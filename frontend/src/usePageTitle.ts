import { useEffect } from 'react'

/**
 * The browser tab's title: most specific first ("7 – 13 Dec 2026 · Timesheet"). Screen readers announce
 * it when the page changes, and it tells tabs and history entries apart.
 */
export function usePageTitle(...parts: (string | null | undefined | false)[]) {
  const title = [...parts.filter(Boolean), 'Timesheet'].join(' · ')
  useEffect(() => {
    document.title = title
  }, [title])
}
