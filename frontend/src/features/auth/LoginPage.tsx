import { useMutation } from '@tanstack/react-query'
import { useEffect, useState, type SubmitEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { Navigate, useLocation, useNavigate, useSearchParams } from 'react-router'
import { api, ApiError, fieldErrorsOf, type FieldErrors } from '../../api/client'
import { Button } from '../../components/Button'
import { ErrorMessage } from '../../components/ErrorMessage'
import { Field } from '../../components/Field'
import { useFocusFirstError, useFocusOnChange } from '../../components/focus'
import { usePageTitle } from '../../components/usePageTitle'
import { readCode } from './readCode'
import { useSetupStatus } from './useSetupStatus'

/** Username and password first, then the code. They stay in memory only, until the login. */
export function LoginPage() {
  const { t } = useTranslation()
  usePageTitle(t('login.title'))
  const navigate = useNavigate()
  const { state } = useLocation()
  const [params] = useSearchParams()
  const setup = useSetupStatus()
  const [errors, setErrors] = useState<FieldErrors>({})
  const [login, setLogin] = useState<{ username: string; password: string }>()
  // In the history, so that the browser's back button goes back to the first step.
  const step = login && state?.step === 2 ? 2 : 1
  const lost = !login && state !== null
  useEffect(() => {
    // After a reload nothing is left of what was typed: it starts again, in the history too.
    if (lost) void navigate({ search: params.toString() }, { replace: true })
  }, [lost, navigate, params])
  const firstField = useFocusOnChange<HTMLInputElement>(step)
  const form = useFocusFirstError(errors, step)
  const start = useMutation({
    mutationFn: (body: { username: string; password: string }) =>
      api('/auth/login/start', { method: 'POST', body: JSON.stringify(body) }),
    onSuccess: (_, body) => {
      setLogin(body)
      void navigate({ search: params.toString() }, { state: { step: 2 } })
    },
    onError: (error) => setErrors(fieldErrorsOf(error)),
  })
  const finish = useMutation({
    mutationFn: (code: string) =>
      api('/auth/login', { method: 'POST', body: JSON.stringify({ ...login, code }) }),
    onError: (error) => {
      // The first step has already found the username and the password right.
      const wrongCode = error instanceof ApiError && error.code === 'INVALID_CREDENTIALS'
      setErrors(wrongCode ? { code: 'account.wrongCode' } : fieldErrorsOf(error))
    },
  })
  const call = step === 1 ? start : finish

  const loggedIn = finish.isSuccess
  useEffect(() => {
    if (!loggedIn) return
    // Back to the first step, and the new page takes its place: the back button must not show the login again.
    if (step === 2) void navigate(-1)
    else void navigate(internalPath(params.get('next')), { replace: true })
  }, [loggedIn, step, navigate, params])

  function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    if (call.isPending) return
    start.reset()
    finish.reset()
    const typed = new FormData(event.currentTarget)
    if (step === 2) {
      const code = readCode(String(typed.get('code')))
      setErrors(code ? {} : { code: 'errors.fields.code' })
      if (code) finish.mutate(code)
      return
    }
    const username = String(typed.get('username')).trim()
    const password = String(typed.get('password'))
    const found: FieldErrors = {}
    if (!username) found.username = 'errors.fields.required'
    if (!password) found.password = 'errors.fields.required'
    setErrors(found)
    if (!username || !password) return
    start.mutate({ username, password })
  }

  // Not isPending: that is true again when a failed call is repeated, and the form would go away.
  if (!setup.isFetched || loggedIn) return null
  if (setup.data?.required) return <Navigate to="/setup" replace />
  return (
    <div className="page page-login">
      <h1>{t('login.title')}</h1>
      <form ref={form} noValidate onSubmit={submit}>
        {step === 1 ? (
          <>
            <Field
              ref={firstField}
              name="username"
              label={t('account.username')}
              defaultValue={login?.username}
              autoComplete="username"
              error={errors.username}
            />
            <Field
              name="password"
              label={t('account.password')}
              type="password"
              defaultValue={login?.password}
              autoComplete="current-password"
              error={errors.password}
            />
          </>
        ) : (
          <Field
            ref={firstField}
            name="code"
            label={t('account.code')}
            hint={t('login.codeHint')}
            autoComplete="one-time-code"
            inputMode="numeric"
            error={errors.code}
          />
        )}
        {call.error && Object.keys(errors).length === 0 && <ErrorMessage error={call.error} />}
        <div className="actions">
          <Button type="submit" primary>
            {t(step === 1 ? 'account.continue' : 'login.submit')}
          </Button>
          {step === 2 && <Button onClick={() => navigate(-1)}>{t('account.back')}</Button>}
        </div>
      </form>
    </div>
  )
}

/** Where to go after the login: anyone can write the address, so only to a page behind the login. */
function internalPath(next: string | null) {
  if (!next?.startsWith('/')) return '/'
  // As the browser reads it: "/\evil.example" becomes "//evil.example", which is another site.
  const { pathname, search } = new URL(window.location.origin + next)
  return /^\/(\/|(login|setup)\/*$)/i.test(pathname) ? '/' : pathname + search
}
