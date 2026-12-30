import type { Server } from '../../api/types'

/** The last reading is old, and none since then says that the server is to blame. */
export const isNotRead = ({ status, lastError }: Server) => status === 'UNREACHABLE' && !lastError
