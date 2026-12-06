/// <reference types="vitest/config" />
import react from '@vitejs/plugin-react'
import { defineConfig, type ProxyOptions } from 'vite'

// In dev, the Vite server on :5173 forwards API, login and health calls to Spring Boot on :8080,
// so the browser sees one origin, exactly as it does in production.
//
// The proxy sends the backend its own address as the host, so the backend would build the sign-in
// return address and its redirects for :8080 and the browser would leave Vite after signing in.
// Passing the browser's host along as X-Forwarded-Host (which Spring trusts locally) keeps it on :5173.
const backend: ProxyOptions = {
  target: 'http://localhost:8080',
  configure: (proxy) => {
    proxy.on('proxyReq', (proxyReq, req) => {
      if (req.headers.host) proxyReq.setHeader('X-Forwarded-Host', req.headers.host)
    })
  },
}

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': backend,
      '/actuator': backend,
      '/oauth2': backend,
      '/login': backend,
      '/logout': backend,
    },
  },
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
  },
})
