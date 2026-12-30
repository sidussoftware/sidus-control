import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import type { Server } from '../../api/types'
import { StatusLabel } from '../../components/StatusLabel'
import { formatMegabits, formatPercent, formatRate, formatUsage } from '../../i18n'
import { serverPath } from '../server/serverPath'
import { percentOf } from './percentOf'
import { LastValues, ServerStatus, Uptime } from './ServerStatus'

/** @param hasProblem whether a container of the server is to be checked */
export function ServerCard({ server, hasProblem }: { server: Server; hasProblem: boolean }) {
  const { t } = useTranslation()
  const { current, status } = server
  const isRed = status === 'UNREACHABLE' || status === 'HOST_KEY_CHANGED' || server.dockerError
  return (
    <section className={`card${isRed ? ' card-problem' : ''}${status === 'OK' ? '' : ' stale'}`}>
      <div className="card-title">
        <h2>
          <Link to={serverPath(server)}>{server.name}</Link>
        </h2>
        <ServerStatus server={server} />
      </div>
      {current && (
        <>
          <Meter
            name={t('server.cpu')}
            percent={current.cpuPercent}
            detail={t('server.ofCores', { count: server.cores ?? 0 })}
          />
          <Meter
            name={t('server.memory')}
            percent={percentOf(current.memoryUsed, current.memoryTotal)}
            detail={t('server.usage', formatUsage(current.memoryUsed, current.memoryTotal))}
          />
          <Meter
            name={t('server.disk')}
            percent={percentOf(current.diskUsed, current.diskTotal)}
            detail={t('server.usage', formatUsage(current.diskUsed, current.diskTotal))}
          />
          <p className="card-details muted">
            <span>
              {t('server.networkNow', {
                in: formatRate(current.rxBytesPerSecond),
                out: formatMegabits(current.txBytesPerSecond),
              })}
            </span>
            <Uptime server={server} />
          </p>
        </>
      )}
      <div className="card-footer">
        {status === 'OK' ? (
          <Containers server={server} hasProblem={hasProblem} />
        ) : (
          <LastValues server={server} />
        )}
        {server.scriptOutdated && (
          <StatusLabel tone="warning">{t('server.scriptOutdated')}</StatusLabel>
        )}
      </div>
    </section>
  )
}

function Meter(props: { name: string; percent: number | null; detail: string }) {
  return (
    <div>
      <div className="meter-label">
        <span>{props.name}</span>
        <span className="muted">
          <strong>{formatPercent(props.percent)}</strong> {props.detail}
        </span>
      </div>
      <div className="meter">
        <div style={{ width: `${props.percent ?? 0}%` }} />
      </div>
    </div>
  )
}

function Containers({ server, hasProblem }: { server: Server; hasProblem: boolean }) {
  const { t } = useTranslation()
  const { containersOk: ok, containersTotal: total } = server
  if (server.docker === 'NONE') {
    return <StatusLabel tone="neutral">{t('server.noDocker')}</StatusLabel>
  }
  if (server.dockerError) return <StatusLabel tone="problem">{t('server.dockerDown')}</StatusLabel>
  if (total === 0) return <StatusLabel tone="neutral">{t('server.noContainers')}</StatusLabel>
  return (
    // Fewer than all is not a problem by itself: one may be starting, or paused.
    <StatusLabel tone={hasProblem ? 'problem' : ok === total ? 'ok' : 'neutral'}>
      {t('server.healthy', { ok, total })}
    </StatusLabel>
  )
}
