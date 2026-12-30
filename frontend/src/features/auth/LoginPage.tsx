import { useMutation } from '@tanstack/react-query'
import { useState, type SubmitEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { Navigate, useNavigate, useSearchParams } from 'react-router'
import { api, ApiError, type FieldErrors } from '../../api/client'
import { Button } from '../../components/Button'
import { ErrorMessage } from '../../components/ErrorMessage'
import { Field } from '../../components/Field'
import { useFocusFirstError } from '../../components/focus'
import { usePageTitle } from '../../components/usePageTitle'
import { readCode } from './readCode'
import { useSetupStatus } from './useSetupStatus'

export function LoginPage() {
  const { t } = useTranslation()
  usePageTitle(t('login.title'))
  const navigate = useNavigate()
  const [params] = useSearchParams()
  const setup = useSetupStatus()
  const [errors, setErrors] = useState<FieldErrors>({})
  const form = useFocusFirstError(errors)
  const logIn = useMutation({
    mutationFn: (body: { username: string; password: string; code: string }) =>
      api('/auth/login', { method: 'POST', body: JSON.stringify(body) }),
    onSuccess: () => navigate(internalPath(params.get('next')), { replace: true }),
    onError: (error) => setErrors(error instanceof ApiError ? error.fieldErrors : {}),
  })

  function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    if (logIn.isPending) return
    const typed = new FormData(event.currentTarget)
    const username = String(typed.get('username')).trim()
    const password = String(typed.get('password'))
    const code = readCode(String(typed.get('code')))
    const found: FieldErrors = {}
    if (!username) found.username = 'errors.fields.required'
    if (!password) found.password = 'errors.fields.required'
    if (!code) found.code = 'errors.fields.code'
    setErrors(found)
    logIn.reset()
    if (username && password && code) logIn.mutate({ username, password, code })
  }

  // Not isPending: that is true again when a failed call is repeated, and the form would go away.
  if (!setup.isFetched) return null
  if (setup.data?.required) return <Navigate to="/setup" replace />
  return (
    <div className="page page-login">
      <h1>{t('login.title')}</h1>
      <form ref={form} noValidate onSubmit={submit}>
        <Field
          name="username"
          label={t('account.username')}
          autoComplete="username"
          error={errors.username}
        />
        <Field
          name="password"
          label={t('account.password')}
          type="password"
          autoComplete="current-password"
          error={errors.password}
        />
        <Field
          name="code"
          label={t('account.code')}
          hint={t('login.codeHint')}
          autoComplete="one-time-code"
          inputMode="numeric"
          error={errors.code}
        />
        {logIn.error && Object.keys(errors).length === 0 && <ErrorMessage error={logIn.error} />}
        <div className="actions">
          <Button type="submit" primary>
            {t('login.submit')}
          </Button>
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
