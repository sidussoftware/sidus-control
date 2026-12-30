import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, it, vi } from 'vitest'
import type { Container, ContainerStatus, Server } from '../../api/types'
import type { Language } from '../../i18n'
import {
  aContainer,
  ago,
  aServer,
  expectAccessible,
  holdApi,
  mockApi,
  renderApp,
  text,
} from '../../testing'

const down = { status: 'UNREACHABLE', lastError: 'UNREACHABLE' } as const
const me = (language: Language) => ({ body: { username: 'ana', language } })

function overview(servers: Server[], containers: Container[] = [], language: Language = 'it') {
  const requests = mockApi({
    'GET /auth/me': me(language),
    'GET /servers': { body: servers },
    'GET /containers': { body: containers },
  })
  return { requests, page: renderApp('/', language) }
}

const headlineIs = (name: string) => screen.findByRole('heading', { level: 1, name })
const card = async (name: string) =>
  (await screen.findByRole('heading', { level: 2, name })).closest('section')!
const rows = () => screen.getAllByRole('row').slice(1)

it('shows how the servers and their containers are', async () => {
  const proxy = aServer({ id: 's2', name: 'proxy-01', containersTotal: 2, containersOk: 2 })
  const broken = aContainer({
    id: 'c2',
    app: 'shop-app',
    version: null,
    status: 'UNHEALTHY',
    problem: true,
    statusSince: ago(12),
    cpuPercent: 3.1,
    memoryBytes: 612 * 1024 ** 2,
  })
  const { page } = overview(
    [aServer({ containersTotal: 6, containersOk: 5 }), proxy],
    [aContainer(), broken],
  )

  await headlineIs('Un container da controllare')
  expect(document.title).toBe('Un container da controllare · Sidus Control')
  expect(text(screen.getByText(/2 server su 2 raggiungibili\. Ultimo aggiornamento/))).toMatch(
    / alle \d\d:\d\d\.$/,
  )
  expect(screen.getByRole('link', { name: 'Aggiungi server' }).getAttribute('href')).toBe(
    '/servers/new',
  )

  const apps = await card('apps-01')
  expect(within(apps).getByRole('link').getAttribute('href')).toBe('/servers/s1')
  for (const part of [
    'Raggiungibile',
    'CPU9% di 2 core',
    'RAM58% 2,2 di 3,8 GB',
    'Disco32% 12 di 38 GB',
    'Rete: 1,8 Mbit/s in, 4,2 out',
    'Acceso da 21 giorni',
    '5 container su 6 in salute',
  ]) {
    expect(text(apps)).toContain(part)
  }
  expect(apps.className).not.toMatch(/problem|stale/)
  expect(text(await card('proxy-01'))).toContain('2 container su 2 in salute')

  const headers = screen.getAllByRole('columnheader').map(text)
  expect(headers).toEqual(['App', 'Server', 'Container', 'Versione', 'Stato', 'CPU', 'Memoria'])
  const cells = (row: HTMLElement) => [
    text(within(row).getByRole('rowheader')),
    ...within(row).getAllByRole('cell').map(text),
  ]
  // Problems first; "running for" is since the container started.
  expect(rows().map(cells)).toEqual([
    ['shop-app', 'apps-01', 'app', '–', 'Non risponde al controllo da 12 min', '3%', '612 MB'],
    ['kutt', 'apps-01', 'app', 'v3.2.6', 'Attivo da 21 giorni', '0%', '138 MB'],
  ])
  await expectAccessible((await page).container)
})

it('puts problem containers first', async () => {
  const named = (app: string, status: ContainerStatus, problem = false) =>
    aContainer({ id: app, app, status, problem })
  overview(
    [aServer()],
    [
      named('a', 'OK'),
      named('b', 'STOPPED', true),
      named('c', 'FINISHED'),
      named('d', 'RESTARTING', true),
      named('e', 'OK'),
    ],
  )

  await headlineIs('2 container da controllare')
  expect(rows().map((row) => text(within(row).getByRole('rowheader')))).toEqual([
    'b',
    'd',
    'a',
    'c',
    'e',
  ])
})

it('shows the version, with the name of a short image', async () => {
  const images: [string, string | null][] = [
    ['ghcr.io/example/shop-app:v1.4.0', 'v1.4.0'],
    ['postgres:17', '17'],
    ['postgres:17@sha256:0123456789ab', '17'],
    [`sha256:${'0123456789abcdef'.repeat(4)}`, 'sha256:01234567'],
    ['nginx', null],
  ]
  overview(
    [aServer()],
    images.map(([image, version]) => aContainer({ id: image, image, version })),
  )

  await headlineIs('Tutto in ordine')
  expect(rows().map((row) => text(within(row).getAllByRole('cell')[2]))).toEqual([
    'v1.4.0',
    'postgres:17',
    '17',
    'sha256:01234567',
    '–',
  ])
})

it('shows old values in grey with their time when a server is unreachable', async () => {
  const contact = new Date()
  contact.setMinutes(contact.getMinutes() - 4)
  const time = contact.toLocaleTimeString('it', { hour: '2-digit', minute: '2-digit' })
  overview(
    [
      aServer({
        ...down,
        lastContactAt: contact.toISOString(),
        statusSince: contact.toISOString(),
        containersOk: 0,
      }),
      aServer({ id: 's2', name: 'proxy-01' }),
    ],
    [aContainer({ status: 'UNKNOWN', cpuPercent: null, memoryBytes: null })],
  )

  await headlineIs('apps-01 non risponde')
  expect(screen.getByText(/1 server su 2 raggiungibile\./)).toBeDefined()
  const apps = await card('apps-01')
  expect(apps.className).toContain('stale')
  expect(text(apps)).toContain('Non risponde da 4 min')
  expect(text(apps)).toContain('RAM58%')
  // Just after midnight the date is there too.
  expect(text(apps)).toMatch(new RegExp(`Valori del(le)? .*${time}, ultimo contatto riuscito\\.`))
  expect(text(apps)).not.toContain('in salute')
  expect((await card('proxy-01')).className).not.toContain('stale')
  expect(text(rows()[0])).toContain('Sconosciuto, server irraggiungibile––')
})

it.each([
  ['it', 'Nessuna lettura recente di apps-01', 'Non letto da 4 min', 'nessuna lettura recente'],
  ['en', 'No recent reading of apps-01', 'Not read for 4 min', 'no recent reading'],
] as const)('blames nobody when there are no recent readings (%s)', async (language, ...texts) => {
  const [headline, status, why] = texts
  const old = { status: 'UNREACHABLE', statusSince: ago(4), lastContactAt: ago(4) } as const
  overview(
    [aServer({ ...old, containersOk: 0 })],
    [aContainer({ status: 'UNKNOWN', cpuPercent: null, memoryBytes: null })],
    language,
  )

  await headlineIs(headline)
  const apps = await card('apps-01')
  expect(apps.className).toMatch(/problem.*stale/)
  expect(text(apps)).toContain(status)
  expect(text(apps)).toMatch(/Valori del|Values from/)
  expect(text(rows()[0])).toContain(why)
  expect(document.body.textContent).not.toMatch(
    /non risponde|raggiungibil|answering|cannot be reached|reachable/,
  )
})

it('writes the date too when the values are not of today', async () => {
  overview([aServer({ status: 'UNREACHABLE', lastContactAt: '2026-03-05T12:00:00Z' })])

  expect(text(await card('apps-01'))).toMatch(/Valori del 5 mar, \d\d:\d\d, ultimo contatto/)
})

it('says why the containers are unknown', async () => {
  const servers = [
    aServer({ dockerError: 'DOCKER_UNREACHABLE' }),
    aServer({ id: 's2', status: 'PENDING' }),
    aServer({ id: 's3', status: 'HOST_KEY_CHANGED' }),
    aServer({ id: 's4' }),
  ]
  overview(
    servers,
    servers.map(({ id }) =>
      aContainer({ id, serverId: id, status: 'UNKNOWN', statusSince: ago(5) }),
    ),
  )

  await headlineIs("L'identità di apps-01 è cambiata")
  expect(rows().map((row) => text(within(row).getAllByRole('cell')[3]))).toEqual([
    'Sconosciuto, Docker non risponde',
    'Sconosciuto, server non ancora letto',
    'Sconosciuto, server irraggiungibile',
    'Sconosciuto da 5 min',
  ])
})

it('marks a server without Docker answering, with its values as usual', async () => {
  overview([aServer({ dockerError: 'DOCKER_UNREACHABLE', containersOk: 0 })])

  await headlineIs('Docker non risponde su apps-01')
  const apps = await card('apps-01')
  expect(text(apps)).toContain('Raggiungibile')
  expect(text(apps)).toContain('Docker non risponde')
  expect(apps.className).toContain('problem')
  expect(apps.className).not.toContain('stale')
})

it('has sensible texts for a server never read, and for one without Docker', async () => {
  overview([
    aServer({
      status: 'PENDING',
      confirmed: false,
      lastContactAt: null,
      cores: null,
      uptimeSeconds: null,
      current: null,
      containersTotal: 0,
      containersOk: 0,
    }),
    aServer({ id: 's2', name: 'proxy-01', docker: 'NONE', role: 'READ_ONLY', containersTotal: 0 }),
  ])

  await headlineIs('apps-01 non è ancora stato letto')
  expect(text(await card('apps-01'))).toBe(
    "apps-01Non ancora lettoIl pannello non lo legge finché non confermi l'impronta. Continua l'aggiunta",
  )
  expect(text(await card('proxy-01'))).toContain('Docker non è installato')
  expect(document.body.textContent).not.toMatch(/null|1970|NaN/)
})

it('says that the first values are coming only when the fingerprint is confirmed', async () => {
  overview([aServer({ status: 'PENDING', lastContactAt: null, current: null })])

  const apps = await card('apps-01')
  expect(text(apps)).toBe('apps-01Non ancora lettoI primi valori arrivano entro un minuto.')
  expect(within(apps).getByRole('link').getAttribute('href')).toBe('/servers/s1')
})

it('shows a dash for what is not known yet after the first reading', async () => {
  const first = aServer()
  first.current = {
    ...first.current!,
    cpuPercent: null,
    rxBytesPerSecond: null,
    txBytesPerSecond: null,
  }
  overview([first])

  const apps = text(await card('apps-01'))
  expect(apps).toContain('CPU– di 2 core')
  expect(apps).toContain('Rete: – in, – out')
})

it('warns when the script is outdated, without marking the server as a problem', async () => {
  overview([aServer({ scriptOutdated: true })])

  await headlineIs('Tutto in ordine')
  const apps = await card('apps-01')
  expect(text(apps)).toContain("Rilancia l'installatore.")
  expect(apps.className).not.toContain('problem')
  expect(apps.querySelector('.status-problem')).toBeNull()
})

it('invites to add a server when there are none', async () => {
  const { page } = overview([])

  await headlineIs('Aggiungi il tuo primo server')
  expect(screen.getByRole('link', { name: 'Aggiungi server' })).toBeDefined()
  expect(screen.queryByRole('table')).toBeNull()
  expect(document.body.textContent).not.toContain('Tutto in ordine')
  await expectAccessible((await page).container)
})

it('refreshes every 30 seconds in background and shows the last update time', async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true, now: new Date(2026, 11, 30, 14, 31, 50) })
  const { requests } = overview([aServer({ ...down, statusSince: ago(4) })])
  await screen.findByText(/alle 14:31\./)
  expect(screen.getByText('Non risponde da 4 min')).toBeDefined()
  const calls = () => requests.filter(({ path }) => path !== '/auth/me')
  expect(calls()).toHaveLength(2)

  await act(() => vi.advanceTimersByTimeAsync(30_000))
  await waitFor(() => expect(calls()).toHaveLength(4))
  await screen.findByText(/alle 14:32\./)

  // The times go on also when the data stays the same.
  await act(() => vi.advanceTimersByTimeAsync(60_000))
  expect(text(await card('apps-01'))).toContain('Non risponde da 5 min')
  expect(calls().every(({ headers }) => headers.get('X-Background') === 'true')).toBe(true)
  expect(requests.filter(({ path }) => path === '/auth/me')).toHaveLength(1)
})

it('keeps showing data and says so when a refresh fails', async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true, now: new Date(2026, 11, 30, 14, 31, 50) })
  const down = { status: 500, body: { code: 'INTERNAL_SERVER_ERROR' } }
  mockApi({
    'GET /auth/me': me('it'),
    'GET /servers': [{ body: [aServer()] }, down, { body: [aServer()] }],
    'GET /containers': { body: [aContainer()] },
  })
  await renderApp('/', 'it')
  await headlineIs('Tutto in ordine')

  await act(() => vi.advanceTimersByTimeAsync(30_000))

  expect(text(await screen.findByRole('alert'))).toContain('Aggiornamento non riuscito')
  expect(screen.getByText(/Ultimo aggiornamento alle 14:31\./)).toBeDefined()
  expect(screen.getAllByText('apps-01')).toHaveLength(2)
  // Old data does not say that everything is fine now.
  await headlineIs('Dati non aggiornati')

  await act(() => vi.advanceTimersByTimeAsync(30_000))
  await headlineIs('Tutto in ordine')
  expect(screen.queryByRole('alert')).toBeNull()
})

it('says so when the first load fails, once, until a new try succeeds', async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true })
  const down = { status: 500, body: { code: 'INTERNAL_SERVER_ERROR' } }
  mockApi({
    'GET /auth/me': me('it'),
    'GET /servers': { body: [aServer()] },
    'GET /containers': [down, down, { body: [] }],
  })
  await renderApp('/', 'it')
  const alert = await screen.findByRole('alert')
  expect(text(alert)).toContain('Il pannello ha avuto un problema')
  await headlineIs('Panoramica')

  // The same element, so that a screen reader does not say it again.
  await act(() => vi.advanceTimersByTimeAsync(30_000))
  expect(screen.getByRole('alert')).toBe(alert)

  const release = holdApi('/containers')
  await act(() => vi.advanceTimersByTimeAsync(30_000))
  expect(screen.getByRole('alert')).toBe(alert)
  release()
  await headlineIs('Tutto in ordine')
  expect(screen.queryByRole('alert')).toBeNull()
})

it('keeps the title of the tab true also when the tab is hidden', async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true })
  mockApi({
    'GET /auth/me': me('it'),
    'GET /servers': [{ body: [aServer()] }, { body: [aServer(down)] }],
    'GET /containers': { body: [] },
  })
  await renderApp('/', 'it')
  await headlineIs('Tutto in ordine')
  vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('hidden')

  await act(() => vi.advanceTimersByTimeAsync(30_000))

  await waitFor(() => expect(document.title).toBe('apps-01 non risponde · Sidus Control'))
})

it("counts the time with the server's clock when the browser's is wrong", async () => {
  const headers = { Date: new Date(ago(10)).toUTCString() } // the browser is 10 minutes ahead
  const since = { statusSince: ago(14.5) }
  mockApi({
    'GET /auth/me': { ...me('it'), headers },
    'GET /servers': { body: [aServer({ ...down, ...since })], headers },
    'GET /containers': { body: [aContainer({ status: 'STARTING', statusSince: ago(12.5) })] },
  })
  await renderApp('/', 'it')

  expect(text(await card('apps-01'))).toContain('Non risponde da 4 min')
  expect(text(rows()[0])).toContain('In avvio da 2 min')
})

it('starts a new page from the top', async () => {
  const scrollTo = vi.spyOn(window, 'scrollTo')
  overview([aServer()], [], 'en')
  await card('apps-01')
  expect(scrollTo).not.toHaveBeenCalled()

  await userEvent.click(screen.getByRole('link', { name: 'apps-01' }))

  await waitFor(() => expect(scrollTo).toHaveBeenCalledWith(0, 0))
  expect(document.activeElement).toBe(screen.getByRole('main'))
})
