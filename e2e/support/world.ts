import { randomBytes } from 'node:crypto'
import { expect, type APIRequestContext, type Browser, type BrowserContext, type Page } from '@playwright/test'
import { createAccount, deleteAccount, type Account } from './keycloak'

/** The people the sample data already has in Keycloak (keycloak/timesheet-realm.json). */
const SAMPLE_PEOPLE: Record<string, { username: string; password: string; fullName: string }> = {
  Dana: { username: 'dana', password: 'dana', fullName: 'Dana Reyes' }, // the admin
  Eve: { username: 'eve', password: 'eve', fullName: 'Eve Outsider' }, // not at the firm: refused
}

/** Someone in a scenario: their sign-in, and their own browser once they've opened the app. */
export interface Person {
  name: string
  fullName: string
  username: string
  password: string
  account?: Account
  context?: BrowserContext
  page?: Page
}

export interface Project {
  alias: string
  code: string
  id?: number
  tasks: Map<string, number>
}

/**
 * Everything one scenario knows: who's in it, whose browser the steps are acting in, and the projects
 * it made. Steps talk about "Pat" and "Apollo"; the world turns those into this scenario's own
 * accounts and project codes (`pat-k3j9z`, `APOLLO-K3J9Z`), and cleans them up afterwards.
 */
export class World {
  /** Five characters that make this scenario's people and projects its own. */
  readonly runId = randomBytes(4).readUInt32BE().toString(36).slice(0, 5).toUpperCase().padEnd(5, '0')
  readonly people = new Map<string, Person>()
  readonly projects = new Map<string, Project>()
  /** The lock date before the scenario touched it, so it can be put back. */
  lockBefore: { lockedThrough: string | null } | undefined
  /** The text of the last file downloaded. */
  lastDownload: string | undefined
  private current?: Person
  private adminContext?: BrowserContext

  constructor(private readonly browser: Browser, private readonly baseURL: string) {}

  // ---- people ---------------------------------------------------------------------------------------

  /** A new member of staff, made in Keycloak for this scenario. They appear in the app at first sign-in. */
  async newMember(name: string): Promise<Person> {
    const account = await createAccount(name, this.runId)
    const person: Person = { name, fullName: account.fullName, username: account.username, password: account.password, account }
    this.people.set(name, person)
    return person
  }

  person(name: string): Person {
    const known = this.people.get(name)
    if (known) return known
    const sample = SAMPLE_PEOPLE[name]
    if (!sample) throw new Error(`Nobody called ${name} in this scenario. Add "Given ${name} is a new member" first.`)
    const person: Person = { name, ...sample }
    this.people.set(name, person)
    return person
  }

  /** Opens the app as this person in their own browser and signs in through Keycloak. They become "I". */
  async signIn(name: string, expectSignedIn = true): Promise<Page> {
    const person = this.person(name)
    if (!person.context) {
      person.context = await this.browser.newContext({ baseURL: this.baseURL, locale: 'en-GB' })
      person.page = await person.context.newPage()
    }
    const page = person.page!
    await page.goto('/')
    await signInAtKeycloak(page, person)
    if (expectSignedIn) {
      await expect(page.getByRole('button', { name: 'Sign out' })).toBeVisible()
      await settled(page)
    }
    this.current = person
    return page
  }

  /** Steps that say "I" act in this browser: whoever signed in or was switched to last. */
  get page(): Page {
    if (!this.current?.page) throw new Error('Nobody has opened the app yet. Start with "Given I am signed in as …".')
    return this.current.page
  }

  get me(): Person {
    if (!this.current) throw new Error('Nobody has opened the app yet.')
    return this.current
  }

  switchTo(name: string): Page {
    const person = this.person(name)
    if (!person.page) throw new Error(`${name} hasn't opened the app yet.`)
    this.current = person
    return person.page
  }

  // ---- projects -------------------------------------------------------------------------------------

  /** "Apollo" → "APOLLO-K3J9Z": unique to this scenario, so pickers and quick add can't match another run's. */
  projectCode(alias: string): string {
    return `${alias.toUpperCase()}-${this.runId}`.slice(0, 20)
  }

  registerProject(alias: string): Project {
    const project = this.projects.get(alias) ?? { alias, code: this.projectCode(alias), tasks: new Map() }
    this.projects.set(alias, project)
    return project
  }

  /** Swaps project aliases in step text for this scenario's codes, keeping the case it was written in. */
  expand(text: string): string {
    let out = text
    for (const project of this.projects.values()) {
      out = out.replace(new RegExp(`\\b${project.alias}\\b`, 'gi'), (word) =>
        word === word.toLowerCase() ? project.code.toLowerCase() : project.code)
    }
    return out
  }

  // ---- arranging data through the API, as Dana ------------------------------------------------------

  /** The admin API, called as Dana in a browser of her own (so the session and CSRF cookies are real). */
  async adminApi(): Promise<ApiClient> {
    if (!this.adminContext) {
      this.adminContext = await this.browser.newContext({ baseURL: this.baseURL })
      const page = await this.adminContext.newPage()
      await page.goto('/')
      await signInAtKeycloak(page, this.person('Dana'))
      await expect(page.getByRole('button', { name: 'Sign out' })).toBeVisible()
      await page.close()
    }
    return new ApiClient(this.adminContext)
  }

  /** The API as whoever "I" am. */
  myApi(): ApiClient {
    if (!this.me.context) throw new Error(`${this.me.name} hasn't opened the app yet.`)
    return new ApiClient(this.me.context)
  }

  async createProject(alias: string, tasks: string[], billable = true): Promise<Project> {
    const project = this.registerProject(alias)
    const api = await this.adminApi()
    const created = await api.post<{ id: number }>('/api/admin/projects', {
      code: project.code, name: alias, client: 'E2E Client', billable,
    })
    project.id = created.id
    for (const task of tasks) {
      const t = await api.post<{ id: number }>(`/api/admin/projects/${created.id}/tasks`, { name: task })
      project.tasks.set(task, t.id)
    }
    return project
  }

  // ---- cleaning up ----------------------------------------------------------------------------------

  /**
   * Leaves the app as it was found: the lock date put back, this scenario's projects archived, its
   * people deactivated (so they never show up as "missing" in the overview) and removed from Keycloak.
   */
  async cleanUp(): Promise<void> {
    const errors: unknown[] = []
    const attempt = async (what: () => Promise<unknown>) => {
      try {
        await what()
      } catch (e) {
        errors.push(e)
      }
    }
    const newPeople = [...this.people.values()].filter((p) => p.account)
    if (this.lockBefore || this.projects.size > 0 || newPeople.length > 0) {
      await attempt(async () => {
        const api = await this.adminApi()
        if (this.lockBefore) {
          const before = this.lockBefore.lockedThrough
          if (before) await api.put('/api/admin/lock', { lockedThrough: before, reason: 'e2e: put back' })
          else await api.delete('/api/admin/lock')
        }
        const all = await api.get<{ id: number; code: string; archived: boolean }[]>('/api/admin/projects')
        for (const project of this.projects.values()) {
          const found = all.find((p) => p.code === project.code)
          if (found && !found.archived) await api.post(`/api/admin/projects/${found.id}/archive`)
        }
        const people = await api.get<{ id: number; email: string; active: boolean }[]>('/api/admin/people')
        for (const person of newPeople) {
          const found = people.find((p) => p.email === person.account!.email)
          if (found?.active) await api.post(`/api/admin/people/${found.id}/deactivate`)
        }
      })
    }
    for (const person of newPeople) await attempt(() => deleteAccount(person.account!))
    for (const person of this.people.values()) await attempt(async () => person.context?.close())
    await attempt(async () => this.adminContext?.close())
    if (errors.length > 0) throw new AggregateError(errors, 'Cleaning up after the scenario failed')
  }
}

/**
 * Waits until the page has finished loading its data (the week, the timer), so a keyboard shortcut
 * pressed next lands on a screen that's ready for it.
 */
export async function settled(page: Page) {
  await page.waitForLoadState('networkidle')
}

/** Fills in the Keycloak sign-in page, if it's shown (with a live Keycloak session it's skipped). */
export async function signInAtKeycloak(page: Page, person: { username: string; password: string }) {
  const username = page.getByLabel('Username or email')
  const signedIn = page.getByRole('button', { name: 'Sign out' })
  const refused = page.getByRole('alert')
  await expect(username.or(signedIn).or(refused).first()).toBeVisible()
  if (await username.isVisible()) {
    await username.fill(person.username)
    await page.getByLabel('Password', { exact: true }).fill(person.password)
    await page.getByRole('button', { name: 'Sign In' }).click()
  }
}

/** JSON calls with the browser's own cookies, echoing the CSRF token like the app does. */
export class ApiClient {
  constructor(private readonly context: BrowserContext) {}

  private get request(): APIRequestContext {
    return this.context.request
  }

  private async headers(): Promise<Record<string, string>> {
    const cookies = await this.context.cookies()
    let token = cookies.find((c) => c.name === 'XSRF-TOKEN')?.value
    if (!token) {
      await this.request.get('/api/me')
      token = (await this.context.cookies()).find((c) => c.name === 'XSRF-TOKEN')?.value
    }
    return { 'X-XSRF-TOKEN': decodeURIComponent(token ?? ''), Accept: 'application/json' }
  }

  async get<T>(path: string): Promise<T> {
    const response = await this.request.get(path, { headers: { Accept: 'application/json' } })
    await expectOk(response, 'GET', path)
    return (await response.json()) as T
  }

  async post<T = unknown>(path: string, body?: unknown): Promise<T> {
    const response = await this.request.post(path, { headers: await this.headers(), data: body ?? {} })
    await expectOk(response, 'POST', path)
    return (response.status() === 204 ? undefined : await response.json()) as T
  }

  async put<T = unknown>(path: string, body: unknown): Promise<T> {
    const response = await this.request.put(path, { headers: await this.headers(), data: body })
    await expectOk(response, 'PUT', path)
    return (await response.json()) as T
  }

  async delete(path: string): Promise<void> {
    const response = await this.request.delete(path, { headers: await this.headers() })
    await expectOk(response, 'DELETE', path)
  }
}

async function expectOk(response: { ok(): boolean; status(): number; text(): Promise<string> }, method: string, path: string) {
  if (!response.ok()) throw new Error(`${method} ${path} → ${response.status()}: ${await response.text()}`)
}
