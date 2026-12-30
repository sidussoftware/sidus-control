import { useQuery } from '@tanstack/react-query'
import { api } from '../../api/client'
import type { SetupStatus } from '../../api/types'

/** Whether the account still has to be created. */
export function useSetupStatus() {
  return useQuery({ queryKey: ['setup'], queryFn: () => api<SetupStatus>('/auth/setup') })
}
