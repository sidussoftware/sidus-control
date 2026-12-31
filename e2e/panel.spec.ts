import { execFileSync } from 'node:child_process'
import { createHmac, randomBytes } from 'node:crypto'
import { setTimeout } from 'node:timers/promises'
import { expect as playwrightExpect, test, type Page } from '@playwright/test'

// run.sh starts everything this needs. The panel reads the servers once a minute, the page asks the panel
// every 30 seconds: the limits below come from there.
const expect = playwrightExpect.configure({ timeout: 35_000 }) // until the page has asked once more
const RED = 'rgb(168, 31, 32)' // --problem in styles.css
const CONFIG_LINE = /^sidus1 /

test.use({ baseURL: process.env.APP_URL, locale: 'en-US', actionTimeout: 15_000 })
test.setTimeout(12 * 60_000)

const browserErrors: string[] = []
test.beforeEach(({ page }) => {
  page.on('pageerror', (error) => browserErrors.push(String(error)))
  page.on('console', (message) => {
    // The browser's own line for a call without a session: that is how the page learns that it needs a login.
    const isLoggedOut = /^Failed to load resource: .* status of 401/.test(message.text())
    if (message.type() === 'error' && !isLoggedOut) browserErrors.push(message.text())
  })
})
test.afterEach(async ({ page }, { status }) => {
  if (status !== 'passed' || browserErrors.length > 0) {
    // Not Playwright's own screenshot, which would show the secrets of the first access and the configuration line.
    const secrets = [page.getByLabel('Setup code'), page.getByRole('code'), page.getByRole('img')]
    const mask = [...secrets, page.getByText(CONFIG_LINE)]
    await page.screenshot({ path: 'results/page.png', fullPage: true, mask })
  }
  expect(browserErrors).toEqual([])
})

test('from the first access to a server that stops answering', async ({ page, context }) => {
  const account = { username: 'owner', password: randomBytes(12).toString('hex') }
  let secret = ''

  await test.step('first access', async () => {
    await page.goto('/')
    await page.getByLabel('Setup code').fill(process.env.SETUP_CODE!)
    await page.getByRole('button', { name: 'Continue' }).click()
    await page.getByLabel('Username').fill(account.username)
    await page.getByLabel('Password', { exact: true }).fill(account.password)
    await page.getByRole('button', { name: 'Continue' }).click()
    await expect(page.getByRole('img', { name: 'QR code' })).toBeVisible()
    secret = (await page.getByRole('code').textContent())!
    await page.getByLabel('6-digit code').fill(await nextCode(secret))
    await page.getByRole('button', { name: 'Create account' }).click()
    await expect(page.getByRole('heading', { name: 'Add your first server' })).toBeVisible()
  })

  await test.step('add a server', async () => {
    await page.getByRole('link', { name: 'Add server' }).click()
    await page.getByLabel('Name', { exact: true }).fill('shop-server')
    await page.getByLabel('Address or host name').fill('server')
    await page.getByRole('button', { name: 'Continue' }).click()

    await context.grantPermissions(['clipboard-read', 'clipboard-write'])
    await page.getByRole('button', { name: 'Copy the line' }).click()
    await expect(page.getByText('Line copied.')).toBeVisible()
    const line = await page.evaluate(() => navigator.clipboard.readText())
    // With true and false, here and below: a failure must not print the line, nor the key in it.
    const shown = await page.getByText(CONFIG_LINE).textContent()
    expect(shown === line, 'the copied line is the one on the page').toBe(true)

    const output = run('server', ['bash', '/sidus-setup.sh', '--yes'], line + '\n')
    const fingerprint = output.match(/^Host fingerprint: (SHA256:\S+)$/m)?.[1]
    expect(fingerprint !== undefined, 'the installer prints the fingerprint').toBe(true)
    await page.getByRole('button', { name: 'Check the connection' }).click()
    await expect(page.getByText(/^SHA256:/)).toHaveText(fingerprint!, { timeout: 40_000 })
    await page.getByRole('button', { name: 'The fingerprints match, add it' }).click()
    await expect(page.getByRole('heading', { name: 'shop-server' })).toBeVisible()
    await page.getByRole('link', { name: 'Back to the overview' }).click()
  })

  await test.step('values in the overview', async () => {
    // The use of the CPU is the difference between two readings.
    await expect(page.getByText(cpuText())).toBeVisible({ timeout: 150_000 })
    await expect(page.getByRole('heading', { name: 'Everything is fine' })).toBeVisible()
    await expect(page.getByText('Healthy containers: 2 of 2')).toBeVisible()
    await expect(containerRow(page, 'web').getByText(/^Running for /)).toBeVisible()
  })

  await test.step('a stopped container turns red', async () => {
    run('docker', ['docker', 'stop', '-t', '1', 'shop-web-1'])
    const state = containerRow(page, 'web').getByText(/^Stopped for /)
    await expect(state).toBeVisible({ timeout: 130_000 })
    await expect(state).toHaveCSS('color', RED)
  })

  await test.step('the same overview on a computer and on a phone', async () => {
    await expectOverview(page)
    await expect(page.getByRole('columnheader')).toHaveText(COLUMNS)
    await page.setViewportSize({ width: 360, height: 740 })
    await expectOverview(page)
    // There each value has the name of its column next to it.
    for (const column of COLUMNS.slice(1)) {
      const cell = containerRow(page, 'web').getByRole('cell', {
        name: new RegExp(`^${column} `),
      })
      await expect(cell).toBeVisible()
    }
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(360)
    await page.setViewportSize({ width: 1280, height: 720 })
  })

  await test.step('a server that cannot be reached', async () => {
    run('server', ['systemctl', 'stop', 'ssh.socket', 'ssh.service'])
    // Two failed readings (up to 120 s), then the page has to ask (up to 30 s); the rest is for a slow machine.
    const title = page.getByRole('heading', { name: 'shop-server is not answering' })
    await expect(title).toBeVisible({ timeout: 200_000 })
    const status = page.getByText(/^Not answering for /)
    await expect(status).toHaveCSS('color', RED)
    await expect(page.getByText('Unknown, the server cannot be reached')).toHaveCount(2)
  })

  await test.step('log out and log in again', async () => {
    await page.getByRole('button', { name: 'Log out' }).click()
    await expect(page.getByRole('heading', { name: 'Log in' })).toBeVisible()
    await page.goto('/')
    await page.getByLabel('Username').fill(account.username)
    await page.getByLabel('Password', { exact: true }).fill(account.password)
    await page.getByRole('button', { name: 'Continue' }).click()
    await page.getByLabel('6-digit code').fill(await nextCode(secret))
    await page.getByRole('button', { name: 'Log in' }).click()
    await expect(page.getByRole('heading', { name: 'shop-server is not answering' })).toBeVisible()
  })
})

const COLUMNS = ['App', 'Server', 'Container', 'Version', 'Status', 'CPU', 'Memory']

/** @param service of the Compose project "shop" */
const containerRow = (page: Page, service: string) =>
  page.getByRole('row').filter({ has: page.getByText(service, { exact: true }) })

/** All that the overview says while one of the two containers is stopped. */
async function expectOverview(page: Page) {
  await expect(page.getByRole('heading', { name: 'One container to check' })).toBeVisible()
  const card = page.locator('section', { has: page.getByRole('link', { name: 'shop-server' }) })
  for (const text of [
    'Reachable',
    cpuText(),
    /^Network: \d.* in, \d.* out$/,
    /^Up for \d/,
    'Healthy containers: 1 of 2',
  ]) {
    await expect(card.getByText(text, { exact: true })).toBeVisible()
  }
  for (const name of ['CPU', 'RAM', 'Disk'])
    await expect(card.getByText(name, { exact: true })).toBeVisible()
  await expect(card.getByText(/^\d+% [\d.,]+ of [\d.,]+ [GT]B$/)).toHaveCount(2) // RAM and disk
  const ram = Number(run('server', ['awk', '/^MemTotal:/ {print $2}', '/proc/meminfo'])) / 1024 ** 2
  await expect(card.getByText(`of ${Number(ram.toFixed(ram < 10 ? 1 : 0))} GB`)).toBeVisible()

  const web = ['shop-server', 'web', 'alpine:3.22', /^Stopped for \d/, '–', '–']
  const db = ['shop-server', 'db', 'alpine:3.22', /^Running for \d/, /^\d+%$/, /^\d.* .?B$/]
  for (const [name, values] of [
    ['web', web],
    ['db', db],
  ] as const) {
    const row = containerRow(page, name)
    await expect(row.getByRole('rowheader', { name: 'shop' })).toBeVisible()
    await expect(row.getByRole('cell')).toHaveText([...values])
    for (const cell of await row.getByRole('cell').all()) await expect(cell).toBeVisible()
  }
}

/** The use of the CPU, with the number of cores that the server itself gives. */
const cpuText = () => new RegExp(`^\\d+% of ${run('server', ['nproc']).trim()} cores?$`)

/** Runs a command in one of the containers of compose.yaml. */
function run(service: 'server' | 'docker', command: string[], input = '') {
  const args = ['compose', 'exec', '-T', service, ...command]
  return execFileSync('docker', args, { encoding: 'utf8', input, timeout: 60_000 })
}

let usedStep = 0

/** What the authenticator app shows (RFC 6238). The panel accepts each code once, so it can wait for the next one. */
async function nextCode(secret: string) {
  await setTimeout(Math.max(0, (usedStep + 1) * 30_000 - Date.now()))
  usedStep = Math.floor(Date.now() / 30_000)
  const bits = [...secret].map((c) =>
    'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567'.indexOf(c).toString(2).padStart(5, '0'),
  )
  const key = Buffer.from(
    bits
      .join('')
      .match(/.{8}/g)!
      .map((byte) => parseInt(byte, 2)),
  )
  const time = Buffer.alloc(8)
  time.writeBigUInt64BE(BigInt(usedStep))
  const hash = createHmac('sha1', key).update(time).digest()
  const number = hash.readUInt32BE(hash[19] & 15) & 0x7fffffff
  return String(number % 1_000_000).padStart(6, '0')
}
