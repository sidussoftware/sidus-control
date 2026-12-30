import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { mockApi, mockPageLoads } from '../testing'
import { api, ApiError } from './client'
import { serverNow } from './clock'

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=first'
})

afterEach(() => {
  document.cookie = 'XSRF-TOKEN=; max-age=0'
})

function failure(path: string, init?: RequestInit): Promise<ApiError> {
  return api(path, init).then(
    () => expect.fail('the call did not fail'),
    (error) => error,
  )
}

it('sends X-XSRF-TOKEN on POST and X-Background only when asked', async () => {
  const requests = mockApi({ 'POST /things': { status: 204 }, 'GET /things': { body: [1] } })

  await api('/things', { method: 'POST', body: '{}' })
  await api('/things', { background: true })

  expect(requests[0].headers.get('X-XSRF-TOKEN')).toBe('first')
  expect(requests[0].headers.get('Content-Type')).toBe('application/json')
  expect(requests[0].headers.has('X-Background')).toBe(false)
  expect(requests[1].headers.has('X-XSRF-TOKEN')).toBe(false)
  expect(requests[1].headers.get('X-Background')).toBe('true')
})

it.each([
  ['missing', 'XSRF-TOKEN=; max-age=0'],
  ['stale', 'XSRF-TOKEN=old'],
])('sends a POST again once when the CSRF cookie was %s', async (_, cookie) => {
  document.cookie = cookie
  const tokens: (string | null)[] = []
  vi.stubGlobal('fetch', async (_url: string, init: RequestInit) => {
    const token = new Headers(init.headers).get('X-XSRF-TOKEN')
    tokens.push(token)
    if (token === 'new') return new Response(null, { status: 204 })
    document.cookie = 'XSRF-TOKEN=new' // the refusal brings the right one
    return new Response('{"code":"FORBIDDEN"}', { status: 403 })
  })

  await api('/things', { method: 'POST' })

  expect(tokens).toHaveLength(2)
  expect(tokens[1]).toBe('new')
})

it('does not repeat a POST refused for another reason', async () => {
  const requests = mockApi({ 'POST /things': { status: 403, body: { code: 'FORBIDDEN' } } })

  expect((await failure('/things', { method: 'POST' })).code).toBe('FORBIDDEN')
  expect(requests).toHaveLength(1)
})

it('throws an ApiError with the code, the wrong fields and the wait', async () => {
  mockApi({
    'POST /invalid': {
      status: 400,
      body: { code: 'BAD_REQUEST', errors: [{ field: 'username', message: 'must be…' }] },
    },
    'POST /taken': { status: 409, body: { code: 'NAME_TAKEN', field: 'name' } },
    'POST /probe': { status: 502, body: { code: 'UNREACHABLE', hint: 'ROOTLESS_SUBNET' } },
    'POST /wait': {
      status: 429,
      body: { code: 'TOO_MANY_ATTEMPTS' },
      headers: { 'Retry-After': '540' },
    },
  })
  const post = { method: 'POST' }

  expect(await failure('/invalid', post)).toMatchObject({
    status: 400,
    code: 'BAD_REQUEST',
    fieldErrors: { username: 'errors.fields.username' },
  })
  expect(await failure('/taken', post)).toMatchObject({
    fieldErrors: { name: 'errors.NAME_TAKEN' },
  })
  expect(await failure('/probe', post)).toMatchObject({
    code: 'UNREACHABLE',
    hint: 'ROOTLESS_SUBNET',
  })
  expect(await failure('/wait', post)).toMatchObject({ retryAfter: 540, fieldErrors: {} })
})

it('gives a code to a lost connection and to an answer that is not from the panel', async () => {
  vi.stubGlobal('fetch', async () => {
    throw new TypeError('Failed to fetch')
  })
  expect(await failure('/things')).toMatchObject({ status: 0, code: 'NETWORK' })

  vi.stubGlobal('fetch', async () => new Response('<html>Bad gateway</html>', { status: 502 }))
  expect(await failure('/things')).toMatchObject({ status: 502, code: 'UNKNOWN' })
})

it('goes to the login on 401, remembering the page', async () => {
  mockApi({ 'GET /things': { status: 401, body: { code: 'UNAUTHORIZED' } } })
  const replace = mockPageLoads()

  window.history.replaceState(null, '', '/servers/1?range=7d')
  await failure('/things')
  expect(replace).toHaveBeenLastCalledWith('/login?next=%2Fservers%2F1%3Frange%3D7d')

  window.history.replaceState(null, '', '/')
  await failure('/things')
  expect(replace).toHaveBeenLastCalledWith('/login')
})

it('stays where it is on 401 on the login page, or when credentials are wrong', async () => {
  mockApi({
    'GET /things': { status: 401, body: { code: 'UNAUTHORIZED' } },
    'POST /auth/setup': { status: 401, body: { code: 'INVALID_CREDENTIALS' } },
  })
  const replace = mockPageLoads()

  window.history.replaceState(null, '', '/login')
  await failure('/things')
  window.history.replaceState(null, '', '/setup')
  await failure('/auth/setup', { method: 'POST' })

  expect(replace).not.toHaveBeenCalled()
})

it("follows the server's clock, also on a failure, and keeps it when an answer has no date", async () => {
  vi.useFakeTimers({ now: new Date('2026-12-30T12:00:00Z') })
  const headers = { Date: 'Wed, 30 Dec 2026 11:50:00 GMT' }
  mockApi({ 'GET /things': [{ status: 500, headers }, { body: [] }] })

  await failure('/things')
  expect(serverNow().toISOString()).toBe('2026-12-30T11:50:00.000Z')

  await api('/things')
  vi.advanceTimersByTime(60_000)
  expect(serverNow().toISOString()).toBe('2026-12-30T11:51:00.000Z')
})
