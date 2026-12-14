import { test, expect, type Page } from '@playwright/test'
import { createServer } from 'node:http'
import { readFileSync, readdirSync } from 'node:fs'
import { once } from 'node:events'
import { clip, movie, source, library } from './fixture'
const origin = 'http://127.0.0.1:61997'
const desktopSurface = { x: 720, y: 450 }
async function mock(page: Page, episodes = false, audio?: string[][]) {
  const series = Array.from({ length: 3 }, (_, i) => ({
    ...movie,
    Id: 's' + i,
    Name: 'Chapter ' + (i + 1),
    SeriesId: 'show',
    SeriesName: 'Rivers',
    Type: 'Episode',
    IndexNumber: i + 1,
  }))
  const resume = episodes ? series[0] : movie
  const reports: { path: string; position: number; audio?: number }[] = []
  let position = 7e7
  let prefs = {}
  await page.routeWebSocket('ws://127.0.0.1:61997/**', () => {})
  await page.route(origin + '/**', async (route) => {
    const req = route.request(),
      path = new URL(req.url()).pathname
    const headers = {
      'Access-Control-Allow-Origin': '*',
      'Access-Control-Allow-Headers': '*',
      'Access-Control-Allow-Methods': 'GET,POST,OPTIONS,DELETE,PUT',
    }
    if (req.method() === 'OPTIONS') return route.fulfill({ status: 204, headers })
    const body = req.postData() ? req.postDataJSON() : {}
    let json: unknown = { Items: [], TotalRecordCount: 0 }
    if (path.endsWith('/AuthenticateByName'))
      json = {
        AccessToken: 'fixture',
        ServerId: 'fixture',
        User: { Id: body.Username, Name: body.Username, Policy: { EnableContentDownloading: true } },
      }
    else if (path === '/UserViews') json = { Items: [library] }
    else if (path === '/Items/Latest') json = [movie]
    else if (path === '/Items' || path === '/UserItems/Resume')
      json = {
        Items: [{ ...resume, UserData: { ...movie.UserData, PlaybackPositionTicks: position } }],
        TotalRecordCount: 1,
      }
    else if (path === '/Items/m1') json = { ...movie, MediaSources: [source] }
    else if (path === '/Items/lib') json = library
    else if (path === '/Shows/show/Episodes') json = { Items: series }
    else if (path.endsWith('/PlaybackInfo')) {
      const languages =
        audio?.[series.findIndex((episode) => path === '/Items/' + episode.Id + '/PlaybackInfo')]
      const media = languages
        ? {
            ...source,
            DefaultAudioStreamIndex: 1,
            MediaStreams: [
              source.MediaStreams[0],
              ...languages.map((Language, i) => ({
                ...source.MediaStreams[1],
                Index: i + 1,
                Language,
              })),
            ],
            TranscodingUrl:
              body.AudioStreamIndex > 1 && !body.EnableDirectPlay ? '/Videos/converted/stream' : undefined,
          }
        : source
      json = { MediaSources: [media], PlaySessionId: 'ps' }
    } else if (path === '/UserItems/m1/UserData') {
      if (body.PlaybackPositionTicks != null) position = body.PlaybackPositionTicks
      json = { Key: '1', PlaybackPositionTicks: position }
    } else if (path.startsWith('/Sessions/Playing')) {
      reports.push({ path, position: body.PositionTicks, audio: body.AudioStreamIndex })
      position = body.PositionTicks
    } else if (path.startsWith('/DisplayPreferences')) {
      if (body.CustomPrefs) prefs = body.CustomPrefs
      json = { CustomPrefs: prefs }
    } else if (path === '/Sessions' || path.endsWith('/LocalTrailers')) json = []
    else if (path.includes('/Images/'))
      return route.fulfill({
        headers,
        contentType: 'image/svg+xml',
        body: '<svg xmlns="http://www.w3.org/2000/svg" width="600" height="400"><rect width="600" height="400" fill="#125772"/></svg>',
      })
    else if (path.endsWith('/stream') || path.endsWith('/Download')) {
      const start = Number(req.headers().range?.match(/bytes=(\d+)/)?.[1] ?? 0)
      return route.fulfill({
        headers: {
          ...headers,
          'Accept-Ranges': 'bytes',
          ...(start
            ? { 'Content-Range': 'bytes ' + start + '-' + (clip.length - 1) + '/' + clip.length }
            : {}),
        },
        contentType: 'video/mp4',
        status: start ? 206 : 200,
        body: clip.subarray(start),
      })
    }
    return route.fulfill({ headers, json })
  })
  return { reports, position: () => position, theme: () => prefs }
}
async function login(page: Page, name = 'Alex', title = 'River') {
  await page.goto('/')
  await page.getByLabel('Jellyfin Server').fill(origin)
  await page.locator('[name=name]').fill(name)
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(page.locator('.feature h1')).toHaveText(title)
}
test('home, playback, progress and keyboard navigation', async ({ page }) => {
  const app = await mock(page)
  await login(page)
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  await page.locator('.feature .primary').click()
  const media = page.locator('video')
  await expect.poll(() => media.evaluate((v: HTMLVideoElement) => v.currentTime)).toBeGreaterThan(7.2)
  await page.keyboard.press('ArrowRight')
  await expect.poll(() => app.position()).toBeGreaterThan(16e7)
  await page.keyboard.press('Escape')
  await expect.poll(() => app.reports.at(-1)?.path).toBe('/Sessions/Playing/Stopped')
  expect(app.reports[0].path).toBe('/Sessions/Playing')
  await expect(media).toHaveCount(0)
  await page.keyboard.press('/')
  await expect(page.locator('main input').first()).toBeVisible()
})
test('a mouse click on the video pauses with hidden controls and resumes', async ({ page }, testInfo) => {
  test.skip(testInfo.project.name !== 'desktop', 'Mouse playback controls')
  await mock(page)
  await login(page)
  await page.locator('.feature .primary').click()
  const media = page.locator('video')
  const player = page.locator('.player')
  const { x, y } = desktopSurface
  await expect.poll(() => media.evaluate((v: HTMLVideoElement) => v.currentTime)).toBeGreaterThan(7.2)
  await page.mouse.move(x, y)
  await expect(player).toHaveAttribute('data-controls', 'false')
  await page.mouse.click(x, y)
  await expect(media).toHaveJSProperty('paused', true)
  const pausedAt = await media.evaluate((v: HTMLVideoElement) => v.currentTime)
  await page.mouse.click(x, y)
  await expect
    .poll(() => media.evaluate((v: HTMLVideoElement) => v.currentTime))
    .toBeGreaterThan(pausedAt + 0.1)
})
test('mouse double-click changes fullscreen without changing playback, and dismisses an open menu', async ({
  page,
}, testInfo) => {
  test.skip(testInfo.project.name !== 'desktop', 'Mouse playback controls')
  await page.clock.install()
  await mock(page)
  await login(page)
  await page.locator('.feature .primary').click()
  const media = page.locator('video')
  await expect.poll(() => media.evaluate((v: HTMLVideoElement) => v.currentTime)).toBeGreaterThan(7.2)
  const playbackEvents = await media.evaluateHandle((v) => {
    const events: string[] = []
    v.addEventListener('play', () => events.push('play'))
    v.addEventListener('pause', () => events.push('pause'))
    return events
  })
  const fullscreen = () =>
    page.evaluate(() => document.fullscreenElement?.classList.contains('player') ?? false)
  const { x, y } = desktopSurface
  const options = page.getByRole('button', { name: 'Playback options', exact: true })
  await options.click()
  await page.mouse.click(x, y)
  await expect(options).toHaveAttribute('aria-expanded', 'false')
  await page.clock.fastForward(600)
  await options.click()
  await page.mouse.dblclick(x, y)
  await expect(options).toHaveAttribute('aria-expanded', 'false')
  await page.clock.fastForward(600)
  expect(await fullscreen()).toBe(false)

  await page.mouse.dblclick(x, y, { delay: 150 })
  await expect.poll(fullscreen).toBe(true)
  await page.clock.fastForward(600)
  await page.mouse.dblclick(x, y)
  await expect.poll(fullscreen).toBe(false)
  await page.clock.fastForward(600)
  expect(await playbackEvents.jsonValue()).toEqual([])

  await page.keyboard.press('k')
  await expect(media).toHaveJSProperty('paused', true)
  // The second press starts in time, even if the user holds the button past the deadline.
  await page.mouse.click(x, y)
  await page.mouse.down({ clickCount: 2 })
  await page.clock.fastForward(600)
  await page.mouse.up({ clickCount: 2 })
  await expect.poll(fullscreen).toBe(true)
  await page.clock.fastForward(600)
  await page.mouse.dblclick(x, y)
  await expect.poll(fullscreen).toBe(false)
  await page.clock.fastForward(600)
  await expect(media).toHaveJSProperty('paused', true)
  expect(await playbackEvents.jsonValue()).toEqual(['pause'])
})
test('later controls, seeking and keyboard input discard a pending video click', async ({
  page,
}, testInfo) => {
  test.skip(testInfo.project.name !== 'desktop', 'Mouse playback controls')
  await page.clock.install()
  await mock(page)
  await login(page)
  await page.locator('.feature .primary').click()
  const media = page.locator('video')
  const { x, y } = desktopSurface
  await expect.poll(() => media.evaluate((v: HTMLVideoElement) => v.currentTime)).toBeGreaterThan(7.2)

  await page.mouse.click(x, y)
  await page.getByRole('slider', { name: 'Volume', exact: true }).click({ position: { x: 4, y: 8 } })
  await page.clock.fastForward(600)
  await expect.poll(() => media.evaluate((v: HTMLVideoElement) => v.volume)).toBeLessThan(0.1)
  await expect(media).toHaveJSProperty('paused', false)

  await page.mouse.click(x, y)
  await page.getByRole('slider', { name: 'Playback position' }).click()
  await page.clock.fastForward(600)
  await expect.poll(() => media.evaluate((v: HTMLVideoElement) => v.currentTime)).toBeGreaterThan(25)
  await expect(media).toHaveJSProperty('paused', false)

  await page.mouse.click(x, y)
  await page.keyboard.press('k')
  await expect(media).toHaveJSProperty('paused', true)
  await page.clock.fastForward(600)
  await expect(media).toHaveJSProperty('paused', true)
  await page.getByRole('button', { name: 'Play', exact: true }).click()
  await expect(media).toHaveJSProperty('paused', false)

  await page.mouse.click(x, y)
  await page.mouse.click(x, y, { button: 'right' })
  await page.clock.fastForward(600)
  await expect(media).toHaveJSProperty('paused', false)
})
test('pending video clicks do not carry across episodes or a closed player', async ({ page }, testInfo) => {
  test.skip(testInfo.project.name !== 'desktop', 'Mouse playback controls')
  await page.clock.install()
  const app = await mock(page, true)
  await login(page, 'Alex', 'Rivers')
  const resume = page.locator('.feature .primary')
  const media = page.locator('video')
  const starts = () => app.reports.filter((r) => r.path === '/Sessions/Playing').length
  const { x, y } = desktopSurface
  await resume.click()
  await expect.poll(starts).toBe(1)
  await page.mouse.click(x, y)
  await page.getByRole('button', { name: 'Next in queue', exact: true }).click()
  await expect.poll(starts).toBe(2)
  await page.clock.fastForward(600)
  await expect(media).toHaveJSProperty('paused', false)

  await page.mouse.click(x, y)
  await page.goBack()
  await expect(media).toHaveCount(0)
  await resume.click()
  await expect.poll(starts).toBe(3)
  await page.clock.fastForward(600)
  await expect(media).toHaveJSProperty('paused', false)
})
test('touch shows the controls and double-taps seek without toggling playback or fullscreen', async ({
  page,
}, testInfo) => {
  test.skip(testInfo.project.name !== 'touch', 'Touch playback controls')
  await mock(page)
  await login(page)
  await page.locator('.feature .primary').tap()
  const media = page.locator('video')
  const player = page.locator('.player')
  const surface = page.locator('.player-touch')
  await expect.poll(() => media.evaluate((v: HTMLVideoElement) => v.currentTime)).toBeGreaterThan(7.2)
  await expect(player).toHaveAttribute('data-controls', 'false')
  await surface.tap()
  await expect(player).toHaveAttribute('data-controls', 'true')

  const bounds = (await surface.boundingBox())!
  const y = bounds.y + bounds.height / 2
  const left = bounds.x + bounds.width * 0.2
  const right = bounds.x + bounds.width * 0.8
  const currentTime = () => media.evaluate((v: HTMLVideoElement) => v.currentTime)
  const start = await currentTime()
  await page.touchscreen.tap(right, y)
  await page.touchscreen.tap(right, y)
  await expect.poll(currentTime).toBeGreaterThan(start + 9)
  await page.touchscreen.tap(left, y)
  await page.touchscreen.tap(left, y)
  await expect.poll(currentTime).toBeLessThan(start + 3)
  await expect(media).toHaveJSProperty('paused', false)
  expect(await page.evaluate(() => !!document.fullscreenElement)).toBe(false)

  await page.mouse.click(bounds.x + bounds.width / 2, y)
  await expect(media).toHaveJSProperty('paused', true)
})
test('account theme, language and switching', async ({ page }) => {
  const app = await mock(page)
  await login(page)
  await page.getByRole('button', { name: 'Account', exact: true }).click()
  await page.getByRole('button', { name: 'Purple' }).click()
  await expect.poll(app.theme).toMatchObject({ theme: 'PURPLE' })
  await page.getByRole('combobox', { name: 'Language', exact: true }).selectOption('de')
  await page.getByRole('button', { name: 'Konto wechseln' }).click()
  await page.locator('[name=name]').fill('Kim')
  await page.getByRole('button', { name: 'Anmelden', exact: true }).click()
  await expect(page.locator('.who span')).toHaveText('Kim')
  await page.getByRole('button', { name: 'Konto', exact: true }).click()
  await page.getByRole('button', { name: 'Konto wechseln' }).click()
  await page.getByRole('button', { name: /Alex/ }).click()
  await expect(page.locator('.who span')).toHaveText('Alex')
})
test('download, restart without network and replay unsent progress', async ({ page, context }) => {
  const app = await mock(page)
  await login(page)
  await page.evaluate(async () => {
    await navigator.serviceWorker.ready
  })
  await page.getByRole('button', { name: 'Details', exact: true }).click()
  await page.getByRole('button', { name: 'Download', exact: true }).click()
  await page.getByRole('button', { name: 'Original', exact: true }).click()
  await expect(page.getByRole('status')).toHaveText('Saved offline')
  await context.setOffline(true)
  await page.reload()
  await expect(page.locator('h1')).toHaveText('Downloads')
  await page.locator('main .primary').click()
  const media = page.locator('video')
  await expect.poll(() => media.evaluate((v: HTMLVideoElement) => v.currentTime)).toBeGreaterThan(7.1)
  await media.evaluate((v: HTMLVideoElement) => (v.currentTime = 20))
  await expect.poll(() => media.evaluate((v: HTMLVideoElement) => v.currentTime)).toBeGreaterThan(20.1)
  await page.keyboard.press('Escape')
  await expect(page.getByText('Pending playback updates · 1')).toBeVisible()
  expect(app.position()).toEqual(7e7)
  await context.setOffline(false)
  await expect.poll(() => app.position()).toBeGreaterThan(20e7)
  await expect(page.getByText('Pending playback updates · 0')).toBeVisible()
})
test('the chosen series language survives a missing dub, reordered tracks and a reload', async ({ page }) => {
  const app = await mock(page, true, [['jpn', 'eng'], ['jpn'], ['jpn', 'deu', 'en-US']])
  const starts = () => app.reports.filter((r) => r.path === '/Sessions/Playing').map((r) => r.audio)
  await login(page, 'Alex', 'Rivers')
  const resume = page.locator('.feature .primary')
  await resume.click()
  await page.getByRole('button', { name: 'Audio tracks · Japanese' }).click()
  await page.getByRole('button', { name: 'English', exact: true }).click()
  await expect.poll(starts).toEqual([1, 2])
  const next = page.getByRole('button', { name: 'Next in queue', exact: true })
  await next.click()
  await expect.poll(starts).toEqual([1, 2, 1])
  await next.click()
  await expect.poll(starts).toEqual([1, 2, 1, 3])
  await expect(page.getByRole('button', { name: 'Audio tracks · English' })).toBeVisible()
  await page.goBack()
  await page.reload()
  await resume.click()
  await expect.poll(starts).toEqual([1, 2, 1, 3, 2])
  await page.goBack()
  await page.getByRole('button', { name: 'Account', exact: true }).click()
  const language = page.getByRole('combobox', { name: 'Audio language' })
  await expect(language).toHaveValue('')
  await language.selectOption('ja')
  await page.goBack()
  await resume.click()
  await expect.poll(starts).toEqual([1, 2, 1, 3, 2, 1])
})
test('a Japanese-only episode leaves the next English default intact', async ({ page }) => {
  const app = await mock(page, true, [['jpn'], ['eng', 'jpn'], ['jpn', 'eng']])
  const starts = () => app.reports.filter((r) => r.path === '/Sessions/Playing').map((r) => r.audio)
  await login(page, 'Alex', 'Rivers')
  await page.locator('.feature .primary').click()
  await expect.poll(starts).toEqual([1])
  const next = page.getByRole('button', { name: 'Next in queue', exact: true })
  await next.click()
  await expect.poll(starts).toEqual([1, 1])
  await next.click()
  await expect.poll(starts).toEqual([1, 1, 2])
})
test('a reload after an update shows the new release and open tabs keep their code offline', async ({
  page,
  context,
}, testInfo) => {
  test.skip(testInfo.project.name !== 'desktop', 'One update check')
  const types: Record<string, string> = { js: 'text/javascript', css: 'text/css', svg: 'image/svg+xml' }
  const files = new Set(['index.html', 'icon.svg', 'sw.js', 'manifest.webmanifest'])
  readdirSync('dist/assets').forEach((file) => files.add('assets/' + file))
  const player = [...files].find((file) => /^assets\/player-.*\.js$/.test(file))!
  let updated = false
  const server = createServer((req, res) => {
    // The next release renames the player file, as a new build does.
    const path = req.url === '/' ? 'index.html' : req.url!.slice(1).replace('assets/next-', 'assets/')
    if (!files.has(path)) {
      res.writeHead(404).end()
      return
    }
    let body = readFileSync('dist/' + path, 'utf8')
    if (updated && path === 'index.html') body = body.replace('<title>ChiliFin', '<title>Next ChiliFin')
    if (updated && path === 'sw.js')
      body = body
        .replace("prefix + '", "prefix + 'next-")
        .replace(player, player.replace('assets/', 'assets/next-'))
    const type = types[path.split('.').pop()!] ?? 'text/html'
    res.writeHead(200, { 'Content-Type': type, 'Cache-Control': 'no-cache' }).end(body)
  }).listen(0, '127.0.0.1')
  await once(server, 'listening')
  const address = server.address()
  if (!address || typeof address === 'string') throw Error('Missing local address')
  const url = 'http://127.0.0.1:' + address.port
  const shells = (tab: Page) =>
    tab.evaluate(async () => (await caches.keys()).filter((key) => key.startsWith('chilifin-shell-')))
  const next = expect.stringMatching(/^chilifin-shell-next-/)
  try {
    await page.goto(url)
    await expect.poll(() => page.evaluate(() => !!navigator.serviceWorker.controller)).toBe(true)
    await expect(page).toHaveTitle('ChiliFin')
    updated = true
    await page.reload()
    await expect(page).toHaveTitle('Next ChiliFin')
    await expect.poll(() => shells(page)).toContainEqual(next)
    const settled = () =>
      page.evaluate(async () => {
        const worker = await navigator.serviceWorker.getRegistration()
        return worker?.active?.state === 'activated' && !worker.installing && !worker.waiting
      })
    await expect.poll(settled).toBe(true)
  } finally {
    server.close()
    server.closeAllConnections()
  }
  // The open tab can still load the player it was built with.
  expect(await page.evaluate((path) => fetch(path).then((r) => r.ok), '/' + player)).toBe(true)
  await page.reload()
  await expect(page).toHaveTitle('Next ChiliFin')
  await expect(page.getByLabel('Jellyfin Server')).toBeVisible()
  await page.close()
  const fresh = await context.newPage()
  await fresh.goto(url)
  await expect(fresh).toHaveTitle('Next ChiliFin')
  await expect.poll(() => shells(fresh)).toEqual([next])
})
test('unattended episode chain stops after two episodes', async ({ page }) => {
  const app = await mock(page, true, [['eng', 'jpn'], ['jpn', 'eng'], ['eng']])
  await login(page, 'Alex', 'Rivers')
  await page.getByRole('button', { name: 'Account', exact: true }).click()
  await page.getByRole('combobox', { name: 'Still watching?' }).selectOption('2')
  await page.goBack()
  await page.locator('.feature .primary').click()
  await page.locator('.player').waitFor()
  await page.keyboard.press('f')
  await expect.poll(() => page.evaluate(() => !!document.fullscreenElement)).toBe(true)
  for (let n = 1; n <= 2; n++) {
    await expect
      .poll(() => app.reports.filter((r) => r.path === '/Sessions/Playing').length, { timeout: 16000 })
      .toBe(n)
    expect(app.reports.filter((r) => r.path === '/Sessions/Playing').at(-1)?.audio).toBe(n === 1 ? 1 : 2)
    await page.locator('video').evaluate((v: HTMLVideoElement) => (v.currentTime = v.duration - 0.25))
  }
  expect(await page.evaluate(() => !!document.fullscreenElement)).toBe(true)
  await expect(page.getByText('Still watching?', { exact: true })).toBeVisible()
  await expect(page.getByRole('button', { name: 'Keep watching' })).toBeVisible()
  await page.getByRole('button', { name: 'Keep watching' }).click()
  await expect.poll(() => app.reports.filter((r) => r.path === '/Sessions/Playing').length).toBe(3)
})
test('PIN locks saved credentials across restarts', async ({ page }) => {
  await mock(page)
  await login(page)
  await page.locator('.who').click()
  await page.getByText('Local PIN', { exact: true }).click()
  await page.locator('input[name=pin]').fill('2753')
  await page.locator('input[name=repeat]').fill('2753')
  await page.getByRole('button', { name: 'Save PIN' }).click()
  await expect(page.getByRole('status')).toHaveText('Saved')
  expect(await page.evaluate(() => JSON.parse(localStorage.getItem('chili.accounts')!)[0].token)).toBe('')
  await page.reload()
  await page.locator('.saved button').click()
  await page.locator('input[name=pin]').fill('2754')
  await page.getByRole('button', { name: 'Unlock' }).click()
  await expect(page.getByRole('alert')).toHaveText('Incorrect PIN')
  await page.locator('input[name=pin]').fill('2753')
  await page.getByRole('button', { name: 'Unlock' }).click()
  await expect(page.locator('.feature h1')).toHaveText('River')
})
test('history and library keep poster owners separate from playback items', async ({ page }) => {
  await mock(page)
  await login(page)
  const episode = {
    Id: 'ep',
    Name: 'The source',
    Type: 'Episode',
    SeriesName: 'Rivers',
    SeriesId: 'show',
    SeriesPrimaryImageTag: 'poster',
    ParentPrimaryImageItemId: 'season',
    ParentPrimaryImageTag: 'season-tag',
    ParentIndexNumber: 1,
    IndexNumber: 3,
    ImageTags: { Primary: 'scene' },
    RunTimeTicks: 60e7,
    UserData: { LastPlayedDate: '2026-01-01T10:00:00Z', PlaybackPositionTicks: 30e7 },
  }
  const items = [
    episode,
    { ...episode, Id: 'ep2', SeriesId: 'missing', IndexNumber: 4 },
    { ...episode, Id: 'ep3', SeriesId: null, SeriesName: null, ParentPrimaryImageTag: null },
    { ...movie, UserData: episode.UserData },
  ]
  await page.route(origin + '/Items?**', (route) =>
    route.fulfill({ json: { Items: items }, headers: { 'Access-Control-Allow-Origin': '*' } }),
  )
  await page.route(origin + '/Items/missing/Images/**', (route) => route.fulfill({ status: 404 }))
  if (await page.locator('.dock').isVisible())
    await page.getByRole('button', { name: 'More', exact: true }).click()
  await page.getByRole('button', { name: 'History' }).click()
  const cards = page.locator('.grid button')
  const first = cards.first()
  await expect(first.locator('strong')).toHaveText('Rivers')
  await expect(first.locator('small')).toHaveText('S1 · E3 · The source')
  await expect(first.locator('img:not(.matte)')).toHaveAttribute(
    'src',
    /\/show\/Images\/Primary\?.*tag=poster/,
  )
  await expect(first.locator('.watch-progress i')).toHaveAttribute('style', /50%/)
  await expect(cards.nth(1).locator('img:not(.matte)')).toHaveAttribute(
    'src',
    /\/season\/Images\/Primary\?.*tag=season-tag/,
  )
  await expect(cards.nth(2).locator('img:not(.matte)')).toHaveCSS('object-fit', 'contain')
  await expect(cards.nth(2).locator('small')).toHaveText('S1 · E3')
  await expect(cards.nth(3).locator('img:not(.matte)')).toHaveAttribute('src', /\/m1\/Images\/Primary/)
  await expect(first.locator('.cover')).toHaveCSS('aspect-ratio', '2 / 3')
  const detail = page.waitForRequest((req) => new URL(req.url()).pathname === '/Items/ep')
  await first.click()
  await detail
  await page.getByRole('button', { name: 'Libraries' }).first().click()
  await expect(first.locator('.cover')).toHaveCSS('aspect-ratio', '16 / 9')
  await first.click()
  await expect(first.locator('img:not(.matte)')).toHaveAttribute('src', /\/show\/Images\/Primary/)
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
})
test('library filters reach Jellyfin, favorite and history use the active account', async ({ page }) => {
  await mock(page)
  await login(page)
  await page.getByRole('button', { name: 'Libraries' }).first().click()
  await page.locator('.grid button').first().click()
  await page.getByRole('button', { name: 'Filter', exact: true }).click()
  const query = page.waitForRequest((r) => new URL(r.url()).searchParams.get('isFavorite') === 'true')
  await page.getByLabel('Favorites only').check()
  const params = new URL((await query).url()).searchParams
  expect(params.get('userId')).toBe('Alex')
  expect(params.get('parentId')).toBe('lib')
  await page.locator('.grid button').first().click()
  const write = page.waitForRequest((r) => r.method() === 'POST' && r.url().includes('UserFavoriteItems'))
  await page.getByRole('button', { name: 'Favorite', exact: true }).click()
  expect(new URL((await write).url()).searchParams.get('userId')).toBe('Alex')
  if (await page.locator('.dock').isVisible())
    await page.getByRole('button', { name: 'More', exact: true }).click()
  const history = page.waitForRequest((r) => r.url().includes('DatePlayed'))
  await page.getByRole('button', { name: 'History' }).click()
  expect(new URL((await history).url()).searchParams.get('userId')).toBe('Alex')
})
test('Seerr refuses a request after a cookie account change', async ({ page }) => {
  await mock(page)
  let id = 1,
    posts = 0
  await page.route('http://127.0.0.1:61998/**', async (route) => {
    const req = route.request()
    if (req.method() === 'POST') posts++
    const film = { id: 98, title: 'Map', mediaType: 'movie' }
    const json = req.url().endsWith('/auth/me')
      ? { id, username: 'Test' }
      : req.url().includes('/discover/')
        ? { results: [film] }
        : film
    await route.fulfill({
      json,
      headers: {
        'Access-Control-Allow-Origin': 'http://127.0.0.1:4397',
        'Access-Control-Allow-Credentials': 'true',
        'Access-Control-Allow-Headers': 'content-type',
      },
    })
  })
  await login(page)
  if (await page.locator('.dock').isVisible())
    await page.getByRole('button', { name: 'More', exact: true }).click()
  await page.getByRole('button', { name: 'Seerr' }).click()
  await page.getByLabel('Seerr URL').fill('http://127.0.0.1:61998')
  await page.getByRole('button', { name: 'Save' }).click()
  page.on('dialog', (dialog) => dialog.accept())
  await page.getByRole('button', { name: 'Connect' }).click()
  await page.getByRole('button', { name: 'Details' }).click()
  await expect(page.getByRole('button', { name: 'Request', exact: true })).toBeVisible()
  id = 2
  await page.getByRole('button', { name: 'Request', exact: true }).click()
  await expect(page.getByRole('status')).toContainText('Check your Seerr')
  expect(posts).toBe(0)
})
test('a forbidden request preserves the session, a revoked one clears it', async ({ page }) => {
  await mock(page)
  await login(page)
  let code = 403
  await page.route(origin + '/UserViews**', (route) =>
    route.fulfill({ status: code, headers: { 'Access-Control-Allow-Origin': '*' } }),
  )
  await page.getByRole('button', { name: 'Libraries' }).first().click()
  const retry = page.getByRole('button', { name: 'Loading failed. Retry' })
  await expect(retry).toBeVisible()
  code = 401
  await retry.click()
  await expect(page.getByRole('alert')).toContainText('Session expired')
  expect(await page.evaluate(() => JSON.parse(localStorage.getItem('chili.accounts')!).length)).toBe(0)
})
test('remote controls ignore other users and send one seek after dragging', async ({ page }) => {
  await mock(page)
  const calls: string[] = []
  await page.route(origin + '/Sessions**', (route) => {
    const url = new URL(route.request().url())
    if (url.pathname.includes('Playing/Seek')) calls.push(url.pathname)
    return route.fulfill({
      json: [
        {
          Id: 'ours',
          DeviceName: 'Room',
          UserId: 'Alex',
          SupportsRemoteControl: true,
          DeviceId: 'a',
          PlayState: { CanSeek: true, PositionTicks: 7e7 },
          NowPlayingItem: movie,
        },
        { Id: 'foreign', DeviceName: 'Private', UserId: 'Kim', SupportsRemoteControl: true, DeviceId: 'b' },
      ],
      headers: {
        'Access-Control-Allow-Origin': '*',
        'Access-Control-Allow-Headers': '*',
        'Access-Control-Allow-Methods': 'GET,POST,OPTIONS',
      },
    })
  })
  await login(page)
  if (await page.locator('.dock').isVisible())
    await page.getByRole('button', { name: 'More', exact: true }).click()
  await page.getByRole('button', { name: 'Remote', exact: true }).click()
  const devices = page.getByRole('combobox', { name: 'Device' })
  await devices.selectOption('ours')
  await expect(devices.locator('option')).toHaveCount(2)
  const box = (await page.getByRole('slider', { name: 'Seek' }).boundingBox())!
  await page.mouse.move(box.x + 10, box.y + box.height / 2)
  await page.mouse.down()
  await page.mouse.move(box.x + box.width * 0.8, box.y + box.height / 2, { steps: 10 })
  expect(calls).toHaveLength(0)
  await page.mouse.up()
  await expect.poll(() => calls.length).toBe(1)
  expect(calls[0]).toContain('/ours/')
})
