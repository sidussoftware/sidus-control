import { act, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, it, vi } from 'vitest'
import { announced, expectAccessible, mockApi, renderApp } from '../../testing'

const ready = {
  'GET /auth/setup': { body: { required: false } },
  'GET /auth/me': { body: { username: 'ana', language: 'en' } },
  'POST /auth/login/start': { status: 204 },
}

async function enterPassword() {
  await userEvent.type(await screen.findByLabelText('Username'), ' ana ')
  await userEvent.type(screen.getByLabelText('Password'), ' my password ')
  await userEvent.click(screen.getByRole('button', { name: 'Continue' }))
}

async function logIn(code = '123456') {
  await enterPassword()
  await userEvent.type(await screen.findByLabelText('6-digit code'), code)
  await userEvent.click(screen.getByRole('button', { name: 'Log in' }))
}

it('asks for the code after the password, and goes back to the requested page', async () => {
  const requests = mockApi({ ...ready, 'POST /auth/login': { status: 204 } })
  const { container } = await renderApp('/login?next=%2F%3Frange%3D7d')
  await screen.findByRole('heading', { name: 'Log in' })
  expect(document.title).toBe('Log in · Sidus Control')
  expect(screen.getByLabelText('Username').getAttribute('autocomplete')).toBe('username')
  expect(screen.getByLabelText('Password').getAttribute('autocomplete')).toBe('current-password')
  expect(screen.queryByLabelText('6-digit code')).toBeNull()
  await expectAccessible(container)

  await enterPassword()

  const code = await screen.findByLabelText('6-digit code')
  expect(document.activeElement).toBe(code)
  expect(code.getAttribute('autocomplete')).toBe('one-time-code')
  expect(screen.queryByLabelText('Password')).toBeNull()
  expect(requests.at(-1)).toMatchObject({
    path: '/auth/login/start',
    body: { username: 'ana', password: ' my password ' },
  })
  await expectAccessible(container)

  await userEvent.type(code, '123 456{Enter}')

  await screen.findByRole('heading', { name: 'Overview' })
  expect(window.location.search).toBe('?range=7d')
  expect(window.history.state.idx).toBe(0) // in place of the login, which is not behind it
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
  '/login',
  '/setup',
])('goes to the overview for next=%j', async (next) => {
  mockApi({ ...ready, 'POST /auth/login': { status: 204 } })
  await renderApp(`/login?next=${encodeURIComponent(next)}`)

  await logIn()

  await screen.findByRole('heading', { name: 'Overview' })
  expect(window.location.pathname).toBe('/')
})

const refused = {
  status: 401,
  body: { code: 'INVALID_CREDENTIALS', detail: 'Wrong username, password or code' },
}

it('stays at the first step when username or password are wrong', async () => {
  mockApi({ ...ready, 'POST /auth/login/start': refused })
  await renderApp('/login')

  await enterPassword()

  expect((await screen.findByRole('alert')).textContent).toBe('Wrong username or password.')
  expect(document.querySelector('[aria-invalid]')).toBeNull()
  expect(screen.queryByLabelText('6-digit code')).toBeNull()
  expect(window.location.pathname).toBe('/login')
})

it('asks only for the code again when it is wrong, and can go back', async () => {
  mockApi({ ...ready, 'POST /auth/login': refused })
  const { container } = await renderApp('/login')

  await logIn()

  const code = screen.getByLabelText('6-digit code')
  await waitFor(() => expect(document.activeElement).toBe(code))
  expect(container.querySelector('.field-error')!.textContent).toMatch(/^This code is not right/)
  expect(screen.queryByRole('alert')).toBeNull()

  await userEvent.click(screen.getByRole('button', { name: 'Back' }))

  const username = await screen.findByLabelText('Username')
  expect(document.activeElement).toBe(username)
  expect((username as HTMLInputElement).value).toBe('ana')
  expect(container.querySelector('.field-error')).toBeNull()
})

it("goes back to the first step with the browser's button", async () => {
  mockApi(ready)
  await renderApp('/login?next=%2Factivity')
  await enterPassword()
  await screen.findByLabelText('6-digit code')

  act(() => window.history.back())

  const username = await screen.findByLabelText('Username')
  expect((username as HTMLInputElement).value).toBe('ana')
  await userEvent.click(screen.getByRole('button', { name: 'Continue' }))
  await screen.findByLabelText('6-digit code')
})

it('starts from the first step after a reload', async () => {
  mockApi(ready)
  await renderApp('/login?next=%2Factivity', 'en', { step: 2 })

  await screen.findByLabelText('Username')
  expect(screen.queryByLabelText('6-digit code')).toBeNull()
  expect(window.history.state.usr).toBeNull()
  expect(window.location.search).toBe('?next=%2Factivity')
})

it('sends nothing until every field is filled in, and goes to the first wrong one', async () => {
  const requests = mockApi(ready)
  const { container } = await renderApp('/login')

  await userEvent.click(await screen.findByRole('button', { name: 'Continue' }))

  expect(document.activeElement).toBe(screen.getByLabelText('Username'))
  expect(announced()).toBe('') // the focus says it
  expect(container.querySelectorAll('[aria-invalid]')).toHaveLength(2)
  expect(requests).toHaveLength(1)
  await expectAccessible(container)
})

it('shows next to its field what the server refuses', async () => {
  mockApi({
    ...ready,
    'POST /auth/login/start': {
      status: 400,
      body: { code: 'BAD_REQUEST', errors: [{ field: 'password', message: 'must be…' }] },
    },
  })
  await renderApp('/login')

  await enterPassword()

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

it('announces an error in the field that has the focus already, each time', async () => {
  const requests = mockApi(ready)
  await renderApp('/login')
  await enterPassword()
  const code = await screen.findByLabelText('6-digit code')
  await userEvent.type(code, '12345{Enter}')

  expect(document.activeElement).toBe(code)
  expect(announced()).toBe('Enter the 6 digits the app shows.')
  const first = document.querySelector('[aria-live]')!.firstChild

  await userEvent.keyboard('{Enter}')
  expect(announced()).toBe('Enter the 6 digits the app shows.')
  expect(document.querySelector('[aria-live]')!.firstChild).not.toBe(first)
  expect(requests.filter((r) => r.path === '/auth/login')).toHaveLength(0)
})

it('fails at once without a network, and does not send the login later', async () => {
  const requests = mockApi({ 'GET /auth/setup': ready['GET /auth/setup'] })
  await renderApp('/login')
  await screen.findByRole('heading', { name: 'Log in' })
  act(() => void window.dispatchEvent(new Event('offline')))

  try {
    await enterPassword()
    expect((await screen.findByRole('alert')).textContent).toMatch(/^The panel is not answering/)
  } finally {
    act(() => void window.dispatchEvent(new Event('online')))
  }
  await new Promise((resolve) => setTimeout(resolve, 50))

  expect(requests.filter((r) => r.path === '/auth/login/start')).toHaveLength(1)
})

it('keeps what was typed when it asks again whether there is an account', async () => {
  const requests = mockApi({
    'GET /auth/setup': [{ status: 500, body: {} }, { body: { required: false } }],
  })
  await renderApp('/login')
  const username = await screen.findByLabelText('Username')
  await userEvent.type(username, 'ana')

  const answer = fetch
  vi.stubGlobal('fetch', async (...call: Parameters<typeof fetch>) => {
    await new Promise((resolve) => setTimeout(resolve, 50)) // enough to see the page without it
    return answer(...call)
  })
  act(() => void window.dispatchEvent(new Event('visibilitychange'))) // back from the other app

  await waitFor(() => expect(requests).toHaveLength(2))
  expect(screen.getByLabelText('Username')).toBe(username)
  expect((username as HTMLInputElement).value).toBe('ana')
})
