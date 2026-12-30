import { render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { Link, MemoryRouter } from 'react-router'
import userEvent from '@testing-library/user-event'
import { expect, it } from 'vitest'
import { mockApi } from '../../testing'
import { useActivityPing } from './useActivityPing'

function Page() {
  return (
    <>
      <p>{useActivityPing().data?.username}</p>
      <Link to="/servers/1">Server</Link>
      <Link to="/servers/1?range=7d">7 days</Link>
    </>
  )
}

it('pings /auth/me without X-Background when the address changes', async () => {
  const requests = mockApi({ 'GET /auth/me': { body: { username: 'ana', language: 'en' } } })
  render(
    <QueryClientProvider client={new QueryClient()}>
      <MemoryRouter>
        <Page />
      </MemoryRouter>
    </QueryClientProvider>,
  )
  await screen.findByText('ana')
  expect(requests).toHaveLength(1)

  await userEvent.click(screen.getByRole('link', { name: 'Server' }))

  await waitFor(() => expect(requests).toHaveLength(2))
  expect(requests[1].path).toBe('/auth/me')
  expect(requests[1].headers.has('X-Background')).toBe(false)

  await userEvent.click(screen.getByRole('link', { name: '7 days' }))

  await waitFor(() => expect(requests).toHaveLength(3))
})
