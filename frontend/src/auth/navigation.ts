// Full-page navigation, in one place so tests can replace it (jsdom can't change pages).
export function goTo(url: string): void {
  window.location.assign(url)
}

/** Removes ?signin_error / ?signed_out from the address bar once they've been shown. */
export function clearAuthParams(): void {
  const url = new URL(window.location.href)
  url.searchParams.delete('signin_error')
  url.searchParams.delete('signed_out')
  window.history.replaceState(null, '', url.pathname + url.search + url.hash)
}
