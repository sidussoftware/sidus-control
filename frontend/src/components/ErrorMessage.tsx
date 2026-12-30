import { useTranslation } from 'react-i18next'
import { ApiError } from '../api/client'
import { StatusLabel } from './StatusLabel'

/** What went wrong in a call, announced as soon as it appears. */
export function ErrorMessage({ error }: { error: unknown }) {
  const { t } = useTranslation()
  const failure = error instanceof ApiError ? error : new ApiError(0, 'UNKNOWN')
  const { code, retryAfter = 60, hint } = failure
  return (
    <div role="alert">
      <StatusLabel tone="problem">
        {t([`errors.${code}`, 'errors.UNKNOWN'], { count: Math.ceil(retryAfter / 60) })}
        {hint && ` ${t([`errors.${hint}`, ''])}`}
      </StatusLabel>
    </div>
  )
}
