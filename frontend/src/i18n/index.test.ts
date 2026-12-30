import { afterEach, expect, it, vi } from 'vitest'
import i18n, { formatBytes, formatRate, formatSince } from '.'
import en from './en.json'
import it_ from './it.json'

afterEach(() => vi.restoreAllMocks())

type Texts = { [key: string]: string | Texts }

function flatten(texts: Texts, prefix = ''): Record<string, string> {
  return Object.assign(
    {},
    ...Object.entries(texts).map(([key, text]) =>
      typeof text === 'string' ? { [prefix + key]: text } : flatten(text, `${prefix}${key}.`),
    ),
  )
}

const texts = { en: flatten(en), it: flatten(it_) }

it('en.json and it.json have the same keys, none empty', () => {
  expect(Object.keys(texts.it).sort()).toEqual(Object.keys(texts.en).sort())
  for (const text of [...Object.values(texts.en), ...Object.values(texts.it)]) {
    expect(text.trim()).not.toBe('')
  }
})

it.each([
  ['it-CH', 'it'],
  ['it', 'it'],
  ['de', 'en'],
  ['en-GB', 'en'],
])('starts for navigator.language %s in %s', async (browser, language) => {
  vi.spyOn(navigator, 'language', 'get').mockReturnValue(browser)
  vi.resetModules()

  const { default: fresh } = await import('.')

  expect(fresh.language).toBe(language)
  expect(document.documentElement.lang).toBe(language)
})

it('has a text for every code of the backend', () => {
  const sources: string[] = Object.values(
    import.meta.glob('../../../backend/src/main/java/**/*.java', {
      query: '?raw',
      import: 'default',
      eager: true,
    }),
  )
  const java = sources.join('\n')
  const all = (pattern: RegExp) => [...java.matchAll(pattern)].map((match) => match[1])
  const reasons = java.match(/enum Reason \{(.*?)\n {2}\}/s)![1].replace(/\/\*.*?\*\//gs, '')
  const codes = [
    // Every constant-like text, so that a new code cannot be missed.
    ...all(/"([A-Z][A-Z_]{3,})"/g).filter((text) => text !== 'LC_ALL'),
    ...(reasons.match(/[A-Z_]+/g) ?? []),
    ...all(/ErrorResponseException\(\s*HttpStatus\.(\w+)/g),
    'BAD_REQUEST', // the framework's own
    'INTERNAL_SERVER_ERROR',
    'NETWORK', // the client's own
    'UNKNOWN',
  ]

  expect(codes).toEqual(expect.arrayContaining(['ADDRESS_TAKEN', 'KEY_REJECTED', 'NOT_FOUND']))
  for (const code of codes) {
    for (const language of ['en', 'it'] as const) {
      const key = `errors.${code}`
      expect(texts[language][key] ?? texts[language][`${key}_other`], key).toBeDefined()
    }
  }
})

it.each([
  [59, '59 min', '59 min'],
  [60, '1 ora', '1 hour'],
  [23 * 60 + 59, '23 ore', '23 hours'],
  [24 * 60, '1 giorno', '1 day'],
  [-5, '1 min', '1 min'], // the clocks of browser and panel differ
])('writes a duration of %i minutes', async (minutes, italian, english) => {
  const now = new Date('2026-01-22T12:00:00Z')
  const since = () =>
    formatSince(new Date(now.getTime() - minutes * 60_000), now).replace('\u00a0', ' ')

  await i18n.changeLanguage('it')
  expect(since()).toBe(italian)
  await i18n.changeLanguage('en')
  expect(since()).toBe(english)
})

it('writes sizes, rates and durations in the current language', async () => {
  const now = new Date('2026-01-22T12:00:00Z')
  const all = () =>
    [
      formatBytes(612 * 1024 ** 2),
      formatBytes(3.8 * 1024 ** 3),
      formatBytes(38 * 1024 ** 3),
      formatBytes(0),
      formatBytes(1023.4 * 1024 ** 2),
      formatBytes(1024 ** 3 - 1),
      formatRate(225_000),
      formatRate(5_000),
      formatSince('2026-01-22T11:48:00Z', now),
      formatSince('2026-01-22T11:59:50Z', now),
      formatSince('2026-01-22T09:00:00Z', now),
      formatSince(new Date('2026-01-01T12:00:00Z'), now),
    ].map((text) => text.replaceAll('\u00a0', ' '))

  await i18n.changeLanguage('it')
  expect(all()).toEqual([
    '612 MB',
    '3,8 GB',
    '38 GB',
    '0 byte',
    '1023 MB',
    '1 GB',
    '1,8 Mbit/s',
    '0,04 Mbit/s',
    '12 min',
    '1 min',
    '3 ore',
    '21 giorni',
  ])

  await i18n.changeLanguage('en')
  expect(all()).toEqual([
    '612 MB',
    '3.8 GB',
    '38 GB',
    '0 byte',
    '1,023 MB',
    '1 GB',
    '1.8 Mbit/s',
    '0.04 Mbit/s',
    '12 min',
    '1 min',
    '3 hours',
    '21 days',
  ])
})
