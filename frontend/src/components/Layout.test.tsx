import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, it } from 'vitest'
import { expectAccessible, mockApi, mockPageLoads, renderApp } from '../testing'

const me = { body: { username: 'ana', language: 'it' } }

it("follows the account's language, and stores another choice", async () => {
  const requests = mockApi({ 'GET /auth/me': me, 'PUT /auth/me/language': { status: 204 } })
  const { container } = await renderApp('/', 'en')

  await screen.findByRole('heading', { name: 'Panoramica' })
  expect(screen.getByRole('contentinfo').textContent).toBe(`Sidus Control ${__VERSION__}`)
  expect(document.documentElement.lang).toBe('it')
  await expectAccessible(container)

  const language = screen.getByRole('combobox', { name: 'Lingua' })
  expect((language as HTMLSelectElement).selectedOptions[0].text).toBe('Italiano')
  await userEvent.selectOptions(language, 'English')

  await screen.findByRole('heading', { name: 'Overview' })
  expect(screen.getByRole('combobox', { name: 'Language' })).toBe(language)
  expect(document.documentElement.lang).toBe('en')
  await waitFor(() => expect(requests.at(-1)!.body).toEqual({ language: 'en' }))
})

it('leads to the activity page', async () => {
  mockApi({ 'GET /auth/me': me })
  await renderApp('/')

  const link = await screen.findByRole('link', { name: 'Attività' })
  expect(link.getAttribute('href')).toBe('/activity')
})

it('before the login, changes the language without asking the server', async () => {
  const requests = mockApi({ 'GET /auth/setup': { body: { required: false } } })
  await renderApp('/login', 'it')
  await screen.findByRole('heading', { name: 'Accedi' })
  expect(screen.queryByRole('button', { name: 'Esci' })).toBeNull()
  expect(screen.queryByRole('contentinfo')).toBeNull()

  await userEvent.selectOptions(screen.getByLabelText('Lingua'), 'English')

  await screen.findByRole('heading', { name: 'Log in' })
  expect(requests).toHaveLength(1)
})

it('logs out, leaving nothing in memory', async () => {
  const requests = mockApi({ 'GET /auth/me': me, 'POST /auth/logout': { status: 204 } })
  await renderApp('/')
  const replace = mockPageLoads()

  await userEvent.click(await screen.findByRole('button', { name: 'Esci' }))

  await waitFor(() => expect(replace).toHaveBeenCalledWith('/login'))
  expect(requests.at(-1)).toMatchObject({ method: 'POST', path: '/auth/logout' })
})

it('shows nothing but goes to the login without a session', async () => {
  mockApi({ 'GET /auth/me': { status: 401, body: { code: 'UNAUTHORIZED' } } })
  const replace = mockPageLoads()
  const { container } = await renderApp('/')

  await waitFor(() => expect(replace).toHaveBeenCalledWith('/login'))
  expect(container.textContent).toBe('')
})

it('says so when the panel does not answer', async () => {
  mockApi({})
  const { container } = await renderApp('/')

  expect((await screen.findByRole('alert')).textContent).toMatch(/^The panel is not answering/)
  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Panel unavailable')
  expect(document.title).toBe('Panel unavailable · Sidus Control')
  await expectAccessible(container)
})

it('says so when the logout fails', async () => {
  const none = { body: [] }
  mockApi({ 'GET /auth/me': me, 'GET /servers': none, 'GET /containers': none })
  await renderApp('/')

  await userEvent.click(await screen.findByRole('button', { name: 'Esci' }))

  expect((await screen.findByRole('alert')).textContent).toContain('Il pannello non risponde')
})
