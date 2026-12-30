/** @param version the one of backend/pom.xml; a -SNAPSHOT is not released, so it has no tag */
export function guideUrl(page: 'add-server' | 'install', version: string) {
  const ref = version.endsWith('-SNAPSHOT') ? 'main' : `v${version}`
  return `https://github.com/sidussoftware/sidus-control/blob/${ref}/docs/${page}.md`
}
