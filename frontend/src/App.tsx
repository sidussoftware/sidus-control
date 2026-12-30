import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { Component, lazy, Suspense, useEffect, useState, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { BrowserRouter, Navigate, Outlet, Route, Routes } from 'react-router'
import { ApiError } from './api/client'
import { Button } from './components/Button'
import { ErrorMessage } from './components/ErrorMessage'
import { Layout } from './components/Layout'
import { usePageTitle } from './components/usePageTitle'
import { ActivityPage } from './features/activity/ActivityPage'
import { AddServerPage } from './features/add-server/AddServerPage'
import { ContinueAddingPage } from './features/add-server/ContinueAddingPage'
import { LoginPage } from './features/auth/LoginPage'
import { SetupPage } from './features/auth/SetupPage'
import { useActivityPing } from './features/auth/useActivityPing'
import { OverviewPage } from './features/overview/OverviewPage'
import { ConfirmIdentityPage } from './features/server/ConfirmIdentityPage'
import { EditServerPage } from './features/server/EditServerPage'
import i18n from './i18n'

// On its own, because the library for the charts is as large as all the rest.
const ServerPage = lazy(() => import('./features/server/ServerPage'))

export default function App() {
  const [queryClient] = useState(
    () =>
      new QueryClient({
        defaultOptions: {
          // "always": by default, calls made while the browser is offline would wait without a word
          // and leave later by themselves, for example a login with an old code.
          // refetchOnReconnect: "always" turns it off.
          queries: { networkMode: 'always', refetchOnReconnect: true, retry: false },
          mutations: { networkMode: 'always' },
        },
      }),
  )
  return (
    <QueryClientProvider client={queryClient}>
      <BrowserRouter>
        <Routes>
          <Route element={<PublicPages />}>
            <Route path="/login" element={<LoginPage />} />
            <Route path="/setup" element={<SetupPage />} />
          </Route>
          <Route element={<AccountPages />}>
            <Route path="/" element={<OverviewPage />} />
            <Route
              path="/servers/:id"
              element={
                <PageErrors>
                  <ServerPage />
                </PageErrors>
              }
            />
            <Route path="/servers/new" element={<AddServerPage />} />
            <Route path="/servers/:id/setup" element={<ContinueAddingPage />} />
            <Route path="/servers/:id/confirm" element={<ConfirmIdentityPage />} />
            <Route path="/servers/:id/edit" element={<EditServerPage />} />
            <Route path="/activity" element={<ActivityPage />} />
            <Route path="*" element={<Navigate to="/" replace />} />
          </Route>
        </Routes>
      </BrowserRouter>
    </QueryClientProvider>
  )
}

function PublicPages() {
  return (
    <Layout>
      <Outlet />
    </Layout>
  )
}

/** Nothing is shown before the server says that there is a session: without one, it is the login. */
function AccountPages() {
  const account = useActivityPing()
  const language = account.data?.language
  useEffect(() => {
    if (language) void i18n.changeLanguage(language)
  }, [language])

  const loggedOut = account.error instanceof ApiError && account.error.code === 'UNAUTHORIZED'
  if (account.isPending || loggedOut) return null // the login page is already loading
  return (
    <Layout loggedIn>
      {account.data ? (
        <Suspense>
          <Outlet />
        </Suspense>
      ) : (
        <Unavailable error={account.error} />
      )}
    </Layout>
  )
}

function Unavailable({ error }: { error: unknown }) {
  const { t } = useTranslation()
  usePageTitle(t('layout.unavailable'))
  return (
    <div className="page">
      <h1>{t('layout.unavailable')}</h1>
      <ErrorMessage error={error} />
    </div>
  )
}

/** A page loaded on its own may be gone after an update of the panel: a reload finds the new one. */
class PageErrors extends Component<{ children: ReactNode }, { error?: unknown }> {
  state: { error?: unknown } = {}

  static getDerivedStateFromError(error: unknown) {
    return { error }
  }

  render() {
    if (!this.state.error) return this.props.children
    return (
      <>
        <Unavailable error={this.state.error} />
        <div className="actions">
          <Button onClick={() => window.location.reload()}>{i18n.t('layout.reload')}</Button>
        </div>
      </>
    )
  }
}
