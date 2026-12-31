import { useMutation } from '@tanstack/react-query'
import { QRCodeSVG } from 'qrcode.react'
import { useEffect, useState, type SubmitEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { Navigate, useLocation, useNavigate } from 'react-router'
import { api, ApiError, type FieldErrors } from '../../api/client'
import type { NewSecret } from '../../api/types'
import { Button } from '../../components/Button'
import { ErrorMessage } from '../../components/ErrorMessage'
import { Field } from '../../components/Field'
import { useFocusFirstError, useFocusOnChange } from '../../components/focus'
import { usePageTitle } from '../../components/usePageTitle'
import { readCode } from './readCode'
import { useSetupStatus } from './useSetupStatus'

type Step = 1 | 2 | 3

/** The step of each field. What is typed stays in memory only, until the end. */
const STEP_OF = { setupCode: 1, username: 2, password: 2, code: 3 } as const
type Name = keyof typeof STEP_OF
const NAMES = Object.keys(STEP_OF) as Name[]

export function SetupPage() {
  const { t, i18n } = useTranslation()
  usePageTitle(t('setup.title'))
  const navigate = useNavigate()
  const { state } = useLocation()
  const setup = useSetupStatus()
  const [values, setValues] = useState({ setupCode: '', username: '', password: '', code: '' })
  const [errors, setErrors] = useState<FieldErrors>({})
  const [secret, setSecret] = useState<NewSecret>()

  // In the history, so that the browser's back button goes back one step.
  const step: Step = secret ? (state?.step ?? 1) : 1
  const lost = !secret && state !== null
  useEffect(() => {
    // After a reload nothing is left of what was typed: it starts again, in the history too.
    if (lost) void navigate('/setup', { replace: true })
  }, [lost, navigate])
  const heading = useFocusOnChange<HTMLHeadingElement>(step)
  const form = useFocusFirstError(errors, step)

  function goTo(to: Step) {
    if (to !== step) void navigate('/setup', { state: { step: to } })
  }

  function showErrors(found: FieldErrors) {
    setErrors(found)
    const first = NAMES.find((name) => found[name])
    if (first) goTo(STEP_OF[first])
  }

  function showFailure(error: Error) {
    if (!(error instanceof ApiError)) return
    if (error.code === 'INVALID_SETUP_CODE') showErrors({ setupCode: 'errors.INVALID_SETUP_CODE' })
    else if (error.code === 'INVALID_CREDENTIALS') showErrors({ code: 'account.wrongCode' })
    else showErrors(error.fieldErrors)
  }

  const start = useMutation({
    mutationFn: () =>
      api<NewSecret>('/auth/setup/start', {
        method: 'POST',
        body: JSON.stringify({ setupCode: values.setupCode.trim() }),
      }),
    onSuccess: (created) => {
      // The first one stays: it may already be in the app.
      setSecret(secret ?? created)
      goTo(2)
    },
    onError: showFailure,
  })
  const finish = useMutation({
    mutationFn: () =>
      api('/auth/setup', {
        method: 'POST',
        body: JSON.stringify({
          setupCode: values.setupCode.trim(),
          username: values.username.trim(),
          password: values.password,
          secret: secret?.secret,
          code: readCode(values.code),
          language: i18n.language,
        }),
      }),
    onSuccess: () => navigate('/', { replace: true }),
    onError: showFailure,
  })
  const call = step === 1 ? start : finish
  const failure = step === 2 ? null : call.error // the second step calls nothing

  function submit(event: SubmitEvent) {
    event.preventDefault()
    if (call.isPending) return
    call.reset()
    const found = check(step, values)
    showErrors(found)
    if (Object.keys(found).length > 0) return
    if (step === 2) goTo(3)
    else call.mutate()
  }

  const field = (name: Name) => ({
    name,
    value: values[name],
    onChange: (event: { target: { value: string } }) =>
      setValues({ ...values, [name]: event.target.value }),
    error: errors[name],
  })

  if (!setup.isFetched) return null
  if (setup.data && !setup.data.required) return <Navigate to="/login" replace />
  return (
    <div className="page page-login">
      <div className="title">
        <h1>{t('setup.title')}</h1>
        <p className="hint">{t('setup.step', { step })}</p>
      </div>
      <h2 ref={heading} tabIndex={-1}>
        {t(step === 1 ? 'setup.codeTitle' : step === 2 ? 'setup.accountTitle' : 'setup.appTitle')}
      </h2>
      <form ref={form} noValidate onSubmit={submit}>
        {step === 1 && (
          <Field
            {...field('setupCode')}
            label={t('setup.setupCode')}
            hint={t('setup.setupCodeHint')}
            autoComplete="off"
          />
        )}
        {step === 2 && (
          <>
            <Field
              {...field('username')}
              label={t('account.username')}
              hint={t('setup.usernameHint')}
              autoComplete="username"
            />
            <Field
              {...field('password')}
              label={t('account.password')}
              hint={t('setup.passwordHint')}
              type="password"
              autoComplete="new-password"
            />
          </>
        )}
        {step === 3 && secret && (
          <>
            <p>{t('setup.scan')}</p>
            <QRCodeSVG value={secret.otpauthUri} size={208} marginSize={4} title={t('setup.qr')} />
            <div>
              <p>{t('setup.secret')}</p>
              {/* In groups to read it better; copied, it has no spaces. */}
              <code className="secret">
                {secret.secret.match(/.{1,4}/g)?.map((group, i) => (
                  <span key={i}>{group}</span>
                ))}
              </code>
            </div>
            <Field
              {...field('code')}
              label={t('account.code')}
              hint={t('setup.codeHint')}
              autoComplete="one-time-code"
              inputMode="numeric"
            />
          </>
        )}
        {failure && !NAMES.some((name) => errors[name]) && (
          <div>
            <ErrorMessage error={failure} />
            {failure instanceof ApiError && failure.code === 'ALREADY_SET_UP' && (
              <a href="/login">{t('login.title')}</a>
            )}
          </div>
        )}
        <div className="actions">
          <Button type="submit" primary>
            {t(step === 3 ? 'setup.submit' : 'account.continue')}
          </Button>
          {step > 1 && (
            <Button onClick={() => goTo((step - 1) as Step)}>{t('account.back')}</Button>
          )}
        </div>
      </form>
    </div>
  )
}

/** The rules of the server, checked here at the step of each field. */
function check(step: Step, { setupCode, username, password, code }: Record<Name, string>) {
  const found: FieldErrors = {}
  if (step === 1 && !setupCode.trim()) found.setupCode = 'errors.fields.required'
  if (step === 2) {
    if (!/^[\p{L}\p{N}._@-]{1,64}$/u.test(username.trim())) {
      found.username = 'errors.fields.username'
    }
    if (password.length < 12 || new TextEncoder().encode(password).length > 72) {
      found.password = 'errors.fields.password'
    }
  }
  if (step === 3 && !readCode(code)) found.code = 'errors.fields.code'
  return found
}
