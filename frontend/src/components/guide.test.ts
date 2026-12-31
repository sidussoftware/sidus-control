import { expect, it } from 'vitest'
import { guideUrl } from './guide'

// Not a plain import: when only pom.xml changes, Vitest's cache makes Vite refuse it. Files with a glob are not cached.
const [pom] = Object.values(
  import.meta.glob<string>('../../../backend/pom.xml', {
    query: '?raw',
    import: 'default',
    eager: true,
  }),
)

it('links to the guide of the version in use', () => {
  const docs = (ref: string) =>
    `https://github.com/sidussoftware/sidus-control/blob/${ref}/docs/add-server.md`

  expect(guideUrl('add-server', '1.2.0')).toBe(docs('v1.2.0'))
  expect(guideUrl('add-server', '1.3.0-SNAPSHOT')).toBe(docs('main')) // it has no tag yet
})

it('takes the version from the one of the backend', () => {
  expect(pom).toContain(`<version>${__VERSION__}</version>\n\t<name>sidus-control</name>`)
})
