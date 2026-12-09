# End-to-end tests

These tests drive the real app in a real browser: they sign in through Keycloak, click and type the
way a person would, and check what the screen shows. Nothing is mocked. The backend and frontend
tests already check the rules and the screens one piece at a time. These check that the pieces work
together, from sign-in to the database and back.

The scenarios are written in [Gherkin](https://cucumber.io/docs/gherkin/reference/) (`Given / When /
Then`) in [`features/`](features), so they read as a description of what the app does.
[playwright-bdd](https://vitalets.github.io/playwright-bdd/) turns them into ordinary
[Playwright](https://playwright.dev) tests. That means you also get Playwright's runner: parallel
runs, traces, screenshots and videos of failures, and the HTML report.

```gherkin
Scenario: An admin reopens a submitted week and the member can change it again
  Given I submit the week
  When Dana signs in
  And I open Pat's week of today from the overview
  Then the week is "Submitted"
  When I reopen the week because "Wrong project on Tuesday"
  Then the week is "Open"
  When I switch back to Pat
  And I reload the page
  Then I see "Reopened by an admin"
  And I can change time this week
```

- [Running them](#running-them)
- [What's covered](#whats-covered)
- [How they work](#how-they-work)
- [Writing a new scenario](#writing-a-new-scenario)
- [The steps you can use](#the-steps-you-can-use)
- [When one fails](#when-one-fails)

## Running them

You need Node 22 or later, Docker, and the app running.

```bash
docker compose up --build --wait        # from the repository root: app, Postgres and Keycloak
```

```bash
cd e2e
npm ci
npx playwright install chromium         # once, to download the browser
npm test
```

They take about 25 seconds and run in parallel. Other ways to run them:

```bash
npm run test:headed                     # watch the browser while they run
```

```bash
npm run test:ui                         # Playwright's UI: pick scenarios, step through, time-travel
```

```bash
npx bddgen && npx playwright test --grep "timer"   # only scenarios whose name matches
```

```bash
npm run report                          # open the HTML report of the last run
```

**Against the dev servers.** If you're running the backend with Maven and the frontend with
`npm run dev` (see "Working on it" in the main README), point the tests at Vite:

```bash
E2E_BASE_URL=http://localhost:5173 npm test
```

| Setting | Default | What it is |
|---|---|---|
| `E2E_BASE_URL` | `http://localhost:8080` | Where the app is |
| `KEYCLOAK_URL` | `http://localhost:8081` | Where Keycloak is, for making the test accounts |
| `KEYCLOAK_ADMIN_USER`, `KEYCLOAK_ADMIN_PASSWORD` | `admin`, `admin` | The local Keycloak's admin (from `docker-compose.yml`) |

They only run against a local stack: they need Keycloak's admin API to make accounts, which the
AWS deployment (Cognito) doesn't offer.

**In CI** they run on every pull request and before every release, against a fresh
`docker compose up`. When one fails, the job uploads the report, with a trace, screenshot and video
of the failure, as the `playwright-report` artifact.

## What's covered

32 tests from 29 scenarios (one is a scenario outline with five examples).

**[Signing in](features/signing-in.feature)**

| Scenario | What it proves |
|---|---|
| A new member signs in for the first time and lands on this week | The whole sign-in round trip; the account is created on first sign-in; members don't see Admin |
| An admin sees the admin area | Admins configured by email get the admin role |
| Someone outside the firm is refused | A non-company account is turned away with a reason, not a redirect loop |
| Signing out | Signing out ends the session and says so |

**[Logging time](features/logging-time.feature)**

| Scenario | What it proves |
|---|---|
| Quick add logs a line on today and stays ready for the next one | Quick add saves, confirms, clears and keeps the focus; the grid and totals update |
| Quick add suggests tasks and previews the entry before saving | Suggestions and the "Enter logs…" preview |
| Quick add reads time written in different ways (5 examples) | `1.5`, `1:30`, `90m`, `2h`, and `20m` rounded up to `30m` |
| Quick add explains a line it can't read | An unknown project is reported; nothing is logged |
| Adding time from a grid cell's panel | The cell's panel lists its entries and adds more |
| Changing an entry | Editing an entry updates the cell and the project totals |
| Deleting an entry asks once more | Delete asks for confirmation, then removes the entry |

**[The timer](features/timer.feature)**

| Scenario | What it proves |
|---|---|
| Starting and stopping the timer logs the time | Stopping logs the time, rounded up to 15 minutes, on today |
| The timer survives a reload | The timer is kept on the server, not in the page |
| Discarding the timer logs nothing | Discard throws the time away |
| The s key starts the timer | The shortcut opens the timer form |

**[Keyboard shortcuts](features/keyboard.feature)**

| Scenario | What it proves |
|---|---|
| Moving between weeks | `]` goes to next week, `t` back to this week |
| The shortcut list | `?` opens the list, Esc closes it |
| Jumping to quick add and opening a cell from the keyboard | `/` focuses quick add; Enter on a cell opens its panel, Esc closes it |

**[Submitting a week, and an admin reopening it](features/submitting.feature)**

| Scenario | What it proves |
|---|---|
| The confirmation shows the total before submitting | Submitting asks first, with the total; Cancel leaves the week open |
| A submitted week can't be changed | After submitting: no quick add, no Add time, no editable cells |
| An admin reopens a submitted week and the member can change it again | Two people in one scenario: Dana reopens Pat's week with a reason, and Pat can change it again |

**[Admin](features/admin.feature)**

| Scenario | What it proves |
|---|---|
| The overview shows each person's week and whether it's submitted | The overview cell for someone's week, and the export link for the period |
| The CSV export has a line per person, week and project | The downloaded CSV has the hours, to two decimals |
| Creating a project with tasks, then logging time on it | A project made in the admin screens can be used straight away |
| An archived project can't take new time | Archiving removes a project from quick add |
| Making someone an admin takes effect when they next load the app | Role changes end the person's session; they come back as an admin |
| A deactivated person is signed out and can't come back | Deactivation ends the session; signing in again is refused with a reason |
| Closing the books stops changes on and before the date | Once the books are closed, a week in that period is read-only, with the reason shown |

What isn't covered here, because faster tests already cover it: every refusal the API can give
(the backend's API tests), every duration format and week edge (the rules tests), and every
keyboard path in the grid (the frontend's component tests).

## How they work

```
e2e/
  features/*.feature        the scenarios, in Gherkin
  steps/fixtures.ts         the `world` fixture and the {day} parameter
  steps/common.steps.ts     steps any scenario can use: people, signing in, press, see, fill in
  steps/week.steps.ts       the week screen: arranging time, quick add, the grid, the panel, submitting
  steps/timer.steps.ts      the timer
  steps/admin.steps.ts      the overview, someone's week, projects, people, closing the books
  support/world.ts          one scenario's people, browsers and projects, and cleaning up after it
  support/keycloak.ts       making and deleting sign-in accounts through Keycloak's admin API
  support/dates.ts          "today", "this monday", and the app's date wording
  playwright.config.ts
```

`npm test` runs `bddgen` first, which writes a Playwright test for each scenario into
`.features-gen/` (not committed), then `playwright test` runs them.

**Every scenario brings its own people and projects.** That's what keeps the tests independent of
each other, of the sample data, and of whatever you've done in the app locally:

- `Pat is a new member` makes a fresh Keycloak account, `pat-k3j9z`, shown in the app as
  "Pat Tester-K3J9Z". The five characters are random for each scenario. Pat starts with an empty
  timesheet.
- `a project Apollo with the tasks "Development, Design"` makes the project `APOLLO-K3J9Z` through the
  admin API. In step text, "Apollo" (and "apollo") is replaced with the real code, so
  `I quick add "apollo/dev 1.5"` types `apollo-k3j9z/dev 1.5`.
- **Dana** (the sample admin) and **Eve** (the sample outsider) are the only shared people. Scenarios
  only use Dana for admin work on their own people and projects.

**Each person gets their own browser.** "I" means whoever signed in, or was switched to, last. So a
scenario can have Pat submit a week, Dana reopen it in her own browser, and then switch back to Pat.

**Arranging is done through the API, acting through the screen.** Steps that set the scene, like
`Given a project…` and `Given I have logged…`, call the API directly because they're faster and
aren't what's being tested. Steps that are the point of the scenario go through the page, as a
person would.

**Cleaning up**, after every scenario, pass or fail: the lock date is put back if the scenario changed
it, the scenario's projects are archived, its people are deactivated in the app and deleted from
Keycloak, and its browsers are closed. The app keeps the deactivated people (it never deletes anyone),
so after many local runs the People page fills up with "Tester" accounts. `docker compose down -v`
starts you afresh. CI starts from an empty database every time.

## Writing a new scenario

Most new scenarios need no new code: put the steps below together in a `.feature` file. For example,
to check that time logged yesterday shows in yesterday's column:

```gherkin
Feature: Logging time

  Background:
    Given a project Apollo with the task "Development"
    And I am signed in as a new member called Pat

  Scenario: Quick add can log on another day
    When I quick add "yesterday apollo/dev 2"
    Then "Apollo/Development" shows "2h" yesterday
```

(On a Monday, yesterday is in last week. Choose days that suit the test.)

When you need a new step, add it to the steps file for that screen. Steps take the `world`
fixture and act on `world.page`:

```ts
Then('the week total is {string}', async ({ world }, time: string) => {
  await expect(world.page.getByRole('table').locator(`[aria-label="Week total ${time}"]`)).toBeVisible()
})
```

Some conventions:

- **Find things the way a person would:** by role and accessible name (`getByRole('button', { name:
  'Submit week…' })`), or by label. No CSS classes or test ids, unless nothing else works. If a
  locator is hard to write, the screen is probably hard to use with a screen reader too.
- **Write a step's text as what a person does or sees**, not how it's done. "I submit the week", not
  "I click the button with class primary".
- **Pass project names through `world.expand()`** (or `world.projectCode()`) so aliases become this
  scenario's codes.
- **Write a row as "Project/Task"** and a day as `today`, `yesterday`, `this monday` … `this sunday`,
  or a date like `2026-12-07` (the `{day}` parameter).
- **Let Playwright wait.** Use `expect(…).toBeVisible()` and friends, which retry, rather than
  timeouts.

`npm run steps` lists every step definition. `npm run typecheck` checks the step code.
`bddgen` refuses to generate tests if a scenario uses a step that doesn't exist, and says which one.

## The steps you can use

`{string}` is text in double quotes, `{word}` a single word (a person or project name), `{day}` as
above. `Given`, `When`, `Then` and `And` are interchangeable: use whichever reads best.

**People and signing in**

```gherkin
Given Pat is a new member
Given I am signed in as a new member called Pat
Given I am signed in as Dana
When Pat signs in
When Eve tries to sign in                      # for sign-ins that should be refused
When I switch back to Pat
When I sign out
When I reload the page
Then the header shows Pat is signed in
```

**Moving around, doing things, seeing things**

```gherkin
When I go to "/admin/projects"
When I follow "Next →"
When I press "Add time"
When I press the "Escape" key
When I type "hello"
When I fill in "Reason" with "Wrong project"
When I choose "Apollo" from "Project"
Then the address is "/admin/people"
Then the page title starts with "Projects"
Then I see "Books closed through"
Then I don't see "Apollo"
Then I see the heading "Keyboard shortcuts"
Then I don't see the heading "Keyboard shortcuts"
Then I see the "Start a timer" dialog
Then I see the message "Logged 1h 30m"          # a status or alert
Then I see the error "zzz"                      # an alert
Then there is a "Sign in" button / there is no "Add time" button
Then there is a "Admin" link / there is no "Admin" link
```

**Projects and time (the week screen)**

```gherkin
Given a project Apollo with the tasks "Development, Design"
Given a non-billable project Lunch with the task "Eating"
Given I have logged "1h" to "Apollo/Development" today
When I go to the week of 2001-01-01
Then I am on the week of today
Then I am on the week after the week of today
When I quick add "apollo/dev 1.5 fixed login bug"
When I type "apollo/de" into quick add
Then quick add suggests "apollo/development"
Then quick add says it will log "1h 30m"
Then quick add has the focus
Then quick add is empty
Then "Apollo/Development" shows "1h 30m" today
Then the week total is "1h 30m"
Then the totals by project show Apollo at "2h 15m"
Then the grid says "No time logged this week yet."
When I open the "Apollo/Development" cell for today
When I move to the "Apollo/Development" cell for today and press Enter
Then the panel lists "1h" with the note "No note"
Then the panel lists no entries
When I add "30m" with the note "code review" in the panel
When I change the "1h" entry to "2:15"
When I delete the "1h" entry
Then the panel is closed
When I start submitting the week               # opens the confirmation
When I submit the week                         # and confirms it
Then the confirmation says "Submit 7h 30m"
Then the week is "Submitted"
Then I can't change any time this week
Then I can change time this week
```

**The timer**

```gherkin
When I start the timer on "Apollo/Meetings"
When I start the timer on "Apollo/Meetings" with the note "client call"
Then the timer is running for "Apollo/Meetings"
When I stop the timer
When I discard the timer
Then no timer is running
```

**Admin**

```gherkin
When I look at the overview for the week of today
Then the overview shows Pat with "6h" for the week of today, Submitted
When I open Pat's week of today from the overview
When I reopen the week because "Wrong project on Tuesday"
Then the export link covers the week of today
When I download the CSV export
Then the CSV has a line for Pat on Apollo with "2.50" hours
When I create the project Hermes for the client "Hermes Ltd"
When I add the task "Research" to Hermes
When I archive the project Apollo
Then the project Hermes is listed with the tasks "Research, Writing"
Then the project Apollo is archived
When I make Pat an admin
When I deactivate Pat
Then Pat is listed as "Member" and "Deactivated"
Given the books are closed through 2001-01-07
When I close the books through 2001-01-07 because "2000 invoiced"
When I clear the lock date
```

## When one fails

The list reporter names the scenario and the step that failed. The details are in the HTML report
(`npm run report`): the trace of each failure lets you step through every action with the page as it
was, its network calls and its console. The screenshot and video are there too. In CI, download
the `playwright-report` artifact from the failed run and open `playwright-report/index.html`, or
`npx playwright show-trace` on a `trace.zip` from `test-results/`.

Things that commonly go wrong:

- **Nothing loads, or the sign-in page never appears:** the app or Keycloak isn't running, or isn't
  where `E2E_BASE_URL` and `KEYCLOAK_URL` say.
- **"Keycloak admin sign-in failed":** Keycloak's admin isn't `admin`/`admin`. Set
  `KEYCLOAK_ADMIN_USER` and `KEYCLOAK_ADMIN_PASSWORD`.
- **Text or times don't match after a frontend change:** the app on `:8080` serves the frontend that
  was built into it. Rebuild (`docker compose up --build`) or run against Vite on `:5173`.
