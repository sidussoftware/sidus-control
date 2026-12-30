import type { ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import type { Live } from '../api/queries'
import { formatMoment } from '../i18n'
import { StatusLabel } from './StatusLabel'
import { useNow } from './useNow'

interface Props {
  /** Those that make up the page: the oldest answer counts. */
  queries: Live<unknown>[]
  /** What to say before, on the same line. */
  children?: ReactNode
}

/** When the data of the page arrived, and whether the last refresh failed. */
export function LastUpdate({ queries, children }: Props) {
  const { t } = useTranslation()
  const now = useNow()
  const answered = queries.filter((query) => query.updatedAt)
  const oldest = new Date(Math.min(...answered.map((query) => Number(query.updatedAt))))
  return (
    <>
      <p className="muted">
        {children} {t('refresh.last', formatMoment(oldest, now))}
      </p>
      {answered.some((query) => query.error) && (
        <div role="alert">
          <StatusLabel tone="problem">{t('refresh.failed')}</StatusLabel>
        </div>
      )}
    </>
  )
}
