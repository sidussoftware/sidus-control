import { useQuery } from '@tanstack/react-query'
import { useEffect } from 'react'
import { useLocation } from 'react-router'
import { api } from '../../api/client'
import type { Me } from '../../api/types'

/**
 * The account, asked again at each change of page: the pages refresh their data in background,
 * so this is what tells the server that someone is here and keeps the session alive.
 */
export function useActivityPing() {
  const { pathname } = useLocation()
  const me = useQuery({
    queryKey: ['me'],
    queryFn: () => api<Me>('/auth/me'),
    staleTime: Infinity, // not on its own when the tab comes back to the front
  })
  const { refetch } = me
  useEffect(() => {
    void refetch() // joins the first request if it is still running
  }, [pathname, refetch])
  return me
}
