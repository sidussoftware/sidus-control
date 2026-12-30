import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, it } from 'vitest'
import { expectAccessible, mockApi, renderApp } from '../../testing'

const ready = {
  'GET /auth/setup': { body: { required: false } },
  'GET /auth/me': { body: { username: 'ana', language: 'en' } },
}

async function logIn(code = '123456') {
  await userEvent.type(await screen.findByLabelText('Username'), ' ana ')
  await userEvent.type(screen.getByLabelText('Password'), ' my password ')
  await userEvent.type(screen.getByLabelText('6-digit code'), code)
  await userEvent.click(screen.getByRole('button', { name: 'Log in' }))
}

it('logs in and goes back to the requested page', async () => {
  const requests = mockApi({ ...ready, 'POST /auth/login': { status: 204 } })
  const { container } = await renderApp('/login?next=%2F%3Frange%3D7d')
  await screen.findByRole('heading', { name: 'Log in' })
  expect(document.title).toBe('Log in · Sidus Control')
  expect(screen.getByLabelText('Username').getAttribute('autocomplete')).toBe('username')
  expect(screen.getByLabelText('Password').getAttribute('autocomplete')).toBe('current-password')
  expect(screen.getByLabelText('6-digit code').getAttribute('autocomplete')).toBe('one-time-code')
  await expectAccessible(container)

  await logIn('123 456')

  await screen.findByRole('heading', { name: 'Overview' })
  expect(window.location.search).toBe('?range=7d')
  expect(document.activeElement).toBe(screen.getByRole('main')) // the button is gone
  expect(requests.find((r) => r.path === '/auth/login')!.body).toEqual({
    username: 'ana',
    password: ' my password ',
    code: '123456',
  })
})

it.each([
  'https://evil.example/',
  '//evil.example',
  '/\\evil.example',
  '/\t/evil.example',
  '/.//evil.example',
])('does not leave the panel for next=%j', async (next) => {
  mockApi({ ...ready, 'POST /auth/login': { status: 204 } })
  await renderApp(`/login?next=${encodeURIComponent(next)}`)

  await logIn()

  await screen.findByRole('heading', { name: 'Overview' })
  expect(window.location.pathname).toBe('/')
})

it('shows one generic message on 401', async () => {
  mockApi({
    ...ready,
    'POST /auth/login': {
      status: 401,
      body: { code: 'INVALID_CREDENTIALS', detail: 'Wrong username, password or code' },
    },
  })
  await renderApp('/login')

  await logIn()

  expect((await screen.findByRole('alert')).textContent).toMatch(
    /^Wrong username, password or code\./,
  )
  expect(document.querySelector('[aria-invalid]')).toBeNull()
  expect(window.location.pathname).toBe('/login')
})

it('sends nothing until every field is filled in, and goes to the first wrong one', async () => {
  const requests = mockApi(ready)
  const { container } = await renderApp('/login')
  await userEvent.type(await screen.findByLabelText('Username'), 'ana')
  await userEvent.type(screen.getByLabelText('6-digit code'), '12345')

  await userEvent.click(screen.getByRole('button', { name: 'Log in' }))

  expect(document.activeElement).toBe(screen.getByLabelText('Password'))
  expect(container.querySelectorAll('[aria-invalid]')).toHaveLength(2)
  expect(requests).toHaveLength(1)
  await expectAccessible(container)
})

it('shows next to its field what the server refuses', async () => {
  mockApi({
    ...ready,
    'POST /auth/login': {
      status: 400,
      body: { code: 'BAD_REQUEST', errors: [{ field: 'password', message: 'must be…' }] },
    },
  })
  await renderApp('/login')

  await logIn()

  const password = screen.getByLabelText('Password')
  await waitFor(() => expect(document.activeElement).toBe(password))
  expect(password.getAttribute('aria-invalid')).toBe('true')
  expect(screen.queryByRole('alert')).toBeNull()
})

it('goes to the first access when there is no account', async () => {
  mockApi({ 'GET /auth/setup': { body: { required: true } } })
  await renderApp('/login')

  await screen.findByRole('heading', { name: 'First access' })
  expect(window.location.pathname).toBe('/setup')
})
