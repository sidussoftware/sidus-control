import type { Language } from '../i18n'

/** The bodies of the API, as the backend sends them. */

export interface Me {
  username: string
  language: Language
}

export interface SetupStatus {
  required: boolean
}

export interface NewSecret {
  secret: string
  otpauthUri: string
}

export type ServerStatus = 'PENDING' | 'OK' | 'UNREACHABLE' | 'HOST_KEY_CHANGED'

/** Unless the status is OK, the values are those of `lastContactAt`. */
export interface Server {
  id: string
  name: string
  address: string
  sshPort: number
  /** Whether its host key has been confirmed: until then it is PENDING, and never read. */
  confirmed: boolean
  status: ServerStatus
  statusSince: string
  lastContactAt: string | null
  /** Codes, like those of ApiError. UNREACHABLE without one: there are just no recent readings. */
  lastError: string | null
  dockerError: string | null
  scriptOutdated: boolean
  role: 'APPS' | 'READ_ONLY'
  docker: 'ROOT' | 'ROOTLESS' | 'NONE'
  dockerUser: string | null
  appsDir: string | null
  cores: number | null
  uptimeSeconds: number | null
  current: {
    cpuPercent: number | null
    memoryUsed: number
    memoryTotal: number
    diskUsed: number
    diskTotal: number
    rxBytesPerSecond: number | null
    txBytesPerSecond: number | null
  } | null
  containersTotal: number
  containersOk: number
}

export type ContainerStatus =
  'OK' | 'STARTING' | 'FINISHED' | 'PAUSED' | 'UNHEALTHY' | 'STOPPED' | 'RESTARTING' | 'UNKNOWN'

export interface Container {
  id: string
  serverId: string
  serverName: string
  app: string
  container: string
  image: string
  version: string | null
  status: ContainerStatus
  /** Whether it is to be checked. */
  problem: boolean
  statusSince: string
  startedAt: string | null
  cpuPercent: number | null
  memoryBytes: number | null
}

/** CPU, memory and disk are percentages, the network is in bytes per second; null is a gap. */
export type MetricPoint = { at: string } & Record<
  `${'cpu' | 'memory' | 'disk' | 'rx' | 'tx'}${'Avg' | 'Max'}`,
  number | null
>

export interface MetricHistory {
  points: MetricPoint[]
}

export type ActivityType =
  | 'LOGIN_OK'
  | 'LOGIN_FAILED'
  | 'LOGIN_BLOCKED'
  | 'ACCOUNT_CREATED'
  | 'SERVER_ADDED'
  | 'SERVER_CHANGED'
  | 'SERVER_REMOVED'
  | 'HOST_KEY_CONFIRMED'

export interface Activity {
  at: string
  type: ActivityType
  /** The name of the server, for those about one. */
  detail: string | null
  ip: string | null
}

export interface ActivityPage {
  content: Activity[]
  /** `number` starts from 0. */
  page: { number: number; totalPages: number }
}
