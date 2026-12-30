import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, it } from 'vitest'
import type { Server } from '../../api/types'
import {
  aHistory,
  aServer,
  expectAccessible,
  goTo,
  holdApi,
  mockApi,
  renderApp,
  text,
} from '../../testing'

const LINE = 'sidus1 key=AAAAexample role=read-only docker=root'
type Replies = Parameters<typeof mockApi>[0]

async function editPage(server: Partial<Server> = {}, replies: Replies = {}) {
  const requests = mockApi({
    'GET /auth/me': { body: { username: 'ana', language: 'it' } },
    'GET /servers/s1': { body: aServer(server) },
    'GET /containers?serverId=s1': { body: [] },
    'GET /servers/s1/metrics?range=24h': { body: aHistory([10, 20]) },
    'GET /servers': { body: [] },
    'GET /containers': { body: [] },
    'PUT /servers/s1': { status: 204 },
    'DELETE /servers/s1': { status: 204 },
    'POST /servers/s1/config-line': { body: { configLine: LINE } },
    ...replies,
  })
  const { container } = await renderApp('/servers/s1/edit', 'it')
  await screen.findByRole('heading', { level: 1, name: /^Modifica/ })
  const sent = (method: string, path = '/servers/s1') =>
    requests.filter((r) => r.method === method && r.path === path)
  return { container, sent }
}

const field = (label: string) => screen.getByLabelText<HTMLInputElement>(label)
const click = (name: string | RegExp, role = 'button') =>
  userEvent.click(screen.getByRole(role, { name }))
async function retype(label: string, value: string) {
  await userEvent.clear(field(label))
  await userEvent.type(field(label), value)
}

it('changes the name, and shows it at once', async () => {
  const { container, sent } = await editPage(
    {},
    { 'GET /servers/s1': [{ body: aServer() }, { body: aServer({ name: 'web-01' }) }] },
  )
  expect(document.title).toBe('Modifica apps-01 · Sidus Control')
  expect(field('Indirizzo o nome host').value).toBe('192.0.2.10')
  await expectAccessible(container)

  await retype('Nome', 'web-01 ')
  await click('Salva')

  await screen.findByRole('heading', { level: 1, name: 'web-01' })
  expect(window.location.pathname).toBe('/servers/s1')
  expect(sent('PUT')[0].body).toEqual({ name: 'web-01', address: '192.0.2.10', sshPort: 22 })
})

it.each([
  ['Porta SSH', '2222', true, '/servers/s1/confirm'],
  ['Indirizzo o nome host', '192.0.2.11', true, '/servers/s1/confirm'],
  ['Indirizzo o nome host', '192.0.2.11', false, '/servers/s1/setup'],
])('leads to the check after changing %s to %s', async (label, value, confirmed, path) => {
  await editPage({ confirmed, status: confirmed ? 'OK' : 'PENDING' })
  if (confirmed) expect(screen.getByText(/^Se cambi indirizzo o porta/)).toBeDefined()

  await retype(label, value)
  await click('Salva')

  await waitFor(() => expect(window.location.pathname).toBe(path))
})

it('keeps what was typed when saving fails', async () => {
  await editPage(
    {},
    { 'PUT /servers/s1': { status: 409, body: { code: 'NAME_TAKEN', field: 'name' } } },
  )
  await retype('Nome', 'web-01')
  await click('Salva')

  await waitFor(() => expect(field('Nome').getAttribute('aria-invalid')).toBe('true'))
  expect(field('Nome').value).toBe('web-01')
  expect(document.activeElement).toBe(field('Nome'))
})

it('new config line from the server page keeps name and address', async () => {
  const { container, sent } = await editPage({ docker: 'ROOTLESS', dockerUser: 'deploy' })
  expect(field('Utente di Docker').value).toBe('deploy')
  expect(text(container)).toMatch(/Lo storico resta\..*sul server/)

  await click(/^Solo leggere/, 'radio')
  await click('Crea la riga')

  expect(await screen.findByText(LINE)).toBeDefined()
  expect(sent('POST', '/servers/s1/config-line')[0].body).toEqual({
    role: 'READ_ONLY',
    docker: 'ROOTLESS',
    dockerUser: 'deploy',
  })
  expect(sent('PUT')).toHaveLength(0)
  expect(field('Nome').value).toBe('apps-01')
  await expectAccessible(container)

  // Another choice: the line shown is no longer that one.
  await click(/^Installazione normale/, 'radio')
  expect(screen.queryByText(LINE)).toBeNull()
})

it('goes back to adding a server that is not confirmed after a new line', async () => {
  await editPage({ confirmed: false, status: 'PENDING' })
  await click(/^Solo leggere/, 'radio')
  await click('Crea la riga')

  await waitFor(() => expect(window.location.pathname).toBe('/servers/s1/setup'))
})

it("removing asks to type the server name and shows 'sudo sidus-setup --remove'", async () => {
  const { container, sent } = await editPage()
  expect(screen.queryByRole('dialog')).toBeNull()
  await click('Togli server')

  const dialog = within(screen.getByRole('dialog', { name: 'Togliere apps-01?' }))
  expect(dialog.getByText(/cancella tutto il suo storico/)).toBeDefined()
  expect(dialog.getByText('sudo sidus-setup --remove')).toBeDefined()
  await expectAccessible(container)

  const name = dialog.getByLabelText<HTMLInputElement>('Per confermare, scrivi apps-01')
  await userEvent.type(name, 'apps-1{Enter}')
  expect(name.getAttribute('aria-invalid')).toBe('true')
  // Said inside the dialog: the rest of the page is hidden while it is open.
  await waitFor(() =>
    expect(text(screen.getByRole('dialog').querySelector('[aria-live]'))).toBe(
      'Il nome non corrisponde.',
    ),
  )
  expect(sent('DELETE')).toHaveLength(0)

  await userEvent.click(dialog.getByRole('button', { name: 'Annulla' }))
  expect(screen.queryByRole('dialog')).toBeNull()
  await click('Togli server')
  expect(name.value).toBe('')

  await userEvent.type(name, ' apps-01 {Enter}')
  await screen.findByRole('heading', { level: 1, name: 'Aggiungi il tuo primo server' })
  expect(sent('DELETE')).toHaveLength(1)
})

it('says why the server was not removed', async () => {
  await editPage(
    {},
    { 'DELETE /servers/s1': { status: 500, body: { code: 'INTERNAL_SERVER_ERROR' } } },
  )
  await click('Togli server')
  await userEvent.type(screen.getByLabelText('Per confermare, scrivi apps-01'), 'apps-01{Enter}')

  const alert = await within(screen.getByRole('dialog')).findByRole('alert')
  expect(text(alert)).toContain('Il pannello ha avuto un problema')
})

it('never keeps what was typed for one server on the page of another', async () => {
  const other = aServer({ id: 's2', name: 'web-02', address: '192.0.2.20' })
  await editPage({}, { 'GET /servers/s2': { body: other } })
  goTo('/servers/s2/edit')
  await screen.findByRole('heading', { level: 1, name: 'Modifica web-02' })
  goTo('/servers/s1/edit')
  await screen.findByRole('heading', { level: 1, name: 'Modifica apps-01' })
  await retype('Nome', 'typed-01')
  await retype('Cartella delle app', '/srv/typed')
  await click('Togli server')
  await userEvent.type(field('Per confermare, scrivi apps-01'), 'typed')

  goTo('/servers/s2/edit')

  await screen.findByRole('heading', { level: 1, name: 'Modifica web-02' })
  expect(field('Nome').value).toBe('web-02')
  expect(field('Cartella delle app').value).toBe('/srv/apps')
  expect(screen.queryByRole('dialog')).toBeNull()
  await click('Togli server')
  expect(field('Per confermare, scrivi web-02').value).toBe('')
})

it.each([
  ['Salva', 'Salvataggio in corso.', 'PUT', '/servers/s1'],
  ['Crea la riga', 'Creazione della riga in corso.', 'POST', '/servers/s1/config-line'],
])('%s: says that it is working, and sends once', async (name, working, method, path) => {
  const { sent } = await editPage()
  const release = holdApi(path, method)
  await click(name)
  expect((await screen.findByText(working)).closest('[role="status"]')).not.toBeNull()
  const button = screen.getByRole('button', { name })
  expect(button.getAttribute('aria-disabled')).toBe('true')
  await userEvent.click(button)

  release()
  await waitFor(() => expect(screen.queryByText(working)).toBeNull())
  expect(sent(method, path)).toHaveLength(1)
})

it('says that it is removing the server, and removes it once', async () => {
  const { sent } = await editPage()
  await click('Togli server')
  const release = holdApi('/servers/s1', 'DELETE')
  await userEvent.type(field('Per confermare, scrivi apps-01'), 'apps-01{Enter}')
  await within(screen.getByRole('dialog')).findByText('Rimozione in corso.')
  const button = screen.getByRole('button', { name: 'Togli e cancella lo storico' })
  expect(button.getAttribute('aria-disabled')).toBe('true')
  await userEvent.click(button)

  release()
  await waitFor(() => expect(window.location.pathname).toBe('/'))
  expect(sent('DELETE')).toHaveLength(1)
})
