import { expect, type Locator, type Page } from '@playwright/test'
import { addDays, formatDay, resolveDay, weekStart } from '../support/dates'
import { settled, type World } from '../support/world'
import { Given, Then, When } from './fixtures'

// The week screen: arranging time, quick add, the grid and its panel, submitting.
// Days are written as "today", "yesterday", "this monday" or an ISO date.
// A row is written as "Project/Task", the way quick add reads it: "Apollo/Development".

// ---- arranging -----------------------------------------------------------------------------------------

Given('a project {word} with the task(s) {string}', async ({ world }, alias: string, tasks: string) => {
  await world.createProject(alias, splitList(tasks))
})

Given('a non-billable project {word} with the task(s) {string}', async ({ world }, alias: string, tasks: string) => {
  await world.createProject(alias, splitList(tasks), false)
})

Given('I have logged {string} to {string} {day}', async ({ world }, duration: string, row: string, day: string) => {
  const { projectId, taskId } = ids(world, row)
  await world.myApi().post('/api/entries', { projectId, taskId, date: resolveDay(day), duration, note: '' })
  await world.page.reload()
  await settled(world.page)
})

// ---- moving between weeks ------------------------------------------------------------------------------

When('I go to the week of {day}', async ({ world }, day: string) => {
  await world.page.goto(`/weeks/${weekStart(resolveDay(day))}`)
  await settled(world.page)
})

Then('I am on the week of {day}', async ({ world }, day: string) => {
  await expect(world.page).toHaveURL(new RegExp(`/weeks/${weekStart(resolveDay(day))}$`))
})

Then('I am on the week after the week of {day}', async ({ world }, day: string) => {
  await expect(world.page).toHaveURL(new RegExp(`/weeks/${addDays(weekStart(resolveDay(day)), 7)}$`))
})

// ---- quick add -----------------------------------------------------------------------------------------

When('I quick add {string}', async ({ world }, line: string) => {
  const box = quickAdd(world.page)
  await box.fill(world.expand(line))
  await box.press('Enter')
})

When('I type {string} into quick add', async ({ world }, text: string) => {
  const box = quickAdd(world.page)
  await box.click()
  await box.pressSequentially(world.expand(text))
})

Then('quick add suggests {string}', async ({ world }, text: string) => {
  await expect(world.page.getByRole('listbox', { name: 'Suggestions' }).getByRole('option')
    .filter({ hasText: world.expand(text) }).first()).toBeVisible()
})

Then('quick add says it will log {string}', async ({ world }, text: string) => {
  await expect(world.page.locator('.quick-help')).toContainText(world.expand(text))
})

Then('quick add has the focus', async ({ world }) => {
  await expect(quickAdd(world.page)).toBeFocused()
})

Then('quick add is empty', async ({ world }) => {
  await expect(quickAdd(world.page)).toHaveValue('')
})

// ---- the grid ------------------------------------------------------------------------------------------

Then('{string} shows {string} {day}', async ({ world }, row: string, time: string, day: string) => {
  await expect(await gridCell(world, row, resolveDay(day))).toHaveText(time)
})

Then('the week total is {string}', async ({ world }, time: string) => {
  await expect(world.page.getByRole('table').locator(`[aria-label="Week total ${time}"]`)).toBeVisible()
})

Then('the totals by project show {word} at {string}', async ({ world }, alias: string, time: string) => {
  const totals = world.page.getByRole('region', { name: 'Totals by project' })
  await expect(totals.getByRole('listitem').filter({ hasText: world.projectCode(alias) })).toContainText(time)
})

Then('the grid says {string}', async ({ world }, text: string) => {
  await expect(world.page.getByRole('table')).toContainText(text)
})

When('I open the {string} cell for {day}', async ({ world }, row: string, day: string) => {
  const [code, task] = rowParts(world, row)
  await world.page.getByRole('button', { name: `${code} ${task}, ${formatDay(resolveDay(day))}:` }).click()
  await expect(panel(world.page)).toBeVisible()
})

When('I move to the {string} cell for {day} and press Enter', async ({ world }, row: string, day: string) => {
  const [code, task] = rowParts(world, row)
  const cell = world.page.getByRole('button', { name: `${code} ${task}, ${formatDay(resolveDay(day))}:` })
  await cell.focus()
  await world.page.keyboard.press('Enter')
  await expect(panel(world.page)).toBeVisible()
})

// ---- the panel -----------------------------------------------------------------------------------------

Then('the panel lists {string} with the note {string}', async ({ world }, time: string, note: string) => {
  await expect(entryLine(world.page, time)).toContainText(note)
})

Then('the panel lists no entries', async ({ world }) => {
  await expect(panel(world.page).getByRole('list', { name: 'Entries' })).toHaveCount(0)
})

When('I change the {string} entry to {string}', async ({ world }, from: string, to: string) => {
  await panel(world.page).getByRole('button', { name: `Edit ${from} entry` }).click()
  const form = panel(world.page).getByRole('form', { name: 'Change entry' })
  await form.getByLabel('Time').fill(to)
  await form.getByRole('button', { name: 'Save' }).click()
})

When('I delete the {string} entry', async ({ world }, time: string) => {
  await panel(world.page).getByRole('button', { name: `Delete ${time} entry` }).click()
  await panel(world.page).getByRole('button', { name: 'Confirm delete' }).click()
})

When('I add {string} with the note {string} in the panel', async ({ world }, time: string, note: string) => {
  const form = panel(world.page).getByRole('form', { name: 'Add time' })
  await form.getByLabel('Time').fill(time)
  await form.getByLabel('Note').fill(note)
  await form.getByRole('button', { name: 'Add', exact: true }).click()
})

Then('the panel is closed', async ({ world }) => {
  await expect(panel(world.page)).toHaveCount(0)
})

// ---- submitting ----------------------------------------------------------------------------------------

When('I start submitting the week', async ({ world }) => {
  await world.page.getByRole('button', { name: 'Submit week…' }).click()
})

When('I submit the week', async ({ world }) => {
  await world.page.getByRole('button', { name: 'Submit week…' }).click()
  await world.page.getByRole('alertdialog').getByRole('button', { name: 'Submit', exact: true }).click()
  await expect(world.page.getByRole('status').filter({ hasText: 'Week submitted.' })).toBeVisible()
})

Then('the confirmation says {string}', async ({ world }, text: string) => {
  await expect(world.page.getByRole('alertdialog')).toContainText(text)
})

Then('the week is {string}', async ({ world }, status: string) => {
  await expect(world.page.locator('.week-status').getByText(status, { exact: true })).toBeVisible()
})

Then('I can\'t change any time this week', async ({ world }) => {
  const page = world.page
  await expect(page.getByRole('table')).toBeVisible()
  await expect(page.getByRole('table').getByRole('button')).toHaveCount(0)
  await expect(quickAdd(page)).toHaveCount(0)
  await expect(page.getByRole('button', { name: 'Add time' })).toHaveCount(0)
})

Then('I can change time this week', async ({ world }) => {
  await expect(quickAdd(world.page)).toBeVisible()
})

// ---- helpers -------------------------------------------------------------------------------------------

function quickAdd(page: Page): Locator {
  return page.getByRole('combobox', { name: 'Quick add' })
}

function panel(page: Page): Locator {
  return page.getByRole('dialog').filter({ has: page.locator('#panel-title') })
}

function entryLine(page: Page, time: string): Locator {
  return panel(page).getByRole('list', { name: 'Entries' }).getByRole('listitem')
    .filter({ has: page.getByRole('button', { name: `Edit ${time} entry` }) })
}

/** "Apollo/Development" → ["APOLLO-K3J9Z", "Development"]. */
function rowParts(world: World, row: string): [string, string] {
  const [alias, task] = row.split('/')
  if (!task) throw new Error(`Write a row as "Project/Task", not "${row}".`)
  return [world.projectCode(alias), task]
}

function ids(world: World, row: string): { projectId: number; taskId: number } {
  const [alias, task] = row.split('/')
  const project = world.projects.get(alias)
  const taskId = project?.tasks.get(task)
  if (!project?.id || !taskId) throw new Error(`No project ${alias} with a task ${task}. Add "Given a project ${alias} …" first.`)
  return { projectId: project.id, taskId }
}

/** The grid cell for a row and a day; text only on closed days, a button on open ones. */
async function gridCell(world: World, row: string, date: string): Promise<Locator> {
  const [code, task] = rowParts(world, row)
  const table = world.page.getByRole('table')
  const headers = await table.locator('thead th').allTextContents()
  const column = headers.indexOf(formatDay(date)) // 0 is "Project · task", a <th>; days are the <td>s
  if (column < 1) throw new Error(`${formatDay(date)} isn't in the week on screen (${headers.join(', ')}).`)
  const line = table.getByRole('row').filter({ has: world.page.getByRole('rowheader', { name: `${code} · ${task}` }) })
  return line.locator('td').nth(column - 1)
}

function splitList(text: string): string[] {
  return text.split(/\s*,\s*|\s+and\s+/).map((s) => s.trim()).filter(Boolean)
}
