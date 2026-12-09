import { expect } from '@playwright/test'
import type { World } from '../support/world'
import { Then, When } from './fixtures'

// The timer in the header. A row is written "Project/Task", like "Apollo/Development".

When('I start the timer on {string}', async ({ world }, row: string) => {
  await startTimer(world, row)
})

When('I start the timer on {string} with the note {string}', async ({ world }, row: string, note: string) => {
  await startTimer(world, row, note)
})

Then('the timer is running for {string}', async ({ world }, row: string) => {
  const [alias, task] = row.split('/')
  await expect(world.page.getByRole('timer', { name: `Timer for ${world.projectCode(alias)} · ${task}` })).toBeVisible()
})

When('I stop the timer', async ({ world }) => {
  await world.page.getByRole('button', { name: /^Stop the timer and log/ }).click()
})

When('I discard the timer', async ({ world }) => {
  await world.page.getByRole('button', { name: 'Discard…' }).click()
  await world.page.getByRole('group', { name: 'Confirm discarding' }).getByRole('button', { name: 'Discard' }).click()
})

Then('no timer is running', async ({ world }) => {
  await expect(world.page.getByRole('button', { name: '▶ Start timer' })).toBeVisible()
  await expect(world.page.getByRole('timer')).toHaveCount(0)
})

async function startTimer(world: World, row: string, note = '') {
  const [alias, task] = row.split('/')
  const page = world.page
  await page.getByRole('button', { name: '▶ Start timer' }).click()
  const form = page.getByRole('dialog', { name: 'Start a timer' })
  const project = form.getByLabel('Project')
  const code = world.projectCode(alias)
  const label = (await project.locator('option').allTextContents()).find((o) => o.startsWith(`${code} ·`))
  if (!label) throw new Error(`The timer has no project ${code}.`)
  await project.selectOption({ label })
  await form.getByLabel('Task').selectOption({ label: task })
  if (note) await form.getByLabel(/^Note/).fill(note)
  await form.getByRole('button', { name: 'Start', exact: true }).click()
  await expect(form).toHaveCount(0)
}
