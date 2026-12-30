import type { UseQueryResult } from '@tanstack/react-query'
import type { ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { formatMoment } from '../i18n'
import { StatusLabel } from './StatusLabel'
import { useNow } from './useNow'

interface Props {
  /** Those that make up the page: the oldest answer counts. */
  queries: UseQueryResult[]
  /** What to say before, on the same line. */
  children?: ReactNode
}

/** When the data of the page arrived, and whether the last refresh failed. */
export function LastUpdate({ queries, children }: Props) {
  const { t } = useTranslation()
  const now = useNow()
  const answered = queries.filter((query) => query.dataUpdatedAt > 0)
  const oldest = new Date(Math.min(...answered.map((query) => query.dataUpdatedAt)))
  return (
    <>
      <p className="muted">
        {children} {t('refresh.last', formatMoment(oldest, now))}
      </p>
      {answered.some((query) => query.isError) && (
        <div role="alert">
          <StatusLabel tone="problem">{t('refresh.failed')}</StatusLabel>
        </div>
      )}
    </>
  )
}
