import { Trans, useTranslation } from 'react-i18next'
import { Link, useSearchParams } from 'react-router'
import { useActivities } from '../../api/queries'
import type { Activity } from '../../api/types'
import { ErrorMessage } from '../../components/ErrorMessage'
import { useFocusOnChange } from '../../components/focus'
import { GuideLink } from '../../components/GuideLink'
import { LastUpdate } from '../../components/LastUpdate'
import { StatusLabel } from '../../components/StatusLabel'
import { usePageTitle } from '../../components/usePageTitle'
import { formatDate } from '../../i18n'

export function ActivityPage() {
  const { t } = useTranslation()
  usePageTitle(t('activity.title'))
  const asked = Math.max(1, Math.floor(Number(useSearchParams()[0].get('page'))) || 1)
  const activities = useActivities(asked)
  // The links are at the end of the list, and the next page starts from its top.
  const heading = useFocusOnChange<HTMLHeadingElement>(asked)
  const { data, error } = activities
  return (
    <div className="page">
      <div className="title">
        <h1 ref={heading} id="activity-title" tabIndex={-1}>
          {t('activity.title')}
        </h1>
        {data && <LastUpdate queries={[activities]}>{t('activity.period')}</LastUpdate>}
        {!data && error && <ErrorMessage error={error} />}
      </div>
      {data && (
        <div className="section" aria-busy={activities.isPlaceholderData}>
          {data.content.length > 0 ? (
            <ActivityTable activities={data.content} />
          ) : (
            <p className="muted">{t('activity.none')}</p>
          )}
          <Pages page={data.page.number + 1} total={data.page.totalPages} />
        </div>
      )}
    </div>
  )
}

function ActivityTable({ activities }: { activities: Activity[] }) {
  const { t } = useTranslation()
  // The roles are those the elements already have: some browsers drop them when CSS changes `display`.
  return (
    <table role="table" aria-labelledby="activity-title">
      <thead>
        <tr role="row">
          {['what', 'when', 'ip'].map((column) => (
            <th key={column} role="columnheader" scope="col" className={`column-${column}`}>
              {t(`activity.${column}`)}
            </th>
          ))}
        </tr>
      </thead>
      <tbody>
        {activities.map(({ at, type, detail, ip }, i) => (
          <tr key={i} role="row">
            <th role="rowheader" scope="row">
              {type === 'LOGIN_BLOCKED' ? (
                <Blocked />
              ) : (
                t(`activity.type.${type}`, { name: detail })
              )}
            </th>
            {/* eslint-disable-next-line jsx-a11y/no-interactive-element-to-noninteractive-role */}
            <td role="cell" data-label={t('activity.when')}>
              <time dateTime={at}>{formatDate(at, 'both')}</time>
            </td>
            {/* eslint-disable-next-line jsx-a11y/no-interactive-element-to-noninteractive-role */}
            <td role="cell" data-label={t('activity.ip')}>
              {ip ?? '–'}
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

/** The only one to act on: whoever tried had the password. */
function Blocked() {
  const { t } = useTranslation()
  return (
    <>
      <StatusLabel tone="problem">{t('activity.type.LOGIN_BLOCKED')}</StatusLabel>
      <p className="note">
        <Trans i18nKey="activity.blocked" components={{ guide: <GuideLink page="install" /> }} />
      </p>
    </>
  )
}

/** @param page from 1; it can be after the last one, when old activities have been deleted */
function Pages({ page, total }: { page: number; total: number }) {
  const { t } = useTranslation()
  if (total <= 1 && page === 1) return null
  const link = (to: number, text: string) => (
    <Link to={`/activity?page=${to}`} className="button">
      {text}
    </Link>
  )
  return (
    <nav aria-label={t('activity.pages')} className="actions actions-result">
      {page > 1 && link(Math.max(1, Math.min(page - 1, total)), t('activity.newer'))}
      {page <= total && <span>{t('activity.page', { page, total })}</span>}
      {page < total && link(page + 1, t('activity.older'))}
    </nav>
  )
}
