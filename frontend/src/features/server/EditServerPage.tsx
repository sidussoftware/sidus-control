import { useMutation } from '@tanstack/react-query'
import { useState, type SubmitEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate, useParams } from 'react-router'
import { api, fieldErrorsOf } from '../../api/client'
import { useRefresh, useServer } from '../../api/queries'
import type { Server } from '../../api/types'
import { Button } from '../../components/Button'
import { ErrorMessage } from '../../components/ErrorMessage'
import { useFocusFirstError } from '../../components/focus'
import { StatusLabel } from '../../components/StatusLabel'
import { usePageTitle } from '../../components/usePageTitle'
import { ConfigLine } from '../add-server/ConfigLine'
import { ServerIdentityFields } from '../add-server/ServerIdentityFields'
import { ServerSettingsFields } from '../add-server/ServerSettingsFields'
import {
  identityBody,
  settingsBody,
  settingsOf,
  type IdentityValues,
  type SettingsValues,
} from '../add-server/values'
import { NoServer } from './NoServer'
import { RemoveServer } from './RemoveServerDialog'
import { serverPath } from './serverPath'

export function EditServerPage() {
  const { t } = useTranslation()
  const { data: server, error } = useServer(useParams().id!)
  const title = server && t('edit.title', { name: server.name })
  usePageTitle(title)
  if (!server) return <NoServer error={error} />
  return (
    <div className="page page-narrow">
      <div className="title">
        <Link to={serverPath(server)} className="back">
          {t('edit.back', { name: server.name })}
        </Link>
        <h1>{title}</h1>
      </div>
      <section className="step">
        <h2>{t('edit.identity')}</h2>
        <IdentityForm key={server.id} server={server} />
      </section>
      <section className="step">
        <h2>{t('edit.line')}</h2>
        <p>{t('edit.lineHint')}</p>
        <SettingsForm key={server.id} server={server} />
      </section>
      <section className="step">
        <h2>{t('remove.open')}</h2>
        <p>{t('remove.history')}</p>
        <div className="actions">
          <RemoveServer key={server.id} server={server} />
        </div>
      </section>
    </div>
  )
}

function IdentityForm({ server }: { server: Server }) {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const refresh = useRefresh()
  // Only what was typed: the rest follows the server while the page is open.
  const [typed, setTyped] = useState<Partial<IdentityValues>>({})
  const { name, address, sshPort } = server
  const values = { name, address, sshPort: String(sshPort), ...typed }
  const save = useMutation({
    mutationFn: (body: object) =>
      api(`/servers/${server.id}`, { method: 'PUT', body: JSON.stringify(body) }),
    onSuccess: refresh,
  })
  const errors = fieldErrorsOf(save.error)
  const form = useFocusFirstError(errors)

  function submit(event: SubmitEvent) {
    event.preventDefault()
    if (save.isPending) return
    const body = identityBody(values)
    const hasMoved = body.address !== address || body.sshPort !== sshPort
    const next = server.confirmed && hasMoved ? `/servers/${server.id}/confirm` : serverPath(server)
    save.mutate(body, { onSuccess: () => navigate(next) })
  }

  return (
    <form ref={form} noValidate onSubmit={submit}>
      <ServerIdentityFields
        values={values}
        errors={errors}
        onChange={(change) => setTyped({ ...typed, ...change })}
      />
      {server.confirmed && <p className="hint">{t('edit.moveHint')}</p>}
      {save.error && Object.keys(errors).length === 0 && <ErrorMessage error={save.error} />}
      <div className="actions actions-result">
        <Button type="submit" primary aria-disabled={save.isPending}>
          {t('edit.save')}
        </Button>
        <div role="status">{save.isPending && t('serverForm.saving')}</div>
      </div>
    </form>
  )
}

function SettingsForm({ server }: { server: Server }) {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const refresh = useRefresh()
  const [typed, setTyped] = useState<Partial<SettingsValues>>({})
  const values = { ...settingsOf(server), ...typed }
  const create = useMutation({
    mutationFn: () =>
      api<{ configLine: string }>(`/servers/${server.id}/config-line`, {
        method: 'POST',
        body: JSON.stringify(settingsBody(values)),
      }),
    onSuccess: refresh,
  })
  const errors = fieldErrorsOf(create.error)
  const form = useFocusFirstError(errors)
  const line = create.data?.configLine

  function change(change: Partial<SettingsValues>) {
    setTyped({ ...typed, ...change })
    if (!create.error) create.reset() // the line shown would be that of the choices before
  }

  function submit(event: SubmitEvent) {
    event.preventDefault()
    if (create.isPending) return
    create.mutate(undefined, {
      onSuccess: () => {
        if (!server.confirmed) void navigate(serverPath(server)) // the line is there, with the rest
      },
    })
  }

  return (
    <>
      <form ref={form} noValidate onSubmit={submit}>
        <ServerSettingsFields values={values} errors={errors} onChange={change} />
        {create.error && Object.keys(errors).length === 0 && <ErrorMessage error={create.error} />}
        <div className="actions actions-result">
          <Button type="submit" aria-disabled={create.isPending}>
            {t('edit.createLine')}
          </Button>
          <div role="status">
            {create.isPending
              ? t('edit.creating')
              : line && <StatusLabel tone="ok">{t('edit.lineReady')}</StatusLabel>}
          </div>
        </div>
      </form>
      {line && <ConfigLine key={line} line={line} />}
    </>
  )
}
