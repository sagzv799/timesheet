import { ApiError } from '../api/client'

/** The server's explanation of a refusal, or a generic one. */
export default function ErrorNotice({ error, fallback = 'Something went wrong. Try again.' }: {
  error: unknown
  fallback?: string
}) {
  if (!error) return null
  return (
    <p role="alert" className="notice notice-error">
      {error instanceof ApiError ? error.detail : fallback}
    </p>
  )
}
