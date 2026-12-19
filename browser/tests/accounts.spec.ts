import { test, expect, type Page, type BrowserContext } from '@playwright/test'
import { movie, library } from './fixture'

// Sign-in, sign-out and PIN flows against a routed fake server. Synthetic names and tokens only.
const origin = 'http://127.0.0.1:61998'
type Request = { path: string; token: string }

async function mock(target: Page | BrowserContext) {
  const requests: Request[] = []
  let tokens = 0
  const overrides = new Map<string, number>()
  await target.route(origin + '/**', async (route) => {
    const req = route.request()
    const path = new URL(req.url()).pathname
    const headers = {
      'Access-Control-Allow-Origin': '*',
      'Access-Control-Allow-Headers': '*',
      'Access-Control-Allow-Methods': 'GET,POST,OPTIONS,DELETE,PUT',
    }
    if (req.method() === 'OPTIONS') return route.fulfill({ status: 204, headers })
    const auth = req.headers()['authorization'] ?? ''
    requests.push({ path, token: /Token="([^"]*)"/.exec(auth)?.[1] ?? '' })
    const status = overrides.get(path)
    if (status) return route.fulfill({ status, headers })
    const body = req.postData() ? req.postDataJSON() : {}
    let json: unknown = { Items: [], TotalRecordCount: 0 }
    if (path.endsWith('/AuthenticateByName'))
      json = {
        AccessToken: 'synthetic-' + ++tokens,
        ServerId: 'synthetic-server',
        User: { Id: body.Username, Name: body.Username, Policy: { EnableContentDownloading: true } },
      }
    else if (path === '/UserViews') json = { Items: [library] }
    else if (path === '/Items/Latest') json = [movie]
    else if (path === '/Items' || path === '/UserItems/Resume') json = { Items: [movie], TotalRecordCount: 1 }
    else if (path.startsWith('/DisplayPreferences')) json = { CustomPrefs: {} }
    else if (path === '/Sessions' || path.endsWith('/LocalTrailers')) json = []
    else if (path === '/Sessions/Logout') return route.fulfill({ status: 204, headers })
    else if (path.includes('/Images/')) return route.fulfill({ status: 404, headers })
    return route.fulfill({ headers, json })
  })
  return {
    requests,
    logouts: () => requests.filter((r) => r.path === '/Sessions/Logout').map((r) => r.token),
    fail: (path: string, status: number) => overrides.set(path, status),
  }
}
async function login(page: Page, name = 'Alex') {
  if (!page.url().startsWith('http')) {
    await page.goto('/')
    await page.getByRole('button', { name: 'Continue', exact: true }).click()
  }
  await page.getByLabel('Jellyfin Server').fill(origin)
  await page.locator('[name=name]').fill(name)
  await page.getByRole('button', { name: 'Sign in', exact: true }).click()
}
const saved = (page: Page) => page.evaluate(() => JSON.parse(localStorage.getItem('chili.accounts') ?? '[]'))
async function setPin(page: Page, pin: string) {
  await page.locator('.who').click()
  await page.getByText('Local PIN', { exact: true }).click()
  await page.locator('input[name=pin]').fill(pin)
  await page.locator('input[name=repeat]').fill(pin)
  await page.getByRole('button', { name: 'Save PIN' }).click()
  await expect(page.getByRole('status')).toHaveText('Saved')
}

test('signing in again does not replace a PIN-protected account with a plain token', async ({ page }) => {
  const server = await mock(page)
  await login(page)
  await expect(page.locator('.who span')).toHaveText('Alex')
  await setPin(page, '2753')
  await page.getByRole('button', { name: 'Switch account' }).click()
  await login(page)
  await expect(page.getByRole('alert')).toContainText('saved with a PIN')
  const [entry] = await saved(page)
  expect(entry.token).toBe('')
  expect(entry.lock).toBeTruthy()
  // The refused sign-in's server session is ended again.
  await expect.poll(server.logouts).toEqual(['synthetic-2'])
  await page.locator('.saved button').click()
  await page.locator('input[name=pin]').fill('2753')
  await page.getByRole('button', { name: 'Unlock' }).click()
  await expect(page.locator('.who span')).toHaveText('Alex')
})

test('removing a saved account and the PIN needs a confirmation', async ({ page }) => {
  const server = await mock(page)
  await login(page)
  await setPin(page, '2753')
  // Blank fields no longer remove the PIN.
  await page.locator('input[name=pin]').fill('')
  await page.locator('input[name=repeat]').fill('')
  await page.getByRole('button', { name: 'Save PIN' }).click()
  expect((await saved(page))[0].lock).toBeTruthy()
  await page.getByRole('button', { name: 'Remove PIN…' }).click()
  await page.getByRole('button', { name: 'Keep PIN' }).click()
  expect((await saved(page))[0].lock).toBeTruthy()
  await page.getByRole('button', { name: 'Remove PIN…' }).click()
  await page.getByRole('button', { name: 'Remove PIN', exact: true }).click()
  await expect(page.getByRole('status')).toHaveText('PIN removed')
  expect((await saved(page))[0]).toMatchObject({ token: 'synthetic-1' })

  await page.getByRole('button', { name: 'Switch account' }).click()
  await page.getByRole('button', { name: 'Remove saved accounts…' }).click()
  await page.locator('.saved button').click()
  await page.getByRole('button', { name: 'Keep' }).click()
  expect(await saved(page)).toHaveLength(1)
  await page.locator('.saved button').click()
  await page.getByRole('button', { name: 'Remove', exact: true }).click()
  await expect(page.locator('.saved')).toHaveCount(0)
  expect(await saved(page)).toEqual([])
  await expect.poll(server.logouts).toEqual(['synthetic-1'])
})

test('a sign-out in another tab returns this tab to the picker without bringing the account back', async ({
  context,
}) => {
  const server = await mock(context)
  const first = await context.newPage()
  await login(first)
  await expect(first.locator('.who span')).toHaveText('Alex')
  const second = await context.newPage()
  await second.goto('/')
  await expect(second.locator('.who span')).toHaveText('Alex')
  second.on('dialog', (dialog) => void dialog.accept())
  await second.locator('.who').click()
  await second.getByRole('button', { name: 'Sign out' }).click()
  await expect(first.getByLabel('Jellyfin Server')).toBeVisible()
  await expect(first.getByRole('alert')).toHaveCount(0)
  await expect(first.locator('.saved')).toHaveCount(0)
  expect(await saved(first)).toEqual([])
  await expect.poll(server.logouts).toEqual(['synthetic-1'])
})

test('a 401 from a disabled Quick Connect approval keeps the session', async ({ page }) => {
  const server = await mock(page)
  await login(page)
  server.fail('/QuickConnect/Authorize', 401)
  await page.locator('.who').click()
  await page.getByText('Quick Connect', { exact: true }).click()
  await page.getByRole('textbox', { name: 'Code' }).fill('123456')
  await page.getByRole('button', { name: 'Approve device' }).click()
  await expect(page.getByRole('status')).toHaveText('Quick Connect is disabled on the server')
  await expect(page.locator('.who span')).toHaveText('Alex')
  expect(await saved(page)).toHaveLength(1)
})

test('damaged saved accounts are set aside, not overwritten', async ({ page }) => {
  await mock(page)
  await page.addInitScript(() => {
    if (!sessionStorage.getItem('seeded')) {
      sessionStorage.setItem('seeded', '1')
      localStorage.setItem('chili.accounts', '{"damaged"')
      localStorage.setItem('chili.active', 'x')
    }
  })
  await page.goto('/')
  await expect(page.getByRole('note')).toContainText('set aside')
  await login(page)
  await expect(page.locator('.who span')).toHaveText('Alex')
  expect(await page.evaluate(() => localStorage.getItem('chili.accounts.damaged'))).toBe('{"damaged"')
})

test('a sign-in that cannot be saved changes nothing and ends its server session', async ({ page }) => {
  const server = await mock(page)
  await page.addInitScript(() => {
    const set = Storage.prototype.setItem
    Storage.prototype.setItem = function (key: string, value: string) {
      if (key === 'chili.accounts') throw new DOMException('full', 'QuotaExceededError')
      return set.call(this, key, value)
    }
  })
  await login(page)
  await expect(page.getByRole('alert')).toContainText('Could not save in this browser')
  expect(await saved(page)).toEqual([])
  await expect.poll(server.logouts).toEqual(['synthetic-1'])
})
