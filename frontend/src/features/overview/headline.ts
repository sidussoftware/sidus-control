import type { Container, Server } from '../../api/types'
import { isNotRead } from './isNotRead'

/** The most important thing to know, as a translation key and its values. */
export function headline(servers: Server[], containers: Container[]) {
  const candidates: [string, Server[]][] = [
    ['unreachable', servers.filter((s) => s.status === 'UNREACHABLE' && !isNotRead(s))],
    ['notRead', servers.filter(isNotRead)],
    ['hostKey', servers.filter((s) => s.status === 'HOST_KEY_CHANGED')],
    ['docker', servers.filter((s) => s.status === 'OK' && s.dockerError)],
  ]
  const problems = containers.filter((c) => c.problem).length
  const pending = servers.filter((s) => s.status === 'PENDING')

  const found = candidates.find(([, affected]) => affected.length > 0)
  if (found) return result(...found)
  if (problems > 0) return { key: 'overview.headline.containers', values: { count: problems } }
  if (pending.length > 0) return result('pending', pending)
  return { key: `overview.headline.${servers.length ? 'ok' : 'empty'}`, values: {} }
}

function result(name: string, affected: Server[]) {
  return {
    key: `overview.headline.${name}`,
    values: { count: affected.length, name: affected[0].name },
  }
}
