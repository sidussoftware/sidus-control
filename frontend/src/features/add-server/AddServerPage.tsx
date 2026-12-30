import { useMutation } from '@tanstack/react-query'
import { useState, type SubmitEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate } from 'react-router'
import { api, fieldErrorsOf } from '../../api/client'
import { useRefresh } from '../../api/queries'
import { Button } from '../../components/Button'
import { ErrorMessage } from '../../components/ErrorMessage'
import { useFocusFirstError } from '../../components/focus'
import { usePageTitle } from '../../components/usePageTitle'
import { ServerIdentityFields } from './ServerIdentityFields'
import { ServerSettingsFields } from './ServerSettingsFields'
import { identityBody, NEW_IDENTITY, NEW_SETTINGS, settingsBody } from './values'

/** The first step. From then on the server is there, and ContinueAddingPage has the others. */
export function AddServerPage() {
  const { t } = useTranslation()
  usePageTitle(t('addServer.title'))
  const navigate = useNavigate()
  const refresh = useRefresh()
  const [identity, setIdentity] = useState(NEW_IDENTITY)
  const [settings, setSettings] = useState(NEW_SETTINGS)
  const add = useMutation({
    mutationFn: () =>
      api<{ id: string }>('/servers', {
        method: 'POST',
        body: JSON.stringify({ ...identityBody(identity), ...settingsBody(settings) }),
      }),
    onSuccess: refresh,
  })
  const errors = fieldErrorsOf(add.error)
  const form = useFocusFirstError(errors)

  function submit(event: SubmitEvent) {
    event.preventDefault()
    if (add.isPending) return
    // Here and not above: whoever has left the page in the meantime stays where they are.
    // In place of this page, or Back would show an empty form for a server that is there already.
    add.mutate(undefined, {
      onSuccess: ({ id }) => navigate(`/servers/${id}/setup`, { replace: true }),
    })
  }

  return (
    <div className="page page-narrow">
      <div className="title">
        <Link to="/" className="back">
          {t('overview.back')}
        </Link>
        <h1>{t('addServer.title')}</h1>
        <p className="muted">{t('addServer.needs')}</p>
      </div>
      <section className="step">
        <h2>{t('addServer.describe')}</h2>
        <form ref={form} noValidate onSubmit={submit}>
          <ServerIdentityFields
            values={identity}
            errors={errors}
            onChange={(change) => setIdentity({ ...identity, ...change })}
          />
          <ServerSettingsFields
            values={settings}
            errors={errors}
            onChange={(change) => setSettings({ ...settings, ...change })}
          />
          {add.error && Object.keys(errors).length === 0 && <ErrorMessage error={add.error} />}
          <div className="actions actions-result">
            <Button type="submit" primary aria-disabled={add.isPending}>
              {t('addServer.continue')}
            </Button>
            <div role="status">{add.isPending && t('serverForm.saving')}</div>
          </div>
        </form>
      </section>
      <section className="step">
        <h2>{t('addServer.install')}</h2>
        <p className="muted">{t('addServer.installLater')}</p>
      </section>
      <section className="step">
        <h2>{t('addServer.check')}</h2>
        <p className="muted">{t('addServer.checkLater')}</p>
      </section>
    </div>
  )
}
