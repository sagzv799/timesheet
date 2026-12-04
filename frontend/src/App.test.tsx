import { render, screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import App from './App'

function mockFetch(response: Promise<Response>) {
  vi.spyOn(globalThis, 'fetch').mockReturnValue(response)
}

describe('App', () => {
  it('shows the backend as up when the health check says UP', async () => {
    mockFetch(Promise.resolve(new Response(JSON.stringify({ status: 'UP' }), { status: 200 })))
    render(<App />)
    expect(await screen.findByText('Backend: up')).toBeInTheDocument()
  })

  it('shows the backend as unreachable when the call fails', async () => {
    mockFetch(Promise.reject(new TypeError('network down')))
    render(<App />)
    expect(await screen.findByText('Backend: unreachable')).toBeInTheDocument()
  })
})
