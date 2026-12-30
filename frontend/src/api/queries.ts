import { useQuery, useQueryClient } from '@tanstack/react-query'
import { api, ApiError } from './client'
import { serverNow } from './clock'
import type { ActivityPage, Container, MetricHistory, Server } from './types'

export interface Live<T> {
  /** The last that arrived. */
  readonly data?: T
  /** When it arrived. */
  readonly updatedAt?: Date
  /** Why the last try failed: there until one succeeds. */
  readonly error?: Error
}

/**
 * Data that a page keeps up to date by itself. All in background, the first time too: what tells
 * the server that someone is here is useActivityPing.
 */
function useLive<T>(path: string, keepWhile?: string): Live<T> & { isPlaceholderData: boolean } {
  const { data: live, isPlaceholderData } = useQuery<Live<T>>({
    queryKey: [path],
    // For the library a failure is an answer like the others: a query that never had one forgets
    // its error at each new try, and the page would go back to loading.
    queryFn: async ({ client }) => {
      try {
        return { data: await api<T>(path, { background: true }), updatedAt: serverNow() }
      } catch (error) {
        return { ...client.getQueryData<Live<T>>([path]), error: error as Error }
      }
    },
    refetchInterval: 30_000,
    refetchIntervalInBackground: true, // the title of a hidden tab says how the servers are
    placeholderData: (previous, query) =>
      keepWhile && !previous?.error && String(query?.queryKey[0]).startsWith(keepWhile)
        ? previous
        : undefined,
  })
  return { ...live, isPlaceholderData }
}

export const useServers = () => useLive<Server[]>('/servers')

/** Without data also when the server has been removed: NoServer says so. */
export function useServer(id: string): Live<Server> {
  const server = useLive<Server>(`/servers/${id}`)
  return isMissing(server.error) ? { ...server, data: undefined } : server
}

/** 400: the address of the page has something that is not even an id. */
export const isMissing = (error: unknown) =>
  error instanceof ApiError && (error.status === 404 || error.status === 400)

/** @param serverId without it, those of all the servers */
export const useContainers = (serverId?: string) =>
  useLive<Container[]>(serverId ? `/containers?serverId=${serverId}` : '/containers')

/** While another range loads, it gives the previous one of the same server. */
export const useMetrics = (serverId: string, range: string) =>
  useLive<MetricHistory>(
    `/servers/${serverId}/metrics?range=${range}`,
    `/servers/${serverId}/metrics`,
  )

/** @param page from 1 */
export const useActivities = (page: number) =>
  useLive<ActivityPage>(`/activities?page=${page - 1}`, '/activities')

/**
 * What to do after a change: the page that is open asks again at once, and the next ones do not
 * start from what was there before.
 */
export function useRefresh() {
  const client = useQueryClient()
  return () => {
    client.removeQueries({ type: 'inactive' })
    return client.invalidateQueries()
  }
}
