import { defineConfig, devices } from '@playwright/test'
import { defineBddConfig } from 'playwright-bdd'

// The scenarios live in features/*.feature; bddgen turns them into Playwright tests in .features-gen/.
const testDir = defineBddConfig({
  features: 'features/*.feature',
  steps: ['steps/*.ts'],
  missingSteps: 'fail-on-gen',
})

/**
 * End-to-end tests against the running app (`docker compose up`): real browser, real sign-in through
 * Keycloak, real API and database. Point them elsewhere with E2E_BASE_URL and KEYCLOAK_URL.
 */
export default defineConfig({
  testDir,
  timeout: 60_000,
  expect: { timeout: 10_000 },
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  retries: process.env.CI ? 1 : 0,
  workers: process.env.CI ? 2 : undefined,
  reporter: process.env.CI
    ? [['list'], ['html', { open: 'never' }], ['github']]
    : [['list'], ['html', { open: 'never' }]],
  use: {
    baseURL: process.env.E2E_BASE_URL ?? 'http://localhost:8080',
    locale: 'en-GB',
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
    video: 'retain-on-failure',
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
})
