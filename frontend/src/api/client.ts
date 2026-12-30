import { setClock } from './clock'

/** Field name → translation key of what is wrong with it. */
export type FieldErrors = Record<string, string>

/** A failed call. The interface translates `code` with the key `errors.<code>`. */
export class ApiError extends Error {
  /** 0 when there was no answer at all. */
  readonly status: number
  readonly code: string
  readonly fieldErrors: FieldErrors
  /** Seconds to wait, on 429. */
  readonly retryAfter?: number
  /** Another code, with a likely reason. */
  readonly hint?: string

  constructor(
    status: number,
    code: string,
    fieldErrors: FieldErrors = {},
    retryAfter?: number,
    hint?: string,
  ) {
    super(`${status} ${code}`)
    this.status = status
    this.code = code
    this.fieldErrors = fieldErrors
    this.retryAfter = retryAfter
    this.hint = hint
  }
}

interface Problem {
  code?: string
  /** The only wrong field, for a code of its own like NAME_TAKEN. */
  field?: string
  errors?: { field: string }[]
  hint?: string
}

const NONE: FieldErrors = {}

/** The wrong fields of a failed call: the same object as long as the error is the same. */
export const fieldErrorsOf = (error: unknown) =>
  error instanceof ApiError ? error.fieldErrors : NONE

/**
 * Calls the API: `path` is what follows /api/v1.
 *
 * @param init `background: true` for what the page asks on its own, like a refresh: it does not
 *     keep the session alive
 */
export async function api<T>(
  path: string,
  { background, ...init }: RequestInit & { background?: boolean } = {},
): Promise<T> {
  const headers = new Headers(init.headers)
  if (init.body) headers.set('Content-Type', 'application/json')
  if (background) headers.set('X-Background', 'true')

  let token: string | undefined
  const send = async () => {
    token = csrfToken()
    if (token && init.method) headers.set('X-XSRF-TOKEN', token)
    try {
      const response = await fetch(`/api/v1${path}`, { ...init, headers })
      setClock(response.headers.get('Date'))
      return response
    } catch {
      throw new ApiError(0, 'NETWORK')
    }
  }

  let response = await send()
  // The cookie was missing or old, and this refusal brought the right one.
  if (response.status === 403 && csrfToken() !== token) response = await send()

  if (!response.ok) {
    const error = await toApiError(response)
    if (error.code === 'UNAUTHORIZED') goToLogin()
    throw error
  }
  return response.status === 204 ? (undefined as T) : response.json()
}

function csrfToken() {
  return document.cookie.match(/(?:^|; )XSRF-TOKEN=([^;]*)/)?.[1]
}

async function toApiError(response: Response) {
  const problem: Problem = await response.json().catch(() => ({}))
  const code = problem.code ?? 'UNKNOWN'
  const fieldErrors = problem.field
    ? { [problem.field]: `errors.${code}` }
    : Object.fromEntries(
        (problem.errors ?? []).map(({ field }) => [field, `errors.fields.${field}`]),
      )
  const retryAfter = response.headers.get('Retry-After')
  return new ApiError(
    response.status,
    code,
    fieldErrors,
    retryAfter ? Number(retryAfter) : undefined,
    problem.hint,
  )
}

/** With a page load, so that no data of the ended session stays in memory or behind the back button. */
function goToLogin() {
  const { pathname, search } = window.location
  if (pathname === '/login') return
  const page = pathname + search
  window.location.replace(page === '/' ? '/login' : `/login?next=${encodeURIComponent(page)}`)
}
