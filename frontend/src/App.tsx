import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { useEffect, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { BrowserRouter, Navigate, Outlet, Route, Routes } from 'react-router'
import { ApiError } from './api/client'
import { ErrorMessage } from './components/ErrorMessage'
import { Layout } from './components/Layout'
import { LoginPage } from './features/auth/LoginPage'
import { SetupPage } from './features/auth/SetupPage'
import { useActivityPing } from './features/auth/useActivityPing'
import i18n from './i18n'

export default function App() {
  const [queryClient] = useState(
    () => new QueryClient({ defaultOptions: { queries: { retry: false } } }),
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
            <Route path="/" element={<Overview />} />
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
    <Layout loggedIn>{account.data ? <Outlet /> : <ErrorMessage error={account.error} />}</Layout>
  )
}

/** Only the title, until the overview exists. */
function Overview() {
  const { t } = useTranslation()
  return (
    <div className="page">
      <title>{`${t('overview.title')} · Sidus Control`}</title>
      <h1>{t('overview.title')}</h1>
    </div>
  )
}
