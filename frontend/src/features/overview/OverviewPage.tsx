import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import { useContainers, useServers } from '../../api/queries'
import { ErrorMessage } from '../../components/ErrorMessage'
import { LastUpdate } from '../../components/LastUpdate'
import { usePageTitle } from '../../components/usePageTitle'
import { ContainerTable } from './ContainerTable'
import { headline } from './headline'
import { isNotRead } from './isNotRead'
import { ServerCard } from './ServerCard'

export function OverviewPage() {
  const { t } = useTranslation()
  const servers = useServers()
  const containers = useContainers()
  const loaded = servers.data && containers.data
  const failure = servers.error ?? containers.error

  const { key, values } = loaded
    ? headline(servers.data, containers.data)
    : { key: 'overview.title', values: {} }
  // "All fine" is about now: old data cannot say it.
  const title =
    failure && key === 'overview.headline.ok' ? t('overview.headline.outdated') : t(key, values)
  usePageTitle(title)

  if (!loaded) {
    return (
      <div className="page">
        <h1>{title}</h1>
        {failure && <ErrorMessage error={failure} />}
      </div>
    )
  }
  const reachable = servers.data.filter((server) => server.status === 'OK').length
  const problems = containers.data.filter((container) => container.problem)
  return (
    <div className="page">
      <div className="title-with-action">
        <div className="title">
          <h1 aria-live="polite">{title}</h1>
          <LastUpdate queries={[servers, containers]}>
            {servers.data.length === 0
              ? t('overview.invitation')
              : // Without recent readings nobody knows how many there are.
                !servers.data.some(isNotRead) &&
                t('overview.reachable', { count: reachable, total: servers.data.length })}
          </LastUpdate>
        </div>
        <Link to="/servers/new" className="button button-primary">
          {t('overview.addServer')}
        </Link>
      </div>
      {servers.data.length > 0 && (
        <>
          <div className="cards">
            {servers.data.map((server) => (
              <ServerCard
                key={server.id}
                server={server}
                hasProblem={problems.some((c) => c.serverId === server.id)}
              />
            ))}
          </div>
          <ContainerTable containers={containers.data} servers={servers.data} showServer />
        </>
      )}
    </div>
  )
}
