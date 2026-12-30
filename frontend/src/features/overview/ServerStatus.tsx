import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import type { Server } from '../../api/types'
import { StatusLabel } from '../../components/StatusLabel'
import { useNow } from '../../components/useNow'
import { formatMoment, formatSince } from '../../i18n'
import { serverPath } from '../server/serverPath'
import { isNotRead } from './isNotRead'

const TONES = {
  OK: 'ok',
  PENDING: 'neutral',
  UNREACHABLE: 'problem',
  HOST_KEY_CHANGED: 'problem',
} as const

/** Whether the panel can read the server. */
export function ServerStatus({ server }: { server: Server }) {
  const { t } = useTranslation()
  const since = formatSince(server.statusSince, useNow())
  const context = isNotRead(server) ? 'notRead' : undefined
  return (
    <StatusLabel tone={TONES[server.status]}>
      {t(`server.status.${server.status}`, { since, context })}
    </StatusLabel>
  )
}

export function Uptime({ server }: { server: Server }) {
  const { t } = useTranslation()
  if (server.uptimeSeconds === null) return null
  const since = formatSince(new Date(0), new Date(server.uptimeSeconds * 1000))
  return <span>{t('server.uptime', { since })}</span>
}

/** Of when the values are, for a server that cannot be read now. */
export function LastValues({ server }: { server: Server }) {
  const { t } = useTranslation()
  const now = useNow()
  if (!server.confirmed) {
    return (
      <p>
        {t('server.unconfirmed')} <Link to={serverPath(server)}>{t('server.continueAdding')}</Link>
      </p>
    )
  }
  if (server.lastContactAt) {
    return <p>{t('server.lastValues', formatMoment(server.lastContactAt, now))}</p>
  }
  return <p>{t(server.status === 'PENDING' ? 'server.pending' : 'server.neverRead')}</p>
}
