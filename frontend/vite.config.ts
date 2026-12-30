import { readFileSync } from 'node:fs'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

const pom = readFileSync(new URL('../backend/pom.xml', import.meta.url), 'utf8')
const version = pom.match(
  /<artifactId>sidus-control<\/artifactId>\s*<version>(.+?)<\/version>/,
)?.[1]
if (!version) throw new Error('No version in backend/pom.xml')

export default defineConfig({
  plugins: [react()],
  define: { __VERSION__: JSON.stringify(version) },
  server: {
    proxy: { '/api': 'http://localhost:8080' }, // same origin in development, as in production
  },
  test: { environment: 'jsdom' },
})
