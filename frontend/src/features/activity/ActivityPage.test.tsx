import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, it } from 'vitest'
import type { Activity } from '../../api/types'
import type { Language } from '../../i18n'
import { expectAccessible, mockApi, renderApp, text } from '../../testing'

const AT = '2026-12-30T12:05:00Z'
const activity = (changes: Partial<Activity> = {}): Activity => ({
  at: AT,
  type: 'LOGIN_OK',
  detail: null,
  ip: '192.0.2.7',
  ...changes,
})

async function activityPage(pages: Activity[][], path = '/activity', language: Language = 'it') {
  const reply = (content: Activity[], number: number) => ({
    body: { content, page: { size: 20, number, totalElements: 99, totalPages: pages.length } },
  })
  const requests = mockApi({
    'GET /auth/me': { body: { username: 'ana', language } },
    'GET /activities?page=7': reply([], 7),
    ...Object.fromEntries(pages.map((p, i) => [`GET /activities?page=${i}`, reply(p, i)])),
  })
  const { container } = await renderApp(path, language)
  return { container, requests }
}

const rows = () => screen.getAllByRole('row').slice(1)

it('lists activities with translated types', async () => {
  const { container } = await activityPage([
    [
      activity({ type: 'SERVER_REMOVED', detail: 'apps-01' }),
      activity({ type: 'LOGIN_BLOCKED', ip: null }),
      activity(),
    ],
  ])

  await screen.findByRole('table', { name: 'Attività' })
  const when = new Date(AT).toLocaleString('it', {
    day: 'numeric',
    month: 'short',
    hour: '2-digit',
    minute: '2-digit',
  })
  const cells = (row: HTMLElement) => within(row).getAllByRole('cell').map(text)
  expect(text(within(rows()[0]).getByRole('rowheader'))).toBe(
    'Server apps-01 tolto, con il suo storico',
  )
  expect(cells(rows()[0])).toEqual([when, '192.0.2.7'])
  expect(text(rows()[1])).toMatch(/Chi ha provato conosceva la password\. Se non eri tu, cambiala/)
  expect(cells(rows()[1])).toEqual([when, '–'])
  expect(text(within(rows()[2]).getByRole('rowheader'))).toBe('Accesso riuscito')
  expect(document.title).toBe('Attività · Sidus Control')
  expect(screen.queryByRole('navigation')).toBeNull()
  await expectAccessible(container)
})

it('goes through the pages, newest first', async () => {
  const { container, requests } = await activityPage([
    [activity({ type: 'LOGIN_FAILED' })],
    [activity({ type: 'ACCOUNT_CREATED' })],
  ])
  await screen.findByText('Pagina 1 di 2')
  expect(screen.queryByRole('link', { name: 'Più recenti' })).toBeNull()

  await userEvent.click(screen.getByRole('link', { name: 'Meno recenti' }))

  await screen.findByText('Account creato')
  await waitFor(() => expect(document.activeElement?.textContent).toBe('Attività'))
  expect(window.location.search).toBe('?page=2')
  expect(screen.getByText('Pagina 2 di 2')).toBeDefined()
  expect(screen.queryByRole('link', { name: 'Meno recenti' })).toBeNull()
  await expectAccessible(container)
  await userEvent.click(screen.getByRole('link', { name: 'Più recenti' }))
  await screen.findByText('Accesso non riuscito')
  const calls = requests.filter(({ path }) => path !== '/auth/me')
  expect(calls.every(({ headers }) => headers.get('X-Background') === 'true')).toBe(true)
})

it('comes back from a page that is not there any more', async () => {
  await activityPage([[activity()], [activity()]], '/activity?page=8')

  await screen.findByText('Nessuna attività.')
  const newer = screen.getByRole('link', { name: 'Più recenti' })
  expect(newer.getAttribute('href')).toBe('/activity?page=2')
})

it('says so when the list does not load', async () => {
  await activityPage([], '/activity?page=3')

  expect(text(await screen.findByRole('alert'))).toContain('Il pannello non risponde')
})
