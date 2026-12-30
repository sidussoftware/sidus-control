import { useId } from 'react'
import { useTranslation } from 'react-i18next'
import type { Container, Server } from '../../api/types'
import { StatusLabel } from '../../components/StatusLabel'
import { useNow } from '../../components/useNow'
import { formatBytes, formatPercent, formatSince } from '../../i18n'
import { isNotRead } from './isNotRead'

interface Props {
  containers: Container[]
  /** The servers they are on. */
  servers: Server[]
  showServer?: boolean
}

/** The containers, those to be checked first. On a narrow screen each row becomes a card. */
export function ContainerTable({ containers, servers, showServer }: Props) {
  const { t } = useTranslation()
  const title = useId()
  const now = useNow()
  if (containers.length === 0) {
    return (
      <section className="section">
        <h2>{t('container.title')}</h2>
        <p className="muted">{t(whyNone(servers))}</p>
      </section>
    )
  }
  const sorted = containers.toSorted((a, b) => Number(b.problem) - Number(a.problem))
  const columns = ['app', 'server', 'name', 'version', 'state', 'cpu', 'memory'].filter(
    (column) => showServer || column !== 'server',
  )
  // The roles are those the elements already have: some browsers drop them when CSS changes `display`.
  return (
    <section className="section">
      <h2 id={title}>{t('container.title')}</h2>
      <table role="table" aria-labelledby={title}>
        <thead>
          <tr role="row">
            {columns.map((column) => (
              <th key={column} role="columnheader" scope="col" className={`column-${column}`}>
                {t(`container.${column}`)}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {sorted.map((container) => (
            <tr key={container.id} role="row">
              <th role="rowheader" scope="row">
                {container.app}
              </th>
              {[
                ...(showServer ? [container.serverName] : []),
                container.container,
                versionOf(container),
                <State
                  container={container}
                  now={now}
                  server={servers.find((server) => server.id === container.serverId)}
                />,
                formatPercent(container.cpuPercent),
                formatBytes(container.memoryBytes),
              ].map((value, i) => (
                // eslint-disable-next-line jsx-a11y/no-interactive-element-to-noninteractive-role
                <td key={i} role="cell" data-label={t(`container.${columns[i + 1]}`)}>
                  {value}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </section>
  )
}

/** The version, with the name of the image where it is a short one: "17" alone says little. */
function versionOf({ image, version }: Container) {
  if (version === null) return '–'
  return !image.includes('/') && image.endsWith(`:${version}`) ? image : version
}

function whyNone(servers: Server[]) {
  if (servers.every((server) => server.docker === 'NONE')) return 'container.noDocker'
  const isKnown = servers.some((server) => server.status === 'OK' && !server.dockerError)
  return isKnown ? 'container.none' : 'container.notRead'
}

interface StateProps {
  container: Container
  server?: Server
  now: Date
}

function State({ container, server, now }: StateProps) {
  const { t } = useTranslation()
  const { status, problem } = container
  // How long it has been running is what Docker says: the panel may know it only since yesterday.
  const start = (status === 'OK' && container.startedAt) || container.statusSince
  const since = formatSince(start, now)
  const context = status === 'UNKNOWN' ? whyUnknown(server) : undefined
  return (
    <StatusLabel tone={problem ? 'problem' : status === 'OK' ? 'ok' : 'neutral'}>
      {t(`container.status.${status}`, { since, context })}
    </StatusLabel>
  )
}

function whyUnknown(server?: Server) {
  if (server?.status === 'OK') return server.dockerError ? 'docker' : undefined
  if (server?.status === 'PENDING') return 'pending'
  return server && isNotRead(server) ? 'notRead' : 'server'
}
