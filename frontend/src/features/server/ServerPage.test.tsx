import { act, fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, expect, it, vi } from 'vitest'
import type { Server } from '../../api/types'
import type { Language } from '../../i18n'
import {
  aContainer,
  aHistory,
  aServer,
  expectAccessible,
  goTo,
  holdApi,
  mockApi,
  renderApp,
  text,
} from '../../testing'
import './ServerPage' // loaded on demand, with its charts: on a busy machine the first test would not wait enough

const RANGES = ['1h', '6h', '24h', '7d', '30d']
type Replies = Parameters<typeof mockApi>[0]

async function serverPage(
  server: Partial<Server> = {},
  values: (number | null)[] = [10, 20, 30],
  replies: Replies = {},
  language: Language = 'it',
) {
  const requests = mockApi({
    'GET /auth/me': { body: { username: 'ana', language } },
    'GET /servers/s1': { body: aServer(server) },
    'GET /containers?serverId=s1': { body: [aContainer()] },
    ...Object.fromEntries(
      RANGES.map((range) => [`GET /servers/s1/metrics?range=${range}`, { body: aHistory(values) }]),
    ),
    ...replies,
  })
  const { container } = await renderApp('/servers/s1', language)
  return { requests, container }
}

beforeEach(() => {
  // In jsdom all texts have no size, and Recharts leaves out the labels that have no room.
  const size = { width: 30, height: 20 } as DOMRect
  vi.spyOn(Element.prototype, 'getBoundingClientRect').mockReturnValue(size)
})

const nameIs = (name: string) => screen.findByRole('heading', { level: 1, name })
const chart = async (name: RegExp) => screen.findByRole('application', { name })
const line = (svg: Element) => svg.querySelector('.recharts-area-curve')!.getAttribute('d')!

it('shows the server, its history and its containers', async () => {
  const { container } = await serverPage()

  await nameIs('apps-01')
  expect(document.title).toBe('apps-01 · Sidus Control')
  expect(screen.getByRole('link', { name: 'Torna alla panoramica' }).getAttribute('href')).toBe('/')
  const page = text(container)
  for (const part of [
    'Raggiungibile',
    '2 core, 3,8 GB di RAM, 38 GB di disco. Acceso da 21 giorni.',
    'Preparato per ospitare app nella cartella /srv/apps.',
    'Ultimo aggiornamento alle ',
  ]) {
    expect(page).toContain(part)
  }
  await chart(/^CPU/)
  const figures = screen.getAllByRole('figure').map(text)
  expect(figures[0]).toMatch(/^CPU \(%\)adesso9% ?utilizzo/)
  expect(figures[1]).toMatch(/^RAM \(%\)adesso58% ?di 3,8 GB/)
  expect(figures[2]).toMatch(/^Disco \(%\)adesso32% ?di 38 GB/)
  expect(figures[3]).toMatch(/^Rete \(Mbit\/s\)adesso1,8 ?in entrata4,2 ?in uscita/)
  expect(screen.getAllByRole('columnheader').map(text)).not.toContain('Server')
  expect(text(screen.getByRole('rowheader'))).toBe('kutt')
  await expectAccessible(container)
})

it('range buttons load 1h 6h 24h 7d 30d, 24h first', async () => {
  const { requests } = await serverPage()
  await chart(/^CPU/)
  const asked = () =>
    requests.filter(({ path }) => path.includes('metrics')).map(({ path }) => path.split('=')[1])
  expect(asked()).toEqual(['24h'])
  const buttons = within(screen.getByRole('group', { name: 'Periodo' })).getAllByRole('button')
  expect(buttons.map(text)).toEqual(['1 h', '6 h', '24 h', '7 g', '30 g'])
  expect(buttons.map((b) => b.getAttribute('aria-pressed') === 'true').indexOf(true)).toBe(2)

  for (const button of [buttons[0], buttons[1], buttons[3], buttons[4]]) {
    await userEvent.click(button)
  }

  await waitFor(() => expect(asked()).toEqual(['24h', '1h', '6h', '7d', '30d']))
  expect(buttons[4].getAttribute('aria-pressed')).toBe('true')
  // In the address, so that it survives a reload; and whoever clicks is not an idle tab.
  expect(window.location.search).toBe('?range=30d')
  expect(requests.filter(({ path }) => path === '/auth/me').length).toBeGreaterThan(1)
})

it('keeps the previous chart while another range loads', async () => {
  const { container } = await serverPage()
  await chart(/^CPU/)
  const release = holdApi('range=7d')

  await userEvent.click(screen.getByRole('button', { name: '7 g' }))

  await waitFor(() => expect(container.querySelector('[aria-busy="true"]')).not.toBeNull())
  expect(await chart(/^CPU/)).toBeDefined()
  release()
  await waitFor(() => expect(container.querySelector('[aria-busy="true"]')).toBeNull())
})

it("never shows the charts of another server while a server's own load", async () => {
  await serverPage({}, [10, 20], {
    'GET /servers/s2': { body: aServer({ id: 's2', name: 'proxy-01' }) },
    'GET /containers?serverId=s2': { body: [] },
    'GET /servers/s2/metrics?range=24h': { body: aHistory([50, 60]) },
  })
  await chart(/^CPU.*media 15%/)
  const release = holdApi('/servers/s2/metrics')

  goTo('/servers/s2')

  await nameIs('proxy-01')
  expect(screen.queryByRole('application')).toBeNull()
  release()
  await chart(/^CPU.*media 55%/)
})

it('choosing a range does not move the page, also after a reload', async () => {
  const scrollTo = vi.spyOn(window, 'scrollTo')
  await serverPage()
  await chart(/^CPU/)

  await userEvent.click(screen.getByRole('button', { name: '7 g' }))

  await waitFor(() => expect(window.location.search).toBe('?range=7d'))
  expect(scrollTo).not.toHaveBeenCalled()
})

it('a missing minute breaks the line instead of dropping to zero', async () => {
  await serverPage({}, [10, 20, null, 30, 40])

  // Two pieces: each one starts with a "move to".
  expect(line(await chart(/^CPU/)).match(/M/g)).toHaveLength(2)
  expect(line(await chart(/^CPU/))).not.toMatch(/,158(\D|$)/) // the height of zero
})

it('shows a point that is alone between two gaps', async () => {
  await serverPage({}, [10, 20, null, 30, null, 40, 50])

  expect((await chart(/^CPU/)).querySelectorAll('.isolated-point')).toHaveLength(1)
})

it('tooltip shows average and maximum; the chart has a text summary for screen readers', async () => {
  await serverPage({}, [10, null, 30], {}, 'en')
  const cpu = await chart(/^CPU \(%\), .+ – .+\. average 20%, maximum 60%\.$/)
  await chart(/^Network \(Mbit\/s\), .+\. in: average 0.Mbit\/s, maximum 0.Mbit\/s\. out: /)
  const tooltip = () => {
    const box = cpu.closest('figure')!.querySelector<HTMLElement>('.recharts-tooltip-wrapper')!
    return box.style.visibility === 'hidden' ? 'hidden' : text(box)
  }

  // With the keyboard.
  act(() => cpu.focus())
  await waitFor(() => expect(tooltip()).toMatch(/average 10%, maximum 20%$/))
  fireEvent.keyDown(cpu, { key: 'ArrowRight' })
  await waitFor(() => expect(tooltip()).toMatch(/No data$/))
  fireEvent.keyDown(cpu, { key: 'ArrowRight' })
  await waitFor(() => expect(tooltip()).toMatch(/average 30%, maximum 60%$/))
})

it.each([
  [[0, 0], '0.1'], // an idle server does not get a scale of its own noise
  [[100_000, 212_500], '2'],
  [[100_000, 300_000], '5'],
  [[625_000, 1_100_000], '10'],
])('the network scale starts at 0 and ends at a round number above %j', async (values, top) => {
  await serverPage({}, values, {}, 'en')
  await chart(/^Network/)

  const figure = screen.getAllByRole('figure')[3]
  const ticks = [...figure.querySelectorAll('.recharts-cartesian-axis-tick-value')]
  expect(ticks.map(text)).toEqual(['0', String(Number(top) / 2), top])
})

it('has a text for an empty history', async () => {
  await serverPage({ status: 'PENDING', lastContactAt: null, cores: null, current: null }, [
    null,
    null,
  ])

  await nameIs('apps-01')
  expect(await screen.findAllByText('Nessun dato in questo periodo.')).toHaveLength(4)
  expect(document.body.textContent).not.toMatch(/null|1970|NaN|adesso/)
  expect(screen.getByText('Non ancora letto')).toBeDefined()
})

it('says why a server does not answer, and of when its values are', async () => {
  await serverPage(
    {
      status: 'UNREACHABLE',
      lastError: 'KEY_REJECTED',
      lastContactAt: '2026-03-05T12:00:00Z',
      statusSince: '2026-03-05T12:00:00Z',
    },
    [10, 20],
  )

  await nameIs('apps-01')
  expect(screen.getByText(/^Non risponde da \d+ giorni/)).toBeDefined()
  expect(screen.getByText(/non fa entrare il pannello/)).toBeDefined()
  expect(screen.getByText(/Valori del 5 mar, \d\d:\d\d, ultimo contatto riuscito/)).toBeDefined()
  await chart(/^CPU/)
  expect(text(screen.getAllByRole('figure')[0])).toMatch(/^CPU \(%\)5 mar, \d\d:\d\d/)
})

it('leads to the edit page, and to a new confirmation when the identity has changed', async () => {
  await serverPage({ status: 'HOST_KEY_CHANGED', lastError: 'HOST_KEY_CHANGED' })

  const edit = await screen.findByRole('link', { name: 'Modifica' })
  expect(edit.getAttribute('href')).toBe('/servers/s1/edit')
  expect(screen.getByText(/^L'identità del server è cambiata/)).toBeDefined()
  const confirm = screen.getByRole('link', { name: 'Verifica e conferma' })
  expect(confirm.getAttribute('href')).toBe('/servers/s1/confirm')
})

it.each([
  ['DOCKER_UNREACHABLE', /Docker non risponde su questo server/],
  ['SOMETHING_NEWER', /Docker non risponde su questo server/],
])('says so when Docker does not answer: %s', async (dockerError, message) => {
  await serverPage({ dockerError })

  expect(await screen.findByText(message)).toBeDefined()
  expect(screen.getByText('Raggiungibile')).toBeDefined()
})

it('has its own texts for a read-only server without Docker, with an old script', async () => {
  await serverPage(
    { role: 'READ_ONLY', docker: 'NONE', appsDir: null, scriptOutdated: true },
    [10],
    { 'GET /containers?serverId=s1': { body: [] } },
  )

  expect(await screen.findByText(/^Sola lettura: non è preparato per ospitare app/)).toBeDefined()
  expect(screen.getByText(/^Docker non è installato/)).toBeDefined()
  expect(screen.getByText(/Rilancia l'installatore/)).toBeDefined()
})

it.each([
  [404, 'NOT_FOUND'],
  [400, 'BAD_REQUEST'], // an id that is not even an id
])('has a page for a server that does not exist (%i)', async (status, code) => {
  vi.useFakeTimers({ shouldAdvanceTime: true })
  const { container } = await serverPage({}, [], {
    'GET /servers/s1': { status, body: { code } },
    'GET /containers?serverId=s1': { status, body: { code } },
  })

  await nameIs('Server non trovato')
  expect(document.title).toBe('Server non trovato · Sidus Control')
  expect(screen.getByRole('link', { name: 'Torna alla panoramica' })).toBeDefined()
  expect(screen.queryByRole('alert')).toBeNull()

  // Also while it is asked again.
  holdApi('/servers/s1')
  await act(() => vi.advanceTimersByTimeAsync(30_000))
  await nameIs('Server non trovato')
  vi.useRealTimers() // axe waits for them
  await expectAccessible(container)
})

it('refreshes all in background, and leaves when the server has been removed', async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true })
  const { requests } = await serverPage({}, [10, 20], {
    'GET /servers/s1': [
      { body: aServer() },
      { body: aServer({ name: 'apps-02' }) },
      { status: 404, body: { code: 'NOT_FOUND' } },
    ],
  })
  await nameIs('apps-01')
  await chart(/^CPU/)

  await act(() => vi.advanceTimersByTimeAsync(30_000))
  await nameIs('apps-02')
  const calls = requests.filter(({ path }) => path !== '/auth/me')
  expect(calls).toHaveLength(6)
  expect(calls.every(({ headers }) => headers.get('X-Background') === 'true')).toBe(true)

  await act(() => vi.advanceTimersByTimeAsync(30_000))
  await nameIs('Server non trovato')
})

it('says so when a refresh or a range fails, and keeps the rest', async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true })
  const down = { status: 500, body: { code: 'INTERNAL_SERVER_ERROR' } }
  await serverPage({}, [10, 20], {
    'GET /servers/s1/metrics?range=24h': [{ body: aHistory([10, 20]) }, down],
    'GET /servers/s1/metrics?range=7d': down,
  })
  await chart(/^CPU/)

  await act(() => vi.advanceTimersByTimeAsync(30_000))
  expect(text(await screen.findByRole('alert'))).toContain('Aggiornamento non riuscito')
  expect(await chart(/^CPU/)).toBeDefined()
  expect(text(screen.getAllByRole('figure')[0])).not.toContain('adesso')

  fireEvent.click(screen.getByRole('button', { name: '7 g' }))
  await waitFor(() =>
    expect(text(screen.getByRole('alert'))).toContain('Il pannello ha avuto un problema'),
  )
  expect(screen.getByRole('table')).toBeDefined()

  // While it tries again, the charts of the other range do not come back.
  const alert = screen.getByRole('alert')
  holdApi('range=7d')
  await act(() => vi.advanceTimersByTimeAsync(30_000))
  expect(screen.getByRole('alert')).toBe(alert)
  expect(screen.queryByRole('application')).toBeNull()

  // The error is that of this range, not of the next one, which is still loading.
  holdApi('range=30d')
  fireEvent.click(screen.getByRole('button', { name: '30 g' }))
  await waitFor(() => expect(screen.queryByRole('alert')).toBeNull())
})

it('offers a reload when the page itself breaks, as when its file is gone after an update', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  await serverPage({}, [])

  expect(await screen.findByRole('button', { name: 'Ricarica la pagina' })).toBeDefined()
  await nameIs('Pannello non disponibile')
})
