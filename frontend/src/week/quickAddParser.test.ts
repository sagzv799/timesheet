import { describe, expect, it } from 'vitest'
import type { ProjectView } from '../api/types'
import { parseQuickEntry, suggest, type QuickContext } from './quickAddParser'

const project = (id: number, code: string, name: string, tasks: string[], archivedTasks: string[] = []): ProjectView => ({
  id, code, name, client: '', billable: true, archived: false,
  tasks: [
    ...tasks.map((t, i) => ({ id: id * 10 + i, name: t, archived: false })),
    ...archivedTasks.map((t, i) => ({ id: id * 10 + 5 + i, name: t, archived: true })),
  ],
})

const projects = [
  project(1, 'ACME', 'Website', ['Development', 'Design', 'Meetings']),
  project(2, 'GLOBEX', 'Migration', ['Data migration', 'Support']),
  project(3, 'INTERNAL', 'Internal', ['Training'], ['Old admin']),
  project(4, 'AC', 'Air conditioning', ['Install']),
]

// The week of Mon 7 Dec 2026; today is Wednesday the 9th; the weekend is submitted.
const ctx: QuickContext = {
  projects,
  weekStart: '2026-12-07',
  today: '2026-12-09',
  editableDays: ['2026-12-07', '2026-12-08', '2026-12-09', '2026-12-10', '2026-12-11'],
}

const ok = (text: string, c: QuickContext = ctx) => {
  const result = parseQuickEntry(text, c)
  if (!result.ok) throw new Error(`expected "${text}" to parse, got: ${result.error}`)
  return result.entry
}
const error = (text: string, c: QuickContext = ctx) => {
  const result = parseQuickEntry(text, c)
  if (result.ok) throw new Error(`expected "${text}" to be refused`)
  return result.error
}

describe('parseQuickEntry', () => {
  it('reads project/task, duration and note, on today', () => {
    expect(ok('acme/dev 1.5 fixed login bug')).toEqual({
      date: '2026-12-09', projectId: 1, taskId: 10, duration: '1.5', note: 'fixed login bug', label: 'ACME · Development',
    })
  })

  it('ignores case and extra spaces, and the note can be empty', () => {
    expect(ok('  ACME/DES   2  ')).toMatchObject({ taskId: 11, duration: '2', note: '' })
  })

  it.each([
    ['mon', '2026-12-07'], ['tue', '2026-12-08'], ['tu', '2026-12-08'], ['thursday', '2026-12-10'],
    ['FRI', '2026-12-11'], ['today', '2026-12-09'], ['yesterday', '2026-12-08'],
  ])('a leading "%s" means %s', (day, date) => {
    expect(ok(`${day} acme/dev 1`).date).toBe(date)
  })

  it.each(['1.5', '.75', '1:30', '90m', '2h', '1h30', '1h30m', '8'])('accepts the duration %s as typed', (d) => {
    expect(ok(`acme/dev ${d}`).duration).toBe(d)
  })

  it('an exact project code beats a longer one that starts the same', () => {
    expect(ok('ac/inst 1').projectId).toBe(4)
    expect(ok('acm/dev 1').projectId).toBe(1)
  })

  it('task names with spaces can be typed with dashes or squashed', () => {
    expect(ok('globex/data-mig 3').taskId).toBe(20)
    expect(ok('globex/datamigration 3').taskId).toBe(20)
  })

  it('a project with one active task needs no task (archived tasks don’t count)', () => {
    expect(ok('internal 45m reading group')).toMatchObject({ projectId: 3, taskId: 30, label: 'INTERNAL · Training' })
  })

  it('reports what it can’t decide instead of guessing', () => {
    expect(error('acme/d 1')).toBe('"d" could be Development or Design. Type a bit more.')
    expect(error('acme 1')).toBe('Which ACME task? acme/development, acme/design, acme/meetings')
    expect(error('a/x 1')).toBe('"a" could be ACME or AC. Type a bit more.')
    expect(error('nope/dev 1')).toBe('No project matches "nope".')
    expect(error('acme/zzz 1')).toBe('No ACME task matches "zzz".')
    expect(error('internal/old 1')).toBe('No INTERNAL task matches "old".') // archived
  })

  it('needs a duration, and a duration-shaped one', () => {
    expect(error('acme/dev')).toBe('How long on ACME? e.g. 1.5, 1:30 or 90m')
    expect(error('acme/dev lots of work')).toBe('"lots" doesn\'t look like a duration. Try 1.5, 1:30 or 90m')
  })

  it('won’t put time on a day you can’t change', () => {
    expect(error('sat acme/dev 1')).toBe("Sat 12 Dec can't be changed (submitted, closed, or not in this week).")
  })

  it('on a week that isn’t this one, asks for a day rather than guessing', () => {
    const lastWeek = { ...ctx, weekStart: '2026-11-30', editableDays: ['2026-11-30', '2026-12-01'] }
    expect(error('acme/dev 1', lastWeek)).toBe('Start with a day (mon–sun): today isn’t an open day in this week.')
    expect(ok('tue acme/dev 1', lastWeek).date).toBe('2026-12-01')
  })

  it('an empty line explains the format', () => {
    expect(error('   ')).toContain('acme/dev 1.5')
  })
})

describe('suggest', () => {
  it('while typing the project, suggests projects', () => {
    expect(suggest('ac', ctx).items.map((s) => s.completion)).toEqual(['acme/', 'ac/'])
    expect(suggest('glo', ctx)).toEqual({ start: 0, items: [{ completion: 'globex/', label: 'GLOBEX · Migration' }] })
  })

  it('after the slash, suggests that project’s active tasks', () => {
    expect(suggest('acme/', ctx).items.map((s) => s.completion))
      .toEqual(['acme/development', 'acme/design', 'acme/meetings'])
    expect(suggest('globex/d', ctx).items).toEqual([{ completion: 'globex/data-migration', label: 'GLOBEX · Data migration' }])
    expect(suggest('internal/', ctx).items.map((s) => s.label)).toEqual(['INTERNAL · Training'])
  })

  it('works after a leading day, and says where the word starts', () => {
    expect(suggest('tue acme/me', ctx)).toEqual({ start: 4, items: [{ completion: 'acme/meetings', label: 'ACME · Meetings' }] })
  })

  it('stays quiet everywhere else: the duration, the note, an empty word', () => {
    expect(suggest('acme/dev 1', ctx).items).toEqual([])
    expect(suggest('acme/dev 1 ac', ctx).items).toEqual([])
    expect(suggest('acme/dev ', ctx).items).toEqual([])
    expect(suggest('', ctx).items).toEqual([])
  })
})
