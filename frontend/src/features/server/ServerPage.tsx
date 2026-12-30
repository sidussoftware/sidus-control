import { useTranslation } from 'react-i18next'
import { Link, useParams, useSearchParams } from 'react-router'
import { ApiError } from '../../api/client'
import { useContainers, useMetrics, useServer } from '../../api/queries'
import type { MetricPoint, Server } from '../../api/types'
import { ErrorMessage } from '../../components/ErrorMessage'
import { LastUpdate } from '../../components/LastUpdate'
import { StatusLabel } from '../../components/StatusLabel'
import { usePageTitle } from '../../components/usePageTitle'
import { formatBytes, formatDate, formatMegabits, formatPercent, formatRate } from '../../i18n'
import { ContainerTable } from '../overview/ContainerTable'
import { percentOf } from '../overview/percentOf'
import { LastValues, ServerStatus, Uptime } from '../overview/ServerStatus'
import { MetricChart } from './MetricChart'

const RANGES = ['1h', '6h', '24h', '7d', '30d']

export default function ServerPage() {
  const { t } = useTranslation()
  const id = useParams().id!
  const [params, setParams] = useSearchParams()
  const range = RANGES.find((r) => r === params.get('range')) ?? '24h'
  const server = useServer(id)
  const containers = useContainers(id)
  const metrics = useMetrics(id, range)

  // 400: the address of the page has something that is not even an id.
  const { error } = server
  const isMissing = error instanceof ApiError && (error.status === 404 || error.status === 400)
  const title = isMissing ? t('server.notFound') : (server.data?.name ?? t('server.title'))
  usePageTitle(title)

  const back = (
    <Link to="/" className="back">
      {t('overview.back')}
    </Link>
  )
  if (isMissing || !server.data || !containers.data) {
    const failure = error ?? containers.error
    return (
      <div className="page">
        <div className="title">
          {back}
          <h1>{title}</h1>
          {isMissing && <p className="muted">{t('server.notFoundHint')}</p>}
        </div>
        {failure && !isMissing && <ErrorMessage error={failure} />}
      </div>
    )
  }
  const { data } = server
  return (
    <div className="page">
      <div className="title">
        {back}
        <div className="title-status">
          <h1>{data.name}</h1>
          <ServerStatus server={data} />
        </div>
        <Facts server={data} />
        <LastUpdate queries={[server, containers, metrics]} />
      </div>
      <section className="section">
        <div className="title-with-action">
          <h2>{t('chart.title')}</h2>
          <div className="ranges" role="group" aria-label={t('chart.range')}>
            {RANGES.map((r) => (
              <button
                key={r}
                type="button"
                className="button"
                aria-pressed={r === range}
                onClick={() => setParams({ range: r }, { replace: true })}
              >
                {t(`chart.ranges.${r}`)}
              </button>
            ))}
          </div>
        </div>
        {metrics.data ? (
          <div
            className={`charts${data.status === 'OK' ? '' : ' stale'}`}
            aria-busy={metrics.isPlaceholderData}
          >
            <Charts
              server={data}
              points={metrics.data.points}
              upToDate={!server.isError && !metrics.isError}
            />
          </div>
        ) : (
          metrics.error && <ErrorMessage error={metrics.error} />
        )}
      </section>
      <ContainerTable containers={containers.data} servers={[data]} />
    </div>
  )
}

function Facts({ server }: { server: Server }) {
  const { t } = useTranslation()
  const { status, current, cores, role } = server
  return (
    <>
      {server.lastError && <p>{t([`errors.${server.lastError}`, 'errors.UNKNOWN'])}</p>}
      {status === 'OK' && server.dockerError && (
        <StatusLabel tone="problem">
          {t([`errors.${server.dockerError}`, 'errors.DOCKER_UNREACHABLE'])}
        </StatusLabel>
      )}
      {server.scriptOutdated && (
        <StatusLabel tone="warning">{t('server.scriptOutdated')}</StatusLabel>
      )}
      {status !== 'OK' && <LastValues server={server} />}
      {current && cores !== null && (
        <p className="muted">
          {t('server.size', {
            count: cores,
            memory: formatBytes(current.memoryTotal),
            disk: formatBytes(current.diskTotal),
          })}{' '}
          <Uptime server={server} />.
        </p>
      )}
      <p className="muted">{t(`server.role.${role}`, { appsDir: server.appsDir })}</p>
    </>
  )
}

interface ChartsProps {
  server: Server
  points: MetricPoint[]
  /** Whether both arrived with the last refresh. */
  upToDate: boolean
}

function Charts({ server, points, upToDate }: ChartsProps) {
  const { t } = useTranslation()
  const { current } = server
  const isNow = upToDate && server.status === 'OK'
  const readAt = server.lastContactAt && formatDate(server.lastContactAt, 'both')
  const common = {
    points,
    endsNow: upToDate,
    when: current && readAt ? (isNow ? t('chart.now') : readAt) : '',
  }
  const percent = { top: 100, formatTick: String, formatValue: formatPercent }
  const total = (bytes?: number) =>
    bytes === undefined ? '' : t('server.of', { total: formatBytes(bytes) })
  return (
    <>
      <MetricChart
        title={`${t('server.cpu')} (%)`}
        series={[
          {
            metric: 'cpu',
            label: t('chart.usage'),
            now: formatPercent(current?.cpuPercent ?? null),
          },
        ]}
        {...percent}
        {...common}
      />
      <MetricChart
        title={`${t('server.memory')} (%)`}
        series={[
          {
            metric: 'memory',
            label: total(current?.memoryTotal),
            now: formatPercent(current && percentOf(current.memoryUsed, current.memoryTotal)),
          },
        ]}
        {...percent}
        {...common}
      />
      <MetricChart
        title={`${t('server.disk')} (%)`}
        series={[
          {
            metric: 'disk',
            label: total(current?.diskTotal),
            now: formatPercent(current && percentOf(current.diskUsed, current.diskTotal)),
          },
        ]}
        {...percent}
        {...common}
      />
      <MetricChart
        title={`${t('server.network')} (Mbit/s)`}
        series={[
          {
            metric: 'rx',
            label: t('chart.in'),
            now: formatMegabits(current?.rxBytesPerSecond ?? null),
          },
          {
            metric: 'tx',
            label: t('chart.out'),
            now: formatMegabits(current?.txBytesPerSecond ?? null),
          },
        ]}
        top={networkTop(points)}
        formatTick={formatMegabits}
        formatValue={formatRate}
        {...common}
      />
    </>
  )
}

/**
 * A round number of Mbit/s above all the averages, in bytes per second. Not less than 0.1 Mbit/s,
 * or the few bytes of an idle server would look like a lot of traffic.
 */
function networkTop(points: MetricPoint[]) {
  const highest = Math.max(...points.map(({ rxAvg, txAvg }) => Math.max(rxAvg ?? 0, txAvg ?? 0)))
  const megabits = Math.max(0.1, (highest * 8) / 1_000_000)
  const power = 10 ** Math.floor(Math.log10(megabits))
  const top = [1, 2, 5, 10].map((step) => step * power).find((value) => value >= megabits)!
  return (top * 1_000_000) / 8
}
