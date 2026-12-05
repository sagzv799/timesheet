/** What stopping would log: whole minutes, at least one, rounded up to 15 (as the server does). */
export function rounded(seconds: number): number {
  const minutes = Math.max(1, Math.ceil(seconds / 60))
  return Math.ceil(minutes / 15) * 15
}

/** 2712 → "0:45:12" */
export function clock(seconds: number): string {
  const h = Math.floor(seconds / 3600)
  const m = Math.floor((seconds % 3600) / 60)
  const s = seconds % 60
  return `${h}:${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`
}

/** 2712 → "45 minutes", for screen readers. */
export function spoken(seconds: number): string {
  const h = Math.floor(seconds / 3600)
  const m = Math.floor((seconds % 3600) / 60)
  return h > 0 ? `${h} hours ${m} minutes` : `${m} minutes`
}
