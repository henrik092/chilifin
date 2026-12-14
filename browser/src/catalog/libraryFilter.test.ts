import { readFileSync } from 'node:fs'
import { expect, test } from 'vitest'
import { clean, empty, fields, itemsQuery, kinds, prune, sorts } from './libraryFilter'

// Android's unit tests and the desktop JVM tests consume exactly this file too (LibraryRulesTest).
const cases = JSON.parse(
  readFileSync(
    new URL('../../../player-core/src/jvmTest/resources/library-scenarios.json', import.meta.url),
    'utf8',
  ),
)
type Case = Record<string, unknown> & { name?: string; scope: string; input?: Record<string, unknown> }

const defined = (o: object) => Object.fromEntries(Object.entries(o).filter(([, v]) => v !== undefined))

test('offered sorts, types and filters match the PC and Android', () => {
  for (const c of cases.lists as Case[]) {
    const kind = c.kind as string
    expect(sorts(c.scope, kind), JSON.stringify(c)).toEqual(c.sorts)
    expect(kinds(c.scope), JSON.stringify(c)).toEqual(c.kinds)
    expect(fields(c.scope, kind), JSON.stringify(c)).toEqual(c.fields)
  }
})

test('stored filters are cleaned like on the PC', () => {
  for (const c of cases.clean as Case[]) {
    const cleaned = clean(c.input, c.scope) as Record<string, unknown>
    for (const [key, value] of Object.entries(c.expect as object))
      expect(cleaned[key], `${c.name}: ${key}`).toEqual(value)
  }
})

test('items queries match the PC', () => {
  for (const c of cases.requests as Case[]) {
    const filter = clean(c.input, c.scope)
    expect(defined(itemsQuery(filter, c.scope, c.searching as boolean)), c.name).toEqual(c.expect)
  }
})

test('broken storage never throws and comes back complete', () => {
  for (const stored of [
    null,
    undefined,
    'x',
    7,
    [],
    ['sort', 'Runtime'],
    { sort: { a: 1 }, desc: 'yes', extra: 1 },
  ])
    expect(clean(stored, 'movies')).toEqual(empty)
})

test('a partly typed year is not sent, a complete one is', () => {
  expect(itemsQuery({ ...empty, year: '20' }, 'movies', false).years).toBeUndefined()
  expect(itemsQuery({ ...empty, year: '2008' }, 'movies', false).years).toEqual([2008])
})

test('filter values the server no longer lists are dropped once the lists loaded', () => {
  const filter = { ...empty, genre: 'old', tag: 'Anime', audio: 'ger', subtitle: 'eng' }
  expect(prune(filter, undefined)).toEqual(filter)
  expect(
    prune(filter, {
      Genres: [{ Id: 'new', Name: 'Drama' }],
      Tags: ['Anime'],
      AudioLanguages: [{ Value: 'ger', Name: 'German' }],
      // An older server without language lists keeps the subtitle choice.
    }),
  ).toEqual({ ...filter, genre: '' })
})
