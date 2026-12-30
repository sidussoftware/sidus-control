import { act, cleanup, render } from '@testing-library/react'
import { afterEach, expect, vi } from 'vitest'
import { axe } from 'vitest-axe'
import { setClock } from './api/clock'
import type { Container, MetricHistory, MetricPoint, Server } from './api/types'
import App from './App'
import i18n, { type Language } from './i18n'

interface Reply {
  status?: number
  body?: unknown
  headers?: Record<string, string>
}

interface SentRequest {
  method: string
  path: string
  headers: Headers
  body: unknown
}

window.scrollTo = () => {} // jsdom has none
// Nor has it modal dialogs: these only open and close, without moving the focus.
HTMLDialogElement.prototype.showModal = function () {
  this.open = true
}
HTMLDialogElement.prototype.close = function () {
  this.open = false
  this.dispatchEvent(new Event('close'))
}

afterEach(() => {
  cleanup()
  vi.useRealTimers()
  setClock(new Date().toISOString())
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
})

/**
 * Answers the API calls, by "METHOD /path". A list gives one reply per call, and the last one for
 * all the calls after. Returns the requests sent.
 */
export function mockApi(replies: Record<string, Reply | Reply[]>) {
  const requests: SentRequest[] = []
  vi.stubGlobal('fetch', async (url: string, init: RequestInit = {}) => {
    const method = init.method ?? 'GET'
    const path = url.replace('/api/v1', '')
    const sent = requests.filter((r) => r.method === method && r.path === path).length
    requests.push({
      method,
      path,
      headers: new Headers(init.headers),
      body: init.body ? JSON.parse(init.body as string) : undefined,
    })
    const reply = replies[`${method} ${path}`]
    if (!reply) throw new TypeError(`No reply for ${method} ${path}`)
    const {
      status = 200,
      body,
      headers,
    } = Array.isArray(reply) ? reply[Math.min(sent, reply.length - 1)] : reply
    return new Response(status === 204 ? null : JSON.stringify(body), { status, headers })
  })
  return requests
}

/** From now on, the calls whose path has `part` get no answer until the returned function is called. */
export function holdApi(part: string, method?: string) {
  const real = window.fetch
  let release = () => {}
  const released = new Promise<void>((resolve) => (release = resolve))
  vi.stubGlobal('fetch', async (url: string, init?: RequestInit) => {
    if (url.includes(part) && (!method || method === (init?.method ?? 'GET'))) await released
    return real(url, init)
  })
  return release
}

/** Records the full page loads, which jsdom cannot do. */
export function mockPageLoads() {
  const replace = vi.fn<(url: string) => void>()
  const real = window.location
  const get = (_: object, key: string | symbol) =>
    key === 'replace' ? replace : Reflect.get(real, key)
  vi.stubGlobal('location', new Proxy({}, { get }))
  return replace
}

/** @param state what the router left in the history, as after a reload */
export async function renderApp(path: string, language: Language = 'en', state: unknown = null) {
  await i18n.changeLanguage(language)
  window.history.replaceState(state && { usr: state, key: 'reloaded', idx: 0 }, '', path)
  return render(<App />)
}

/** To another address without a click, like the Back button: what is in memory stays. */
export function goTo(path: string) {
  act(() => {
    window.history.pushState(null, '', path)
    window.dispatchEvent(new PopStateEvent('popstate'))
  })
}

/** What a screen reader is told on top of the focused element. */
export const announced = () => document.querySelector('[aria-live]')!.textContent

export async function expectAccessible(container: Element) {
  // jsdom cannot compute colours, so contrast is not checkable here.
  const results = await axe(container, { rules: { 'color-contrast': { enabled: false } } })
  expect(results.violations).toEqual([])
}

const GB = 1024 ** 3

/** A server that is well, read a moment ago. */
export function aServer(changes: Partial<Server> = {}): Server {
  return {
    id: 's1',
    name: 'apps-01',
    address: '192.0.2.10',
    sshPort: 22,
    confirmed: true,
    status: 'OK',
    statusSince: ago(21 * 24 * 60),
    lastContactAt: ago(0),
    lastError: null,
    dockerError: null,
    scriptOutdated: false,
    role: 'APPS',
    docker: 'ROOT',
    dockerUser: null,
    appsDir: '/srv/apps',
    cores: 2,
    uptimeSeconds: 21 * 24 * 3600,
    current: {
      cpuPercent: 9.2,
      memoryUsed: 2.2 * GB,
      memoryTotal: 3.8 * GB,
      diskUsed: 12 * GB,
      diskTotal: 38 * GB,
      rxBytesPerSecond: 225_000,
      txBytesPerSecond: 525_000,
    },
    containersTotal: 1,
    containersOk: 1,
    ...changes,
  }
}

/** A container that runs well. */
export function aContainer(changes: Partial<Container> = {}): Container {
  return {
    id: 'c1',
    serverId: 's1',
    serverName: 'apps-01',
    app: 'kutt',
    container: 'app',
    image: 'kutt/kutt:v3.2.6',
    version: 'v3.2.6',
    status: 'OK',
    problem: false,
    statusSince: ago(3 * 24 * 60),
    startedAt: ago(21 * 24 * 60),
    cpuPercent: 0.4,
    memoryBytes: 138 * 1024 ** 2,
    ...changes,
  }
}

/** One point a minute up to now. A value is the average, and the maximum is twice that. */
export function aHistory(values: (number | null)[]): MetricHistory {
  const point = (value: number | null, i: number): MetricPoint => {
    const max = value === null ? null : value * 2
    return {
      at: ago(values.length - 1 - i),
      ...{ cpuAvg: value, cpuMax: max, memoryAvg: value, memoryMax: max },
      ...{ diskAvg: value, diskMax: max, rxAvg: value, rxMax: max, txAvg: value, txMax: max },
    }
  }
  return { points: values.map(point) }
}

export function ago(minutes: number) {
  return new Date(Date.now() - minutes * 60_000).toISOString()
}

/** The texts of the page with normal spaces, as they are read. */
export const text = (element: Element | null) => element!.textContent!.replaceAll('\u00a0', ' ')
