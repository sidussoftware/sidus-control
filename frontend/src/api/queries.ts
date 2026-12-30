import { useQuery } from '@tanstack/react-query'
import { api } from './client'
import type { Container, MetricHistory, Server } from './types'

/**
 * Data that a page keeps up to date by itself. All in background, the first time too: what tells
 * the server that someone is here is useActivityPing.
 */
function useLive<T>(path: string, keepWhile?: string) {
  return useQuery({
    queryKey: [path],
    queryFn: () => api<T>(path, { background: true }),
    refetchInterval: 30_000,
    placeholderData: (previous, query) =>
      keepWhile && String(query?.queryKey[0]).startsWith(keepWhile) ? previous : undefined,
  })
}

export const useServers = () => useLive<Server[]>('/servers')

export const useServer = (id: string) => useLive<Server>(`/servers/${id}`)

/** @param serverId without it, those of all the servers */
export const useContainers = (serverId?: string) =>
  useLive<Container[]>(serverId ? `/containers?serverId=${serverId}` : '/containers')

/** While another range loads, it gives the previous one of the same server. */
export const useMetrics = (serverId: string, range: string) =>
  useLive<MetricHistory>(
    `/servers/${serverId}/metrics?range=${range}`,
    `/servers/${serverId}/metrics`,
  )
