import { expect, type Locator } from '@playwright/test'
import { addDays, formatDay, resolveDay, weekStart } from '../support/dates'
import { Given, Then, When } from './fixtures'

// The admin screens: the overview, someone's week, projects, people and closing the books.
// These steps act as whoever "I" am, so start with "Given I am signed in as Dana".

// ---- the overview and someone's week -------------------------------------------------------------------

When('I look at the overview for the week of {day}', async ({ world }, day: string) => {
  const monday = weekStart(resolveDay(day))
  await world.page.goto(`/admin?from=${monday}&to=${addDays(monday, 6)}`)
})

Then('the overview shows {word} with {string} for the week of {day}, {word}', async (
  { world }, name: string, time: string, day: string, state: string,
) => {
  const monday = weekStart(resolveDay(day))
  await expect(overviewCell(world.page, world.person(name).fullName, monday))
    .toHaveAccessibleName(`${world.person(name).fullName}, week of ${formatDay(monday)}: ${time}, ${state}`)
})

When('I open {word}\'s week of {day} from the overview', async ({ world }, name: string, day: string) => {
  const monday = weekStart(resolveDay(day))
  await world.page.goto(`/admin?from=${monday}&to=${addDays(monday, 6)}`)
  await overviewCell(world.page, world.person(name).fullName, monday).click()
  await expect(world.page.getByRole('heading', { level: 1 })).toContainText(world.person(name).fullName)
})

When('I reopen the week because {string}', async ({ world }, reason: string) => {
  const form = world.page.getByRole('form', { name: 'Reopen this week' })
  await form.getByLabel('Reason').fill(reason)
  await form.getByRole('button', { name: 'Reopen week' }).click()
  await expect(form).toHaveCount(0)
})

Then('the export link covers the week of {day}', async ({ world }, day: string) => {
  const monday = weekStart(resolveDay(day))
  await expect(world.page.getByRole('link', { name: 'Export CSV' }))
    .toHaveAttribute('href', `/api/admin/export.csv?from=${monday}&to=${addDays(monday, 6)}`)
})

When('I download the CSV export', async ({ world }) => {
  const downloading = world.page.waitForEvent('download')
  await world.page.getByRole('link', { name: 'Export CSV' }).click()
  const download = await downloading
  const path = await download.path()
  const { readFile } = await import('node:fs/promises')
  world.lastDownload = await readFile(path, 'utf8')
})

Then('the CSV has a line for {word} on {word} with {string} hours', async ({ world }, name: string, alias: string, hours: string) => {
  const csv = world.lastDownload ?? ''
  const line = csv.split(/\r?\n/).find((l) => l.includes(world.person(name).fullName) && l.includes(world.projectCode(alias)))
  expect(line, `no line for ${name} on ${alias} in:\n${csv}`).toBeDefined()
  expect(line!.split(',')).toContain(hours)
})

// ---- projects ------------------------------------------------------------------------------------------

When('I create the project {word} for the client {string}', async ({ world }, alias: string, client: string) => {
  const project = world.registerProject(alias)
  const page = world.page
  await page.getByRole('button', { name: 'New project' }).click()
  const form = page.getByRole('form', { name: 'New project' })
  await form.getByLabel('Code').fill(project.code)
  await form.getByLabel('Name').fill(alias)
  await form.getByLabel('Client').fill(client)
  await form.getByRole('button', { name: 'Create project' }).click()
  await expect(form).toHaveCount(0)
})

When('I add the task {string} to {word}', async ({ world }, task: string, alias: string) => {
  const code = world.projectCode(alias)
  const form = world.page.getByRole('form', { name: `Add a task to ${code}` })
  await form.getByLabel(`New ${code} task`).fill(task)
  await form.getByRole('button', { name: 'Add task' }).click()
  await expect(projectCard(world.page, code).getByRole('list', { name: `${code} tasks` })).toContainText(task)
})

When('I archive the project {word}', async ({ world }, alias: string) => {
  await projectCard(world.page, world.projectCode(alias)).getByRole('button', { name: 'Archive', exact: true }).click()
})

Then('the project {word} is listed with the tasks {string}', async ({ world }, alias: string, tasks: string) => {
  const code = world.projectCode(alias)
  const list = projectCard(world.page, code).getByRole('list', { name: `${code} tasks` })
  for (const task of tasks.split(/\s*,\s*|\s+and\s+/)) await expect(list).toContainText(task)
})

Then('the project {word} is archived', async ({ world }, alias: string) => {
  await expect(projectCard(world.page, world.projectCode(alias)).getByText('Archived', { exact: true })).toBeVisible()
})

// ---- people --------------------------------------------------------------------------------------------

When('I make {word} an admin', async ({ world }, name: string) => {
  await changePerson(world.page, world.person(name).fullName, 'Make admin')
})

When('I deactivate {word}', async ({ world }, name: string) => {
  await changePerson(world.page, world.person(name).fullName, 'Deactivate')
})

Then('{word} is listed as {string} and {string}', async ({ world }, name: string, role: string, status: string) => {
  const row = personRow(world.page, world.person(name).fullName)
  await expect(row.getByRole('cell').nth(1)).toHaveText(role)
  await expect(row.getByRole('cell').nth(2)).toHaveText(status)
})

// ---- closing the books ---------------------------------------------------------------------------------

Given('the books are closed through {day}', async ({ world }, day: string) => {
  const api = await world.adminApi()
  world.lockBefore ??= await api.get('/api/admin/lock')
  await api.put('/api/admin/lock', { lockedThrough: resolveDay(day), reason: 'e2e' })
})

When('I close the books through {day} because {string}', async ({ world }, day: string, reason: string) => {
  world.lockBefore ??= await (await world.adminApi()).get('/api/admin/lock')
  const page = world.page
  const form = page.getByRole('form', { name: 'Close books through a date' })
  await form.getByLabel('Closed through').fill(resolveDay(day))
  await form.getByLabel(/^Reason/).fill(reason)
  await form.getByRole('button', { name: /^Close through/ }).click()
})

When('I clear the lock date', async ({ world }) => {
  world.lockBefore ??= await (await world.adminApi()).get('/api/admin/lock')
  await world.page.getByRole('button', { name: 'Clear lock date' }).click()
  await world.page.getByRole('group', { name: 'Confirm reopening' }).getByRole('button', { name: 'Yes, clear it' }).click()
})

// ---- helpers -------------------------------------------------------------------------------------------

function overviewCell(page: import('@playwright/test').Page, fullName: string, monday: string): Locator {
  return page.getByRole('link', { name: `${fullName}, week of ${formatDay(monday)}:` })
}

function projectCard(page: import('@playwright/test').Page, code: string): Locator {
  return page.getByRole('article').filter({ has: page.getByRole('heading', { name: code }) })
}

function personRow(page: import('@playwright/test').Page, fullName: string): Locator {
  return page.getByRole('row').filter({ has: page.getByRole('rowheader', { name: fullName }) })
}

async function changePerson(page: import('@playwright/test').Page, fullName: string, action: string) {
  await personRow(page, fullName).getByRole('button', { name: action }).click()
  const confirm = page.getByRole('alertdialog')
  await expect(confirm).toContainText(fullName)
  await confirm.getByRole('button', { name: 'Confirm' }).click()
  await expect(confirm).toHaveCount(0)
}
