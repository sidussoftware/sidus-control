import { expect, it } from 'vitest'
import type { Container, Server } from '../../api/types'
import i18n from '../../i18n'
import { aContainer, aServer } from '../../testing'
import { headline } from './headline'

const down = aServer({ status: 'UNREACHABLE', lastError: 'UNREACHABLE' })
const notRead = aServer({ status: 'UNREACHABLE' })
const changed = aServer({ status: 'HOST_KEY_CHANGED' })
const noDocker = aServer({ dockerError: 'DOCKER_UNREACHABLE' })
const pending = aServer({ name: 'new-01', status: 'PENDING' })
const problem = aContainer({ status: 'UNHEALTHY', problem: true })
const unknown = aContainer({ status: 'UNKNOWN' })

it.each<[Server[], Container[], string, string]>([
  [[down], [], 'apps-01 non risponde', 'apps-01 is not answering'],
  [[down, down], [], '2 server non rispondono', '2 servers are not answering'],
  // It may be the panel that does not read.
  [[notRead], [unknown], 'Nessuna lettura recente di apps-01', 'No recent reading of apps-01'],
  [[notRead, notRead], [], 'Nessuna lettura recente di 2 server', 'No recent reading of 2 servers'],
  [[changed], [], "L'identità di apps-01 è cambiata", 'The identity of apps-01 has changed'],
  [
    [changed, changed],
    [],
    "L'identità di 2 server è cambiata",
    'The identity of 2 servers has changed',
  ],
  [[noDocker], [], 'Docker non risponde su apps-01', 'Docker is not answering on apps-01'],
  [
    [noDocker, noDocker],
    [],
    'Docker non risponde su 2 server',
    'Docker is not answering on 2 servers',
  ],
  [[aServer()], [problem], 'Un container da controllare', 'One container to check'],
  [
    [aServer()],
    [problem, aContainer(), problem, problem],
    '3 container da controllare',
    '3 containers to check',
  ],
  [[aServer()], [aContainer(), unknown], 'Tutto in ordine', 'Everything is fine'],
  // Not read yet: neither a problem, nor all fine.
  [[aServer(), pending], [], 'new-01 non è ancora stato letto', 'new-01 has not been read yet'],
  [
    [pending, pending],
    [],
    '2 server non sono ancora stati letti',
    '2 servers have not been read yet',
  ],
  [[], [], 'Aggiungi il tuo primo server', 'Add your first server'],
  // The first of the list wins.
  [
    [pending, noDocker, changed, notRead, down],
    [problem],
    'apps-01 non risponde',
    'apps-01 is not answering',
  ],
  [
    [pending, noDocker, changed, notRead],
    [problem],
    'Nessuna lettura recente di apps-01',
    'No recent reading of apps-01',
  ],
  [
    [pending, noDocker, changed],
    [problem],
    "L'identità di apps-01 è cambiata",
    'The identity of apps-01 has changed',
  ],
  [
    [pending, noDocker],
    [problem],
    'Docker non risponde su apps-01',
    'Docker is not answering on apps-01',
  ],
  [[pending], [problem], 'Un container da controllare', 'One container to check'],
  // The last status of a server that is down hides an old Docker error.
  [
    [{ ...down, dockerError: 'DOCKER_UNREACHABLE' }],
    [unknown],
    'apps-01 non risponde',
    'apps-01 is not answering',
  ],
])('sums up the servers and the containers (%#)', (servers, containers, italian, english) => {
  const { key, values } = headline(servers, containers)

  expect(i18n.t(key, { ...values, lng: 'it' })).toBe(italian)
  expect(i18n.t(key, { ...values, lng: 'en' })).toBe(english)
})
