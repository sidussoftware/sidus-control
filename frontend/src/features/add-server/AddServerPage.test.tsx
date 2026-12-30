import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, it, vi } from 'vitest'
import type { Server } from '../../api/types'
import type { Language } from '../../i18n'
import {
  aHistory,
  announced,
  aServer,
  expectAccessible,
  goTo,
  holdApi,
  mockApi,
  renderApp,
  text,
} from '../../testing'

const LINE = 'sidus1 key=AAAAexample role=apps docker=root apps-dir=/srv/apps'
const FINGERPRINT = 'SHA256:q3Vt8mZk1LxP0rYw7NcB5dHf2JsAe9UgTi4oKvXnRbM'
type Replies = Parameters<typeof mockApi>[0]

const pending = (changes: Partial<Server> = {}) =>
  aServer({
    status: 'PENDING',
    confirmed: false,
    lastContactAt: null,
    current: null,
    cores: null,
    uptimeSeconds: null,
    ...changes,
  })

async function open(path: string, replies: Replies = {}, language: Language = 'it') {
  const requests = mockApi({
    'GET /auth/me': { body: { username: 'ana', language } },
    'GET /servers': { body: [pending()] },
    'GET /containers': { body: [] },
    'POST /servers': { status: 201, body: { id: 's1', configLine: LINE } },
    'GET /servers/s1': { body: pending() },
    'POST /servers/s1/config-line': { body: { configLine: LINE } },
    'POST /servers/s1/probe': { body: { fingerprint: FINGERPRINT, confirmed: false } },
    'POST /servers/s1/confirm': { status: 204 },
    'GET /containers?serverId=s1': { body: [] },
    'GET /servers/s1/metrics?range=24h': { body: aHistory([10, 20]) },
    ...replies,
  })
  const { container } = await renderApp(path, language)
  const sent = (method: string, path: string) =>
    requests.filter((r) => r.method === method && r.path === path)
  return { container, sent }
}

const field = (label: string) => screen.findByLabelText<HTMLInputElement>(label)
const click = (name: string | RegExp, role = 'button') =>
  userEvent.click(screen.getByRole(role, { name }))
const describedBy = (input: HTMLElement) =>
  (input.getAttribute('aria-describedby') ?? '')
    .split(' ')
    .map((id) => document.getElementById(id)?.textContent)
    .join(' ')

async function describe(address = '192.0.2.10') {
  await userEvent.type(await field('Nome'), ' apps-01 ')
  await userEvent.type(await field('Indirizzo o nome host'), address)
}

const checkButton = () => screen.findByRole('button', { name: 'Verifica collegamento' })
const check = async () => userEvent.click(await checkButton())

it('asks the docker user only for rootless and the folder only for the apps role', async () => {
  const { container, sent } = await open('/servers/new')
  expect((await field('Porta SSH')).value).toBe('22')
  expect((await field('Cartella delle app')).value).toBe('/srv/apps')
  expect(screen.queryByLabelText('Utente di Docker')).toBeNull()
  await expectAccessible(container)

  await click(/^Rootless/, 'radio')
  await userEvent.type(await field('Utente di Docker'), 'deploy')
  await click(/^Solo leggere/, 'radio')
  expect(screen.queryByLabelText('Cartella delle app')).toBeNull()

  // What is hidden is not sent.
  await click(/^Installazione normale/, 'radio')
  expect(screen.queryByLabelText('Utente di Docker')).toBeNull()
  await describe()
  await click('Continua')

  await waitFor(() => expect(sent('POST', '/servers')).toHaveLength(1))
  expect(sent('POST', '/servers')[0].body).toEqual({
    name: 'apps-01',
    address: '192.0.2.10',
    sshPort: 22,
    role: 'READ_ONLY',
    docker: 'ROOT',
  })
})

it('sends the docker user and the folder when they are asked', async () => {
  const { sent } = await open('/servers/new')
  await describe()
  await click(/^Rootless/, 'radio')
  await userEvent.type(await field('Utente di Docker'), 'deploy')
  await click('Continua')

  await waitFor(() => expect(sent('POST', '/servers')).toHaveLength(1))
  expect(sent('POST', '/servers')[0].body).toMatchObject({
    role: 'APPS',
    docker: 'ROOTLESS',
    dockerUser: 'deploy',
    appsDir: '/srv/apps',
  })
})

it('without docker only read-only is possible', async () => {
  const { sent } = await open('/servers/new')
  await describe()
  const apps = screen.getByRole<HTMLInputElement>('radio', { name: 'Preparato per ospitare app' })
  expect(apps.checked).toBe(true)
  expect(describedBy(apps)).toMatch(/dal pannello arriverà in una versione futura/)

  await click('Docker non è installato', 'radio')

  expect(apps.disabled).toBe(true)
  expect(screen.getByRole<HTMLInputElement>('radio', { name: /^Solo leggere/ }).checked).toBe(true)
  expect(screen.queryByLabelText('Cartella delle app')).toBeNull()
  await click('Continua')
  await waitFor(() => expect(sent('POST', '/servers')).toHaveLength(1))
  expect(sent('POST', '/servers')[0].body).toMatchObject({ role: 'READ_ONLY', docker: 'NONE' })
  expect(sent('POST', '/servers')[0].body).not.toHaveProperty('appsDir')
})

it('shows the config line to copy and never a command to run as root; links to the guide on GitHub', async () => {
  const { container } = await open('/servers/new')
  await describe()
  await click('Continua')

  expect(await screen.findByText(LINE)).toBeDefined()
  expect(window.location.pathname).toBe('/servers/s1/setup')
  const guide = screen.getByRole('link', { name: 'guida su GitHub' })
  expect(guide.getAttribute('href')).toMatch(
    /^https:\/\/github\.com\/sidussoftware\/sidus-control\/blob\/(main|v[\d.]+)\/docs\/add-server\.md$/,
  )
  expect(guide.getAttribute('rel')).toBe('noreferrer')
  const visible = container.cloneNode(true) as HTMLElement
  visible.querySelectorAll('dialog').forEach((dialog) => dialog.remove())
  expect(visible.textContent).not.toMatch(/sudo|curl|bash/)
  // Nothing says that it is done, and nothing starts on its own.
  expect(container.textContent).not.toMatch(/riuscito|aggiunto/)
  await expectAccessible(container)
})

it('says when the line is copied, also without a clipboard', async () => {
  const user = userEvent.setup() // brings a clipboard
  await open('/servers/s1/setup')
  await user.click(await screen.findByRole('button', { name: 'Copia la riga' }))
  await screen.findByText('Riga copiata.')
  expect(await navigator.clipboard.readText()).toBe(LINE)

  // As on http: the line is selected, and copied from there.
  vi.stubGlobal('navigator', { ...navigator, clipboard: undefined })
  let selected = ''
  document.execCommand = () => {
    selected = String(getSelection())
    return true
  }
  await user.click(screen.getByRole('button', { name: 'Copia la riga' }))
  await waitFor(() => expect(selected).toBe(LINE))
  await screen.findByText('Riga copiata.')

  document.execCommand = () => false
  await user.click(screen.getByRole('button', { name: 'Copia la riga' }))
  await screen.findByText(/^La riga è selezionata/)
})

it('shows server field errors next to their field', async () => {
  const { container, sent } = await open('/servers/new', {
    'POST /servers': [
      {
        status: 400,
        body: {
          code: 'BAD_REQUEST',
          errors: [{ field: 'sshPort' }, { field: 'appsDir' }],
        },
      },
      { status: 409, body: { code: 'ADDRESS_TAKEN', field: 'address' } },
      { status: 500, body: { code: 'INTERNAL_SERVER_ERROR' } },
    ],
  })
  await describe()
  const port = await field('Porta SSH')
  await userEvent.clear(port)
  await userEvent.type(port, '22x')
  await click('Continua')

  await waitFor(() => expect(port.getAttribute('aria-invalid')).toBe('true'))
  expect(sent('POST', '/servers')[0].body).toMatchObject({ sshPort: null })
  expect(describedBy(port)).toContain('Scrivi un numero da 1 a 65535.')
  expect(describedBy(await field('Cartella delle app'))).toContain('/srv/apps')
  expect(document.activeElement).toBe(port)
  expect(port.value).toBe('22x')
  expect(screen.queryByRole('alert')).toBeNull()
  await expectAccessible(container)

  await userEvent.clear(port)
  await userEvent.type(port, '22')
  await click('Continua')
  const address = await field('Indirizzo o nome host')
  await waitFor(() => expect(address.getAttribute('aria-invalid')).toBe('true'))
  expect(describedBy(address)).toBe("C'è già un server con questo indirizzo e questa porta.")
  expect(port.getAttribute('aria-invalid')).toBeNull()

  await click('Continua')
  expect(text(await screen.findByRole('alert'))).toContain('Il pannello ha avuto un problema')
  expect(address.value).toBe('192.0.2.10')
})

it.each([
  ['UNREACHABLE', undefined, /^Il server non risponde\./],
  ['UNREACHABLE', 'ROOTLESS_SUBNET', /^Il server non risponde\..*Docker rootless.*10\.0\.2/],
  ['KEY_REJECTED', undefined, /non fa entrare il pannello/],
  ['HOST_KEY_CHANGED', undefined, /^L'identità del server è cambiata\..*reinstallato/],
  ['SCRIPT_FAILED', undefined, /lo script non ha funzionato/],
  ['INVALID_RESPONSE', undefined, /non capisce la risposta/],
])('explains each connection error: %s %s', async (code, hint, message) => {
  const { container, sent } = await open('/servers/s1/setup', {
    'POST /servers/s1/probe': { status: 502, body: { code, hint } },
  })
  await check()

  expect(text(await screen.findByRole('alert'))).toMatch(message)
  expect(screen.queryByText(/^SHA256/)).toBeNull()
  expect(sent('POST', '/servers/s1/probe')).toHaveLength(1)
  await expectAccessible(container)
})

it('checks only when asked, one check at a time', async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true })
  const { sent } = await open('/servers/s1/setup')
  const button = await checkButton()
  await screen.findByText(LINE)
  await act(() => vi.advanceTimersByTimeAsync(90_000))
  expect(sent('POST', '/servers/s1/probe')).toHaveLength(0)
  expect(sent('POST', '/servers/s1/config-line')).toHaveLength(1)
  vi.useRealTimers()

  const release = holdApi('/probe')
  await userEvent.click(button)
  expect(button.getAttribute('aria-disabled')).toBe('true')
  expect(screen.getByText(/^Verifica in corso/).closest('[role="status"]')).not.toBeNull()
  await userEvent.click(button)
  // The keyboard stays where it was.
  expect(document.activeElement).toBe(button)

  release()
  await screen.findByText(FINGERPRINT)
  expect(button.getAttribute('aria-disabled')).toBe('false')
  expect(sent('POST', '/servers/s1/probe')).toHaveLength(1)
})

it('adds the server only after the fingerprint is confirmed', async () => {
  const confirmed = pending({ confirmed: true })
  const { container, sent } = await open('/servers/s1/setup', {
    'GET /servers/s1': [{ body: pending() }, { body: pending() }, { body: confirmed }],
    'GET /servers': [{ body: [confirmed] }],
  })
  await check()

  await screen.findByText(FINGERPRINT)
  expect(screen.getByText('Collegamento riuscito')).toBeDefined()
  expect(sent('POST', '/servers/s1/confirm')).toHaveLength(0)
  await expectAccessible(container)

  await click('Annulla')
  expect(screen.queryByText(FINGERPRINT)).toBeNull()
  expect(document.activeElement).toBe(await checkButton())
  expect(sent('POST', '/servers/s1/confirm')).toHaveLength(0)

  await check()
  await screen.findByText(FINGERPRINT)
  await click('Le impronte coincidono, aggiungi')

  await waitFor(() => expect(window.location.pathname).toBe('/servers/s1'))
  expect(sent('POST', '/servers/s1/confirm')[0].body).toEqual({ fingerprint: FINGERPRINT })
  await screen.findByText('I primi valori arrivano entro un minuto.')
})

it('asks to check again when the fingerprint is no longer the same', async () => {
  await open('/servers/s1/setup', {
    'POST /servers/s1/confirm': { status: 409, body: { code: 'FINGERPRINT_MISMATCH' } },
  })
  await check()
  await screen.findByText(FINGERPRINT)
  await click('Le impronte coincidono, aggiungi')

  expect(text(await screen.findByRole('alert'))).toMatch(/^Non confermata: .*impronta diversa/)
  expect(screen.queryByText(FINGERPRINT)).toBeNull()
  expect(document.activeElement).toBe(await checkButton())

  await check()
  await screen.findByText(FINGERPRINT)
  expect(screen.queryByRole('alert')).toBeNull()
})

it('resumes a PENDING server from the overview', async () => {
  const server = pending({ docker: 'ROOTLESS', dockerUser: 'deploy' })
  const { container, sent } = await open('/', {
    'GET /servers': { body: [server] },
    'GET /servers/s1': { body: server },
  })
  await userEvent.click(await screen.findByRole('link', { name: "Continua l'aggiunta" }))

  expect(await screen.findByText(LINE)).toBeDefined()
  // The same settings as before: asking for the line changes nothing.
  expect(sent('POST', '/servers/s1/config-line')[0].body).toEqual({
    role: 'APPS',
    docker: 'ROOTLESS',
    dockerUser: 'deploy',
    appsDir: '/srv/apps',
  })
  expect(text(container)).toContain('apps-01')
  expect(text(container)).toContain('192.0.2.10')
  expect(screen.getByRole('link', { name: 'Modifica i dati' }).getAttribute('href')).toBe(
    '/servers/s1/edit',
  )
  expect(screen.getByRole('button', { name: 'Togli server' })).toBeDefined()
})

it('has nothing to continue when the server is already confirmed', async () => {
  const { sent } = await open('/servers/s1/setup', {
    'GET /servers/s1': { body: pending({ confirmed: true }) },
  })

  await waitFor(() => expect(window.location.pathname).toBe('/servers/s1'))
  expect(sent('POST', '/servers/s1/config-line')).toHaveLength(0)
})

it('has a page for a server that does not exist', async () => {
  await open('/servers/s1/setup', {
    'GET /servers/s1': { status: 404, body: { code: 'NOT_FOUND' } },
  })

  await screen.findByRole('heading', { level: 1, name: 'Server non trovato' })
  expect(document.title).toBe('Server non trovato · Sidus Control')
})

it('confirms a changed identity again', async () => {
  const changed = aServer({ status: 'HOST_KEY_CHANGED', lastError: 'HOST_KEY_CHANGED' })
  const { container, sent } = await open('/servers/s1/confirm', {
    'GET /servers/s1': { body: changed },
  })

  await screen.findByRole('heading', { level: 1, name: "Verifica l'identità di apps-01" })
  expect(text(container)).toMatch(/L'identità del server è cambiata\..*reinstallato/)
  const main = within(screen.getByRole('main'))
  expect(
    main.getByRole('link', { name: 'nuova riga di configurazione' }).getAttribute('href'),
  ).toBe('/servers/s1/edit')
  await expectAccessible(container)
  await check()
  await screen.findByText(FINGERPRINT)
  await click('Le impronte coincidono, conferma')

  await waitFor(() => expect(window.location.pathname).toBe('/servers/s1'))
  expect(sent('POST', '/servers/s1/confirm')).toHaveLength(1)
  expect(announced()).toBe('')
})

it.each(['setup', 'confirm'])(
  'never shows the fingerprint of one server on the page of another: %s',
  async (step) => {
    const known = (changes: Partial<Server>) => ({
      body: aServer({ confirmed: step === 'confirm', ...changes }),
    })
    const { container, sent } = await open(`/servers/s2/${step}`, {
      'GET /servers/s1': known({}),
      'GET /servers/s2': known({ id: 's2', name: 'web-02', address: '192.0.2.20' }),
      'POST /servers/s2/config-line': { body: { configLine: LINE } },
    })
    await checkButton()
    expect(text(container)).toContain('192.0.2.20')
    goTo(`/servers/s1/${step}`)
    await waitFor(() => expect(text(container)).toContain('192.0.2.10'))
    await check()
    await screen.findByText(FINGERPRINT)

    goTo(`/servers/s2/${step}`)

    await waitFor(() => expect(text(container)).toContain('192.0.2.20'))
    expect(screen.queryByText(FINGERPRINT)).toBeNull()
    expect(screen.queryByRole('button', { name: /^Le impronte coincidono/ })).toBeNull()
    expect(sent('POST', '/servers/s1/probe')).toHaveLength(1)
  },
)

it.each([{ address: '192.0.2.11' }, { sshPort: 2222 }])(
  'forgets the fingerprint when another tab changes where the server is: %o',
  async (change) => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    await open('/servers/s1/setup', {
      'GET /servers/s1': [{ body: pending() }, { body: pending() }, { body: pending(change) }],
    })
    await checkButton()
    await screen.findByText(LINE)
    await check()
    await screen.findByText(FINGERPRINT)

    await act(() => vi.advanceTimersByTimeAsync(30_000))

    await screen.findByText(String(Object.values(change)[0]))
    expect(screen.queryByText(FINGERPRINT)).toBeNull()
  },
)

it('has nothing to confirm when the server found is the same as before', async () => {
  const { container } = await open('/servers/s1/confirm', {
    'GET /servers/s1': { body: aServer({ status: 'UNREACHABLE', lastError: 'UNREACHABLE' }) },
    'POST /servers/s1/probe': { body: { fingerprint: FINGERPRINT, confirmed: true } },
  })
  await check()

  const result = await screen.findByText(/è lo stesso server di prima.*niente da confermare/)
  expect(result.closest('[role="status"]')).not.toBeNull()
  expect(screen.queryByText(FINGERPRINT)).toBeNull()
  expect(screen.queryByRole('button', { name: /^Le impronte coincidono/ })).toBeNull()
  await expectAccessible(container)
})

// For example after correcting a wrong address: the panel reads it again only once it is confirmed.
it('still asks to confirm the same server after another one was found in its place', async () => {
  await open('/servers/s1/confirm', {
    'GET /servers/s1': { body: aServer({ status: 'HOST_KEY_CHANGED' }) },
    'POST /servers/s1/probe': { body: { fingerprint: FINGERPRINT, confirmed: true } },
  })
  await check()

  await screen.findByText(FINGERPRINT)
  expect(screen.getByRole('button', { name: 'Le impronte coincidono, conferma' })).toBeDefined()
  expect(screen.queryByText(/niente da confermare/)).toBeNull()
})

it('says that it is adding the server, and adds it once', async () => {
  const { sent } = await open('/servers/new')
  await describe()
  const release = holdApi('/v1/servers', 'POST')
  await click('Continua')
  await screen.findByText('Salvataggio in corso.')
  const button = screen.getByRole('button', { name: 'Continua' })
  expect(button.getAttribute('aria-disabled')).toBe('true')
  await userEvent.click(button)

  release()
  await screen.findByText(LINE)
  expect(sent('POST', '/servers')).toHaveLength(1)
})

it('says that it is confirming, and confirms once', async () => {
  const { sent } = await open('/servers/s1/confirm', { 'GET /servers/s1': { body: aServer() } })
  await check()
  await screen.findByText(FINGERPRINT)
  const release = holdApi('/confirm')
  await click('Le impronte coincidono, conferma')
  await screen.findByText('Conferma in corso.')
  await click('Le impronte coincidono, conferma')

  release()
  await waitFor(() => expect(window.location.pathname).toBe('/servers/s1'))
  expect(sent('POST', '/servers/s1/confirm')).toHaveLength(1)
})

it('does not call back whoever has left during the confirmation', async () => {
  const activities = 'GET /activities?page=0'
  const { sent } = await open('/servers/s1/confirm', {
    'GET /servers/s1': { body: aServer() },
    [activities]: { body: { content: [], page: { number: 0, totalPages: 0 } } },
  })
  await check()
  await screen.findByText(FINGERPRINT)
  const release = holdApi('/confirm')
  await click('Le impronte coincidono, conferma')
  await click('Attività', 'link')
  await screen.findByText('Nessuna attività.')

  release()

  // The page that is open asks again: the confirmation has arrived, and is over.
  await waitFor(() => expect(sent('GET', '/activities?page=0')).toHaveLength(2))
  await act(() => new Promise((resolve) => setTimeout(resolve, 50)))
  expect(sent('POST', '/servers/s1/confirm')).toHaveLength(1)
  expect(window.location.pathname).toBe('/activity')
})

it('asks for the configuration line again when it did not arrive', async () => {
  const failure = { status: 500, body: { code: 'INTERNAL_SERVER_ERROR' } }
  const { container, sent } = await open('/servers/s1/setup', {
    'POST /servers/s1/config-line': [failure, failure, { body: { configLine: LINE } }],
  })
  await screen.findByRole('alert')
  await expectAccessible(container)
  const retry = screen.getByRole('button', { name: 'Riprova' })
  const release = holdApi('/config-line')
  await userEvent.click(retry)
  await screen.findByText('Richiesta in corso.')
  await userEvent.click(retry)
  expect(document.activeElement).toBe(retry)
  release()
  await screen.findByRole('alert')
  expect(sent('POST', '/servers/s1/config-line')).toHaveLength(2)

  await userEvent.click(retry)

  expect(await screen.findByText(LINE)).toBeDefined()
  // The button that had the focus is gone.
  expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Copia la riga' }))
})
