import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, Navigate, useParams } from 'react-router'
import { api } from '../../api/client'
import { useServer } from '../../api/queries'
import type { Server } from '../../api/types'
import { Button } from '../../components/Button'
import { ErrorMessage } from '../../components/ErrorMessage'
import { usePageTitle } from '../../components/usePageTitle'
import { NoServer } from '../server/NoServer'
import { RemoveServer } from '../server/RemoveServerDialog'
import { ConfigLine } from './ConfigLine'
import { ConfirmStep } from './ConfirmStep'
import { settingsBody, settingsOf } from './values'

/** The steps after the first, for a server that is not confirmed yet: today, or another day. */
export function ContinueAddingPage() {
  const { t } = useTranslation()
  const { data: server, error } = useServer(useParams().id!)
  usePageTitle(server && t('addServer.title'))
  if (!server) return <NoServer title={t('addServer.title')} error={error} />
  if (server.confirmed) return <Navigate to={`/servers/${server.id}`} replace />
  return (
    <div className="page page-narrow">
      <div className="title">
        <Link to="/" className="back">
          {t('overview.back')}
        </Link>
        <h1>{t('addServer.title')}</h1>
        <p className="muted">{t('addServer.notYet')}</p>
      </div>
      <section className="step">
        <h2>{t('addServer.describe')}</h2>
        <Summary server={server} />
        <div className="actions">
          <Link to={`/servers/${server.id}/edit`} className="button">
            {t('addServer.edit')}
          </Link>
          <RemoveServer key={server.id} server={server} />
        </div>
      </section>
      <section className="step">
        <h2>{t('addServer.install')}</h2>
        <CurrentLine key={server.id} server={server} />
      </section>
      <section className="step">
        <h2>{t('addServer.check')}</h2>
        <ConfirmStep server={server} submitLabel={t('confirm.add')} />
      </section>
    </div>
  )
}

function Summary({ server }: { server: Server }) {
  const { t } = useTranslation()
  const rows = [
    [t('serverForm.name'), server.name],
    [t('serverForm.address'), server.address],
    [t('serverForm.sshPort'), server.sshPort],
    [t('serverForm.docker'), t(`serverForm.dockerMode.${server.docker}`)],
    ...(server.dockerUser ? [[t('serverForm.dockerUser'), server.dockerUser]] : []),
    [t('serverForm.role'), t(`serverForm.roles.${server.role}`)],
    ...(server.appsDir ? [[t('serverForm.appsDir'), server.appsDir]] : []),
  ]
  return (
    <dl className="summary">
      {rows.map(([label, value]) => (
        <div key={label}>
          <dt className="muted">{label}</dt>
          <dd>{value}</dd>
        </div>
      ))}
    </dl>
  )
}

function CurrentLine({ server }: { server: Server }) {
  const { t } = useTranslation()
  const [retried, setRetried] = useState(false)
  const path = `/servers/${server.id}`
  const line = useQuery({
    queryKey: ['config-line', server.id, settingsBody(settingsOf(server))],
    queryFn: async () => {
      // Asking for the line also stores the settings: those of this moment, or it would undo a
      // change made in another tab.
      const now = await api<Server>(path)
      const body = JSON.stringify(settingsBody(settingsOf(now)))
      return api<{ configLine: string }>(`${path}/config-line`, { method: 'POST', body })
    },
    staleTime: Infinity, // it changes only with the settings
  })
  if (line.data) {
    const { configLine } = line.data
    return <ConfigLine key={configLine} line={configLine} takesFocus={retried} />
  }
  if (line.errorUpdateCount === 0) return null
  return (
    <>
      {line.error && <ErrorMessage error={line.error} />}
      <div className="actions actions-result">
        <Button
          aria-disabled={line.isFetching}
          onClick={() => {
            if (line.isFetching) return
            setRetried(true)
            void line.refetch()
          }}
        >
          {t('configLine.retry')}
        </Button>
        <div role="status">{line.isFetching && t('configLine.asking')}</div>
      </div>
    </>
  )
}
