import type { Server } from '../../api/types'

/** What is typed about a server: all texts, until they are sent. */
export interface IdentityValues {
  name: string
  address: string
  sshPort: string
}

export interface SettingsValues {
  docker: Server['docker']
  role: Server['role']
  dockerUser: string
  appsDir: string
}

export const NEW_IDENTITY: IdentityValues = { name: '', address: '', sshPort: '22' }

export const NEW_SETTINGS: SettingsValues = {
  docker: 'ROOT',
  role: 'APPS',
  dockerUser: '',
  appsDir: '/srv/apps',
}

export const settingsOf = (server: Server): SettingsValues => ({
  docker: server.docker,
  role: server.role,
  dockerUser: server.dockerUser ?? '',
  appsDir: server.appsDir ?? NEW_SETTINGS.appsDir,
})

/** Without Docker there is nothing to install apps with. */
export const roleOf = ({ docker, role }: SettingsValues) => (docker === 'NONE' ? 'READ_ONLY' : role)

/** For the API, which checks it all. A port that is not a number becomes null, as if it were missing. */
export const identityBody = ({ name, address, sshPort }: IdentityValues) => ({
  name: name.trim(),
  address: address.trim(),
  sshPort: /^\d{1,5}$/.test(sshPort.trim()) ? Number(sshPort) : null,
})

/** For the API: without the fields that are not shown. */
export function settingsBody(values: SettingsValues) {
  const role = roleOf(values)
  return {
    role,
    docker: values.docker,
    dockerUser: values.docker === 'ROOTLESS' ? values.dockerUser.trim() : undefined,
    appsDir: role === 'APPS' ? values.appsDir.trim() : undefined,
  }
}
