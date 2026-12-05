import { MutationCache, QueryCache, QueryClient } from '@tanstack/react-query'
import { signIn } from '../auth/session'
import { ApiError } from './client'

/** A session that ran out mid-use: send the person to sign in again rather than show errors. */
function onError(error: unknown) {
  if (error instanceof ApiError && error.code === 'signed_out') {
    signIn()
  }
}

/** Our mistakes (4xx) won't fix themselves on a retry; a flaky network (status 0) or a deploy (5xx) might. */
function shouldRetry(failureCount: number, error: unknown) {
  if (error instanceof ApiError && error.status >= 400 && error.status < 500) return false
  return failureCount < 2
}

export function createQueryClient() {
  return new QueryClient({
    queryCache: new QueryCache({ onError }),
    mutationCache: new MutationCache({ onError }),
    defaultOptions: {
      queries: {
        retry: shouldRetry,
        // A week changes when you change it; 30s is plenty, and switching back to the tab refreshes.
        staleTime: 30_000,
        refetchOnWindowFocus: true,
      },
      mutations: { retry: false },
    },
  })
}
