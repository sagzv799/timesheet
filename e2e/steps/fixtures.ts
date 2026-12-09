import { test as base, createBdd, defineParameterType } from 'playwright-bdd'
import { World } from '../support/world'

/**
 * The one fixture the steps share: `world`, this scenario's people, browsers and projects. It's made
 * fresh for each scenario and cleaned up after it, pass or fail.
 */
export const test = base.extend<{ world: World }>({
  world: async ({ browser, baseURL }, use) => {
    const world = new World(browser, baseURL ?? 'http://localhost:8080')
    await use(world)
    await world.cleanUp()
  },
})

export const { Given, When, Then } = createBdd(test)

/** {day}: today, yesterday, "this monday" … "this sunday", or an ISO date like 2026-12-07. */
defineParameterType({
  name: 'day',
  regexp: /today|yesterday|this (?:monday|tuesday|wednesday|thursday|friday|saturday|sunday)|\d{4}-\d{2}-\d{2}/,
  transformer: (s: string) => s,
})
