import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, it } from 'vitest'
import '../features/server/ServerPage' // loaded on demand: see ServerPage.test
import { aHistory, aServer, goTo, holdApi, mockApi, renderApp } from '../testing'
import type { Server } from './types'

type Replies = Parameters<typeof mockApi>[0]

const pending = aServer({ status: 'PENDING', confirmed: false, lastContactAt: null, current: null })
const confirmed = { ...pending, confirmed: true }
const heading = (name: string) => screen.findByRole('heading', { name })
const click = (name: string, role = 'button') => userEvent.click(screen.getByRole(role, { name }))

/** Starts from the overview, so that it is in memory when something changes. */
async function overview(before: Server[], after: Server[], replies: Replies = {}) {
  mockApi({
    'GET /auth/me': { body: { username: 'ana', language: 'it' } },
    'GET /servers': [{ body: before }, { body: after }],
    'GET /containers': { body: [] },
    'GET /containers?serverId=s1': { body: [] },
    'GET /servers/s1/metrics?range=24h': { body: aHistory([10, 20]) },
    'POST /servers/s1/config-line': { body: { configLine: 'sidus1' } },
    'POST /servers/s1/probe': { body: { fingerprint: 'SHA256:x', confirmed: false } },
    'POST /servers/s1/confirm': { status: 204 },
    'POST /servers': { status: 201, body: { id: 's1' } },
    'PUT /servers/s1': { status: 204 },
    'DELETE /servers/s1': { status: 204 },
    ...replies,
  })
  await renderApp('/', 'it')
  await heading(before[0]?.name ?? 'Aggiungi il tuo primo server')
}

/** Back on the overview, what was there before the change does not show even for a moment. */
async function expectFresh(before: string, after: string) {
  const release = holdApi('/v1/servers', 'GET')
  goTo('/')
  await waitFor(() => expect(document.title).not.toMatch(/Aggiungi server|web-01/))
  expect(screen.getByRole('main').textContent).not.toContain(before)
  release()
  await waitFor(() => expect(screen.getByRole('main').textContent).toContain(after))
}

it('the overview has a server as soon as it is added', async () => {
  await overview([], [pending], { 'GET /servers/s1': { body: pending } })
  await click('Aggiungi server', 'link')
  await userEvent.type(await screen.findByLabelText('Nome'), 'apps-01')
  await click('Continua')
  await screen.findByText('sidus1')

  await expectFresh('Aggiungi il tuo primo server', 'apps-01')
})

it('the overview has the new name as soon as a server is changed', async () => {
  const renamed = aServer({ name: 'web-01' })
  await overview([aServer()], [renamed], {
    'GET /servers/s1': [{ body: aServer() }, { body: renamed }],
  })
  goTo('/servers/s1/edit')
  await userEvent.type(await screen.findByLabelText('Nome'), 'x')
  await click('Salva')
  await heading('web-01')

  await expectFresh('apps-01', 'web-01')
})

it('the overview knows that a server is confirmed as soon as it is', async () => {
  await overview([pending], [confirmed], {
    'GET /servers/s1': [{ body: pending }, { body: pending }, { body: confirmed }],
  })
  await click("Continua l'aggiunta", 'link')
  await screen.findByText('sidus1')
  await click('Verifica collegamento')
  await screen.findByText('SHA256:x')
  await click('Le impronte coincidono, aggiungi')
  await waitFor(() => expect(window.location.pathname).toBe('/servers/s1'))
  await heading('apps-01')

  await expectFresh("Continua l'aggiunta", 'I primi valori arrivano entro un minuto.')
})

it('a server that was removed shows nowhere, not even going back to its page', async () => {
  await overview([aServer()], [], {
    'GET /servers/s1': [
      { body: aServer() },
      { body: aServer() },
      { status: 404, body: { code: 'NOT_FOUND' } },
    ],
  })
  await click('apps-01', 'link')
  await heading('apps-01')
  await click('Modifica', 'link')
  await heading('Modifica apps-01')
  await click('Togli server')
  const release = holdApi('/v1/servers', 'GET')
  await userEvent.type(screen.getByLabelText('Per confermare, scrivi apps-01'), 'apps-01{Enter}')
  await waitFor(() => expect(window.location.pathname).toBe('/'))
  expect(screen.getByRole('main').textContent).not.toContain('apps-01')
  release()
  await heading('Aggiungi il tuo primo server')

  goTo('/servers/s1')
  await heading('Server non trovato')
  expect(screen.getByRole('main').textContent).not.toContain('apps-01')
})
