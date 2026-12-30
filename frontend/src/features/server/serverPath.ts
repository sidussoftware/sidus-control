import type { Server } from '../../api/types'

/** The page of a server, or the rest of the steps to add it. */
export const serverPath = ({ id, confirmed }: Server) =>
  confirmed ? `/servers/${id}` : `/servers/${id}/setup`
