import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import { isMissing } from '../../api/queries'
import { ErrorMessage } from '../../components/ErrorMessage'
import { usePageTitle } from '../../components/usePageTitle'

interface Props {
  /** The one of the page, if it is known already. */
  title?: string
  error?: Error
}

/** A page about one server while there is nothing to show yet, or no such server. */
export function NoServer({ title, error }: Props) {
  const { t } = useTranslation()
  const missing = isMissing(error)
  const shown = missing ? t('server.notFound') : (title ?? t('server.title'))
  usePageTitle(shown)
  return (
    <div className="page">
      <div className="title">
        <Link to="/" className="back">
          {t('overview.back')}
        </Link>
        <h1>{shown}</h1>
        {missing && <p className="muted">{t('server.notFoundHint')}</p>}
      </div>
      {error && !missing && <ErrorMessage error={error} />}
    </div>
  )
}
