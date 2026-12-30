import { Trans, useTranslation } from 'react-i18next'
import { Link, Navigate, useParams } from 'react-router'
import { useServer } from '../../api/queries'
import { StatusLabel } from '../../components/StatusLabel'
import { usePageTitle } from '../../components/usePageTitle'
import { ConfirmStep } from '../add-server/ConfirmStep'
import { NoServer } from './NoServer'
import { serverPath } from './serverPath'

/** For a server confirmed before, whose identity or address has changed. */
export function ConfirmIdentityPage() {
  const { t } = useTranslation()
  const { data: server, error } = useServer(useParams().id!)
  const title = server && t('identity.title', { name: server.name })
  usePageTitle(title)
  if (!server) return <NoServer error={error} />
  if (!server.confirmed) return <Navigate to={serverPath(server)} replace />
  return (
    <div className="page page-narrow">
      <div className="title">
        <Link to={serverPath(server)} className="back">
          {t('edit.back', { name: server.name })}
        </Link>
        <h1>{title}</h1>
      </div>
      <div className="step">
        {server.status === 'HOST_KEY_CHANGED' ? (
          <StatusLabel tone="problem">{t('errors.HOST_KEY_CHANGED')}</StatusLabel>
        ) : (
          <p>{t('identity.address', { address: server.address, port: server.sshPort })}</p>
        )}
        <p>
          <Trans
            i18nKey="identity.reinstalled"
            components={{ line: <Link to={`/servers/${server.id}/edit`} /> }}
          />
        </p>
        <ConfirmStep serverId={server.id} submitLabel={t('confirm.again')} />
      </div>
    </div>
  )
}
