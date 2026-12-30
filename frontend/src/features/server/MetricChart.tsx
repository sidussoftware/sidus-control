import { useTranslation } from 'react-i18next'
import {
  Area,
  AreaChart,
  CartesianGrid,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts'
import type { MetricPoint } from '../../api/types'
import { formatDate } from '../../i18n'

type Metric = 'cpu' | 'memory' | 'disk' | 'rx' | 'tx'

interface Series {
  metric: Metric
  /** What it is, next to its value now. */
  label: string
  now: string
}

interface Props {
  title: string
  /** Of when the values now are; empty if there is none. */
  when: string
  points: MetricPoint[]
  /** Whether the last point is now. */
  endsNow: boolean
  series: Series[]
  /** The highest value of the scale, which starts from 0. */
  top: number
  formatTick: (value: number) => string
  formatValue: (value: number | null) => string
}

const HEIGHT = 166
const COLORS = ['var(--chart-1)', 'var(--chart-2)']

/** The averages as lines, broken where there is no data; the tooltip has the maximums too. */
export function MetricChart({ title, when, points, endsNow, series, ...scale }: Props) {
  const { t } = useTranslation()
  const { top, formatTick, formatValue } = scale
  const describe = ({ label }: Series, avg: number | null, max: number | null) =>
    (series.length > 1 ? `${label}: ` : '') +
    t('chart.values', { avg: formatValue(avg), max: formatValue(max) })

  const known = ({ metric }: Series, kind: 'Avg' | 'Max') =>
    points.map((point) => point[`${metric}${kind}`]).filter((value) => value !== null)
  const isEmpty = series.every((s) => known(s, 'Avg').length === 0)
  const summary = series.map((s) => {
    const averages = known(s, 'Avg')
    if (averages.length === 0) return describe(s, null, null)
    const average = averages.reduce((sum, value) => sum + value, 0) / averages.length
    return describe(s, average, Math.max(...known(s, 'Max')))
  })
  const from = points[0].at
  const to = points[points.length - 1].at
  const label = labelOf(from, to)

  return (
    <figure>
      <figcaption>
        <strong>{title}</strong>
        <span className="hint">{when}</span>
      </figcaption>
      <div className="chart-values">
        {series.map((s, i) => (
          <span key={s.metric}>
            <LineKey index={i} />
            <strong>{s.now}</strong>
            <span className="hint">{s.label}</span>
          </span>
        ))}
      </div>
      {isEmpty ? (
        <p className="chart-empty muted">{t('chart.empty')}</p>
      ) : (
        <>
          <ResponsiveContainer height={HEIGHT} initialDimension={{ width: 500, height: HEIGHT }}>
            <AreaChart
              data={points}
              margin={{ top: 8, right: 0, bottom: 8, left: 0 }}
              aria-label={`${title}, ${formatDate(from, 'both')} – ${formatDate(to, 'both')}. ${summary.join('. ')}.`}
            >
              <CartesianGrid vertical={false} stroke="var(--light-line)" />
              <XAxis dataKey="at" hide />
              <YAxis
                width={44}
                domain={[0, top]}
                ticks={[0, top / 2, top]}
                interval={0} // all: by default the one at the edge is left out
                tickFormatter={formatTick}
                axisLine={false}
                tickLine={false}
                tick={{ fill: 'var(--muted)', fontSize: 13 }}
              />
              {series.map(({ metric }, i) => (
                <Area
                  key={metric}
                  dataKey={`${metric}Avg`}
                  connectNulls={false}
                  isAnimationActive={false}
                  stroke={COLORS[i]}
                  strokeWidth={2}
                  strokeLinejoin="round"
                  fill={COLORS[i]}
                  fillOpacity={0.1}
                  dot={({ cx, cy, index }) =>
                    // Without neighbours there is no line: only a dot can show it.
                    isAlone(points, index, metric) ? (
                      <circle
                        key={index}
                        className="isolated-point"
                        cx={cx}
                        cy={cy}
                        r={2.5}
                        fill={COLORS[i]}
                      />
                    ) : null
                  }
                />
              ))}
              <Tooltip
                filterNull={false} // also to say that there is no data
                isAnimationActive={false}
                cursor={{ stroke: 'var(--text)' }}
                content={({ active, label: at }) => {
                  const point = active && points.find((p) => p.at === at)
                  return (
                    <div role="status" className="tooltip">
                      {point && (
                        <>
                          <p className="muted">{formatDate(point.at, 'both')}</p>
                          {series.map((s, i) => (
                            <p key={s.metric}>
                              <LineKey index={i} />
                              <span>
                                {point[`${s.metric}Avg`] === null
                                  ? t('chart.gap')
                                  : describe(s, point[`${s.metric}Avg`], point[`${s.metric}Max`])}
                              </span>
                            </p>
                          ))}
                        </>
                      )}
                    </div>
                  )
                }}
              />
            </AreaChart>
          </ResponsiveContainer>
          <div className="chart-times hint" aria-hidden="true">
            <span>{label(from)}</span>
            <span>{label(points[Math.floor((points.length - 1) / 2)].at)}</span>
            <span>{endsNow ? t('chart.now') : label(to)}</span>
          </div>
        </>
      )}
    </figure>
  )
}

function LineKey({ index }: { index: number }) {
  return <span className="line-key" style={{ background: COLORS[index] }} />
}

function isAlone(points: MetricPoint[], index: number, metric: Metric) {
  const at = (i: number) => points[i]?.[`${metric}Avg`] ?? null
  return at(index) !== null && at(index - 1) === null && at(index + 1) === null
}

/** Only what tells the times of the axis apart. */
function labelOf(from: string, to: string) {
  const hours = (Date.parse(to) - Date.parse(from)) / 3_600_000
  const parts = hours <= 6 ? 'time' : hours <= 7 * 24 ? 'both' : 'day'
  return (at: string) => formatDate(at, parts)
}
