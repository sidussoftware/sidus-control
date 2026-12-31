import { useMutation } from '@tanstack/react-query'
import { useEffect, useRef, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, NavLink, useLocation, useNavigationType } from 'react-router'
import { api } from '../api/client'
import type { Language } from '../i18n'
import { Button } from './Button'
import { ErrorMessage } from './ErrorMessage'
import { ANNOUNCEMENT_ID, useFocusOnChange } from './focus'

/**
 * The frame of every page.
 *
 * @param loggedIn also shows the logout, and stores the language in the account
 */
export function Layout({ loggedIn, children }: { loggedIn?: boolean; children: ReactNode }) {
  const { t, i18n } = useTranslation()
  const { pathname, key } = useLocation()
  // The first page of a visit has the key "default", and starts from the top like any other site.
  const main = useFocusOnChange<HTMLElement>(pathname, key !== 'default')
  // Going back or forward, the browser itself returns to where the page was.
  const isNewPage = useNavigationType() !== 'POP'
  const shownPath = useRef<string>(null)
  useEffect(() => {
    if (shownPath.current === pathname) return // only the rest of the address has changed
    shownPath.current = pathname
    if (isNewPage) window.scrollTo(0, 0)
  }, [pathname, isNewPage])

  const changeLanguage = useMutation({
    mutationFn: async (language: Language) => {
      await i18n.changeLanguage(language)
      if (loggedIn) {
        await api('/auth/me/language', { method: 'PUT', body: JSON.stringify({ language }) })
      }
    },
  })
  const logOut = useMutation({
    mutationFn: () => api('/auth/logout', { method: 'POST' }),
    // With a page load, so that no data stays in memory or behind the back button.
    onSuccess: () => window.location.replace('/login'),
  })
  const error = logOut.error ?? changeLanguage.error

  return (
    <>
      <header className="header">
        <div className="header-content">
          {loggedIn ? <Link to="/">Sidus Control</Link> : <span>Sidus Control</span>}
          <div className="actions">
            {loggedIn && <NavLink to="/activity">{t('activity.title')}</NavLink>}
            <label>
              {t('layout.language')}
              <select
                value={i18n.language}
                onChange={(event) => changeLanguage.mutate(event.target.value as Language)}
              >
                <option value="en" lang="en">
                  English
                </option>
                <option value="it" lang="it">
                  Italiano
                </option>
              </select>
            </label>
            {loggedIn && <Button onClick={() => logOut.mutate()}>{t('layout.logOut')}</Button>}
          </div>
        </div>
      </header>
      <main ref={main} tabIndex={-1}>
        {error && <ErrorMessage error={error} />}
        {children}
        <div id={ANNOUNCEMENT_ID} className="visually-hidden" aria-live="assertive" />
      </main>
      {/* Not before the login: strangers need not read it at a glance. */}
      {loggedIn && <footer className="footer">Sidus Control {__VERSION__}</footer>}
    </>
  )
}
