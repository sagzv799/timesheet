import { expect } from '@playwright/test'
import { settled } from '../support/world'
import { Given, Then, When } from './fixtures'

// Steps any feature can use: who's who, signing in and out, and plain "press", "see", "fill in".
// "I" is whoever signed in, or was switched to, last. Project names in quotes (like "apollo/dev") are
// turned into the scenario's own project codes before they reach the page.

// ---- people ------------------------------------------------------------------------------------------

Given('{word} is a new member', async ({ world }, name: string) => {
  await world.newMember(name)
})

Given('I am signed in as a new member called {word}', async ({ world }, name: string) => {
  await world.newMember(name)
  await world.signIn(name)
})

Given('I am signed in as {word}', async ({ world }, name: string) => {
  await world.signIn(name)
})

When('{word} signs in', async ({ world }, name: string) => {
  await world.signIn(name)
})

When('{word} tries to sign in', async ({ world }, name: string) => {
  await world.signIn(name, false)
})

When('I switch back to {word}', async ({ world }, name: string) => {
  world.switchTo(name)
})

When('I sign out', async ({ world }) => {
  await world.page.getByRole('button', { name: 'Sign out' }).click()
})

When('I reload the page', async ({ world }) => {
  await world.page.reload()
  await settled(world.page)
})

Then('the header shows {word} is signed in', async ({ world }, name: string) => {
  const header = world.page.getByRole('banner').first()
  await expect(header.getByText(world.person(name).fullName)).toBeVisible()
  await expect(header.getByRole('button', { name: 'Sign out' })).toBeVisible()
})

// ---- moving around -----------------------------------------------------------------------------------

When('I go to {string}', async ({ world }, path: string) => {
  await world.page.goto(path)
  await settled(world.page)
})

When('I follow {string}', async ({ world }, name: string) => {
  await world.page.getByRole('link', { name: world.expand(name), exact: true }).first().click()
})

Then('the address is {string}', async ({ world }, path: string) => {
  await expect(world.page).toHaveURL((url) => url.pathname + url.search === path)
})

Then('the page title starts with {string}', async ({ world }, start: string) => {
  await expect(world.page).toHaveTitle(new RegExp(`^${escapeRegExp(start)}`))
})

// ---- doing things ------------------------------------------------------------------------------------

When('I press {string}', async ({ world }, name: string) => {
  await world.page.getByRole('button', { name: world.expand(name), exact: true }).click()
})

When('I press the {string} key', async ({ world }, key: string) => {
  await world.page.keyboard.press(key)
})

When('I type {string}', async ({ world }, text: string) => {
  await world.page.keyboard.type(world.expand(text))
})

When('I fill in {string} with {string}', async ({ world }, label: string, value: string) => {
  await world.page.getByLabel(label, { exact: true }).fill(world.expand(value))
})

When('I choose {string} from {string}', async ({ world }, option: string, label: string) => {
  const select = world.page.getByLabel(label, { exact: true })
  const wanted = world.expand(option)
  const options = await select.locator('option').allTextContents()
  const match = options.find((o) => o === wanted) ?? options.find((o) => o.startsWith(wanted))
  if (!match) throw new Error(`"${label}" has no option "${wanted}". It has: ${options.join(', ')}`)
  await select.selectOption({ label: match })
})

// ---- seeing things -----------------------------------------------------------------------------------

Then('I see the heading {string}', async ({ world }, text: string) => {
  await expect(world.page.getByRole('heading', { name: world.expand(text) }).first()).toBeVisible()
})

Then('I don\'t see the heading {string}', async ({ world }, text: string) => {
  await expect(world.page.getByRole('heading', { name: world.expand(text) })).toHaveCount(0)
})

Then('I see the {string} dialog', async ({ world }, name: string) => {
  await expect(world.page.getByRole('dialog', { name: world.expand(name) })).toBeVisible()
})

Then('I see {string}', async ({ world }, text: string) => {
  await expect(world.page.getByText(world.expand(text)).first()).toBeVisible()
})

Then('I don\'t see {string}', async ({ world }, text: string) => {
  await expect(world.page.getByText(world.expand(text))).toHaveCount(0)
})

Then('I see the message {string}', async ({ world }, text: string) => {
  const page = world.page
  await expect(page.getByRole('status').or(page.getByRole('alert')).filter({ hasText: world.expand(text) }).first())
    .toBeVisible()
})

Then('I see the error {string}', async ({ world }, text: string) => {
  await expect(world.page.getByRole('alert').filter({ hasText: world.expand(text) }).first()).toBeVisible()
})

Then('there is a {string} button', async ({ world }, name: string) => {
  await expect(world.page.getByRole('button', { name: world.expand(name), exact: true })).toBeVisible()
})

Then('there is no {string} button', async ({ world }, name: string) => {
  await expect(world.page.getByRole('button', { name: world.expand(name), exact: true })).toHaveCount(0)
})

Then('there is a {string} link', async ({ world }, name: string) => {
  await expect(world.page.getByRole('link', { name: world.expand(name), exact: true }).first()).toBeVisible()
})

Then('there is no {string} link', async ({ world }, name: string) => {
  await expect(world.page.getByRole('link', { name: world.expand(name), exact: true })).toHaveCount(0)
})

function escapeRegExp(text: string): string {
  return text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
}
