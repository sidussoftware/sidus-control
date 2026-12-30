import { act, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, it } from 'vitest'
import { announced, expectAccessible, mockApi, renderApp } from '../../testing'

const SECRET = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567'
const base = {
  'GET /auth/setup': { body: { required: true } },
  'POST /auth/setup/start': {
    body: { secret: SECRET, otpauthUri: `otpauth://totp/Sidus%20Control:x?secret=${SECRET}` },
  },
  'GET /auth/me': { body: { username: 'ana', language: 'en' } },
}
const next = () => userEvent.click(screen.getByRole('button', { name: 'Continue' }))
const finish = () => userEvent.click(screen.getByRole('button', { name: 'Create account' }))
const back = () => userEvent.click(screen.getByRole('button', { name: 'Back' }))
const value = (label: string) => (screen.getByLabelText(label) as HTMLInputElement).value

async function fillUntilQr() {
  await userEvent.type(await screen.findByLabelText('Setup code'), ' c0de ')
  await next()
  await userEvent.type(await screen.findByLabelText('Username'), 'ana')
  await userEvent.type(screen.getByLabelText('Password'), 'long password')
  await next()
  await screen.findByRole('img')
}

it('first access: code → username and password → QR and typed secret → 6 digit code', async () => {
  const requests = mockApi({ ...base, 'POST /auth/setup': { status: 204 } })
  const { container } = await renderApp('/setup')

  await userEvent.type(await screen.findByLabelText('Setup code'), ' c0de ')
  await expectAccessible(container)
  await next()

  const second = await screen.findByRole('heading', { level: 2, name: /username and password/ })
  await waitFor(() => expect(document.activeElement).toBe(second))
  expect(screen.getByLabelText('Password').getAttribute('autocomplete')).toBe('new-password')
  await userEvent.type(screen.getByLabelText('Username'), 'ana')
  await userEvent.type(screen.getByLabelText('Password'), 'long password')
  await expectAccessible(container)
  await next()

  await screen.findByRole('img', { name: /QR/ })
  expect(container.querySelector('code')!.textContent).toBe(SECRET)
  await expectAccessible(container)
  await userEvent.type(screen.getByLabelText('6-digit code'), '123 456')
  await finish()

  await screen.findByRole('heading', { name: 'Overview' })
  expect(requests.find((r) => r.path === '/auth/setup/start')!.body).toEqual({ setupCode: 'c0de' })
  expect(requests.find((r) => r.method === 'POST' && r.path === '/auth/setup')!.body).toEqual({
    setupCode: 'c0de',
    username: 'ana',
    password: 'long password',
    secret: SECRET,
    code: '123456',
    language: 'en',
  })
})

it('keeps what was typed, and the secret, when going back', async () => {
  mockApi({
    ...base,
    'POST /auth/setup/start': [
      base['POST /auth/setup/start'],
      { body: { secret: 'ANOTHER', otpauthUri: 'otpauth://another' } },
    ],
  })
  const { container } = await renderApp('/setup')
  await fillUntilQr()
  await userEvent.type(screen.getByLabelText('6-digit code'), '123')

  await back()
  await waitFor(() => expect(value('Username')).toBe('ana'))
  expect(value('Password')).toBe('long password')
  await back()
  await waitFor(() => expect(value('Setup code')).toBe(' c0de '))
  await next()
  await screen.findByLabelText('Username')
  await next()

  await waitFor(() => expect(value('6-digit code')).toBe('123'))
  expect(container.querySelector('code')!.textContent).toBe(SECRET)

  act(() => window.history.back()) // the browser's own button
  await waitFor(() => expect(value('Username')).toBe('ana'))
})

it('checks username, password length and code before going on', async () => {
  const requests = mockApi(base)
  await renderApp('/setup')
  await userEvent.type(await screen.findByLabelText('Setup code'), 'c0de')
  await next()
  await userEvent.type(await screen.findByLabelText('Username'), 'ana maria')
  await userEvent.type(screen.getByLabelText('Password'), 'elevenchars')
  await next()

  const username = screen.getByLabelText('Username')
  const password = screen.getByLabelText('Password')
  expect(document.activeElement).toBe(username)
  expect(password.getAttribute('aria-invalid')).toBe('true')

  await userEvent.clear(username)
  await userEvent.type(username, 'ana')
  await userEvent.clear(password)
  await userEvent.type(password, 'é'.repeat(36) + '!') // 73 bytes
  await next()
  expect(document.activeElement).toBe(password)

  await userEvent.type(password, '{Backspace}')
  await next()
  await userEvent.type(await screen.findByLabelText('6-digit code'), '12345')
  await finish()
  expect(document.activeElement).toBe(screen.getByLabelText('6-digit code'))
  expect(requests.some((r) => r.method === 'POST' && r.path === '/auth/setup')).toBe(false)
})

it.each([
  [403, { code: 'INVALID_SETUP_CODE' }, 'Setup code'],
  [400, { code: 'BAD_REQUEST', errors: [{ field: 'username' }] }, 'Username'],
  [401, { code: 'INVALID_CREDENTIALS' }, '6-digit code'],
])('brings %i %j at the end to the field %s', async (status, body, label) => {
  mockApi({ ...base, 'POST /auth/setup': { status, body } })
  await renderApp('/setup')
  await fillUntilQr()
  await userEvent.type(screen.getByLabelText('6-digit code'), '123456')

  await finish()

  await waitFor(() => {
    const field = screen.getByLabelText(label)
    expect(field.getAttribute('aria-invalid')).toBe('true')
    expect(document.activeElement).toBe(field)
  })
  expect(screen.queryByRole('alert')).toBeNull()
})

it('offers the login when the account exists already', async () => {
  mockApi({
    ...base,
    'POST /auth/setup/start': { status: 409, body: { code: 'ALREADY_SET_UP' } },
  })
  await renderApp('/setup')
  await userEvent.type(await screen.findByLabelText('Setup code'), 'c0de')
  await next()

  await screen.findByRole('alert')
  expect(screen.getByRole('link', { name: 'Log in' }).getAttribute('href')).toBe('/login')
})

it('is not there once the account exists', async () => {
  mockApi({ 'GET /auth/setup': { body: { required: false } } })
  await renderApp('/setup')

  await screen.findByRole('heading', { name: 'Log in' })
})

it('announces a wrong setup code sent with Enter', async () => {
  mockApi({
    ...base,
    'POST /auth/setup/start': { status: 403, body: { code: 'INVALID_SETUP_CODE' } },
  })
  await renderApp('/setup')
  await userEvent.type(await screen.findByLabelText('Setup code'), 'wrong{Enter}')

  await waitFor(() => expect(announced()).toMatch(/^This setup code is not right/))
})

it('starts from the first step after a reload', async () => {
  mockApi(base)
  await renderApp('/setup', 'en', { step: 3 })

  await userEvent.type(await screen.findByLabelText('Setup code'), 'c0de')
  expect(window.history.state.usr).toBeNull()
  await next()

  const second = await screen.findByRole('heading', { level: 2, name: /username and password/ })
  await waitFor(() => expect(document.activeElement).toBe(second))
})

it('leaves the error of the last step there when going back', async () => {
  mockApi({
    ...base,
    'POST /auth/setup': {
      status: 429,
      body: { code: 'TOO_MANY_ATTEMPTS' },
      headers: { 'Retry-After': '540' },
    },
  })
  await renderApp('/setup')
  await fillUntilQr()
  await userEvent.type(screen.getByLabelText('6-digit code'), '123456')
  await finish()
  await screen.findByRole('alert')

  await back()

  await screen.findByLabelText('Username')
  expect(screen.queryByRole('alert')).toBeNull()
})
