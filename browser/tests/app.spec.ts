import { test, expect, type Page } from '@playwright/test'
import { execFileSync } from 'node:child_process'
import { createServer } from 'node:http'
import { readFileSync, readdirSync } from 'node:fs'
import { once } from 'node:events'
import french from '../../i18n/fr.json' with { type: 'json' }
import { clip, movie, source, library } from './fixture'
const origin = 'http://127.0.0.1:61997'
const desktopSurface = { x: 720, y: 450 }
type Accounts = Map<string, Record<string, string>>
async function mock(
  page: Page,
  episodes = false,
  prefs: Accounts = new Map(),
  audio?: string[][],
  address = origin,
) {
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
  await page.routeWebSocket(address.replace('http:', 'ws:') + '/**', () => {})
  await page.route(address + '/**', async (route) => {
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
    else if (path === '/MediaSegments/s0')
      json = { Items: [{ Id: 'credits', Type: 'Outro', StartTicks: 30e7, EndTicks: 59e7 }] }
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
      const params = new URL(req.url()).searchParams
      const key = params.get('client') + '/' + params.get('userId')
      if (body.CustomPrefs) prefs.set(key, body.CustomPrefs)
      json = { CustomPrefs: prefs.get(key) ?? {} }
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
  return {
    reports,
    position: () => position,
    theme: () => prefs.get('ChiliFin.Theme/Alex'),
    profile: (user = 'Alex') => prefs.get('ChiliFin.Playback/' + user),
  }
}
async function login(page: Page, name = 'Alex', title = 'River') {
  await page.goto('/')
  await page.getByRole('button', { name: 'Continue', exact: true }).click()
  await page.getByLabel('Jellyfin Server').fill(origin)
  await page.locator('[name=name]').fill(name)
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(page.locator('.feature h1')).toHaveText(title)
}
test('subtitle lookup uses the account language and accepts localized ISO variants', async ({ page }) => {
  await mock(
    page,
    false,
    new Map([['ChiliFin.Playback/Alex', { subtitle: 'de', 'subtitle.changedAt': '123' }]]),
  )
  const searches: string[] = []
  await page.route(origin + '/Items/m1/RemoteSearch/Subtitles/**', (route) => {
    const req = route.request()
    if (req.method() === 'GET') searches.push(new URL(req.url()).pathname)
    return route.fulfill({
      headers: { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': '*' },
      json: [{ Id: 'sub', Name: 'Provider result', ProviderName: 'Fixture' }],
    })
  })
  await login(page)
  await page.getByRole('button', { name: 'Details', exact: true }).click()
  await page.getByText('Find subtitles', { exact: true }).click()
  const code = page.getByLabel('Language code')
  await expect(code).toHaveValue('ger')
  expect(searches).toHaveLength(0)
  await code.fill('fra')
  await code.press('Enter')
  await expect(page.getByText(/Provider result/)).toBeVisible()
  expect(searches).toEqual(['/Items/m1/RemoteSearch/Subtitles/fre'])
  await code.fill('th')
  await expect(page.getByText(/Provider result/)).toHaveCount(0)
  await code.press('Enter')
  await expect(page.getByText(/Provider result/)).toBeVisible()
  expect(searches.at(-1)).toBe('/Items/m1/RemoteSearch/Subtitles/tha')
})

test('subtitle lookup and original downloads follow the selected cut', async ({ page }) => {
  await mock(page)
  const headers = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': '*' }
  const main = '87e3873092a3409f9e340fe162033744'
  const other = '661ecc35c81647d8832152e73ce23fa1'
  const sources = [
    { ...source, Id: main, Name: 'Extended' },
    { ...source, Id: other, Name: 'Theatrical' },
  ]
  await page.route(origin + '/Items/m1*', (route) =>
    route.request().method() === 'OPTIONS'
      ? route.fallback()
      : route.fulfill({ headers, json: { ...movie, MediaSources: sources } }),
  )
  const requests: string[] = []
  await page.route(origin + '/Items/*/RemoteSearch/Subtitles/**', (route) => {
    if (route.request().method() !== 'GET') return route.fallback()
    requests.push(new URL(route.request().url()).pathname)
    return route.fulfill({ headers, json: [{ Id: 'sub', Name: 'Title result' }] })
  })
  await page.route(origin + '/Items/*/Download*', (route) => {
    if (route.request().method() === 'GET') requests.push(new URL(route.request().url()).pathname)
    return route.fallback()
  })
  await login(page)
  await page.getByRole('button', { name: 'Details', exact: true }).click()
  const select = page.getByRole('combobox', { name: 'Version', exact: true })
  await select.selectOption(other)
  await page.getByText('Find subtitles', { exact: true }).click()
  await page.getByLabel('Language code').fill('de')
  await page.getByLabel('Language code').press('Enter')
  await expect(page.getByText(/Title result/)).toBeVisible()
  await page.getByRole('button', { name: 'Download', exact: true }).click()
  await page.getByRole('button', { name: 'Original', exact: true }).click()
  await expect(page.getByRole('status')).toHaveText('Saved offline')
  expect(requests).toEqual([`/Items/${other}/RemoteSearch/Subtitles/ger`, `/Items/${other}/Download`])
  await select.selectOption(main)
  await expect(page.getByText(/Title result/)).toHaveCount(0)
  await page.getByRole('button', { name: 'Downloads · Theatrical' }).click()
  await expect(page.getByText('River · Theatrical', { exact: true })).toBeVisible()
})

test('a detail selection follows the same subtitle through a delayed library refresh', async ({ page }) => {
  await mock(page)
  const headers = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': '*' }
  let saved = false
  let lookups = 0
  const posts: string[] = []
  await page.route(origin + '/Items/m1*', (route) => {
    const req = route.request()
    if (req.method() !== 'GET' || new URL(req.url()).pathname !== '/Items/m1') return route.fallback()
    const changed = saved && ++lookups >= 2
    const german = {
      Type: 'Subtitle',
      Index: 2,
      IsExternal: true,
      Codec: 'srt',
      Language: 'deu',
      Title: 'German',
    }
    const french = { ...german, Index: changed ? 3 : 2, Language: 'fre', Title: 'French' }
    const MediaStreams = [...source.MediaStreams, ...(changed ? [german] : []), french]
    return route.fulfill({ headers, json: { ...movie, MediaSources: [{ ...source, MediaStreams }] } })
  })
  await page.route(origin + '/Items/m1/RemoteSearch/Subtitles/**', (route) => {
    const req = route.request()
    if (req.method() === 'OPTIONS') return route.fallback()
    if (req.method() === 'POST') {
      posts.push(new URL(req.url()).pathname)
      saved = true
      return route.fulfill({ headers, status: 204 })
    }
    return route.fulfill({
      headers,
      json: [{ Id: 'id-ger', Name: 'A German subtitle', ThreeLetterISOLanguageName: 'ger' }],
    })
  })
  await login(page)
  await page.getByRole('button', { name: 'Details', exact: true }).click()
  const subtitles = page.locator('.start-choice select').last()
  await subtitles.selectOption({ label: 'French' })
  await expect(subtitles).toHaveValue('2')
  await page.getByText('Find subtitles', { exact: true }).click()
  await page.getByLabel('Language code').fill('de')
  await page.getByLabel('Language code').press('Enter')
  page.once('dialog', async (dialog) => dialog.accept())
  await page.getByRole('button', { name: 'Add', exact: true }).click()
  await expect(subtitles).toHaveValue('3', { timeout: 10_000 })
  await expect(subtitles.locator('option:checked')).toHaveText('French')
  expect(posts).toEqual(['/Items/m1/RemoteSearch/Subtitles/id-ger'])
  expect(lookups).toBeGreaterThanOrEqual(3)
})

test('home opens libraries even after all the latest titles were watched', async ({ page }) => {
  await mock(page)
  const headers = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': '*' }
  for (const [path, json] of [
    ['/UserItems/Resume', { Items: [] }],
    ['/Items/Latest', []],
  ] as const) {
    await page.route(origin + path + '**', (route) => route.fulfill({ json, headers }))
  }
  await page.goto('/')
  await page.getByRole('button', { name: 'Continue', exact: true }).click()
  await page.getByLabel('Jellyfin Server').fill(origin)
  await page.locator('[name=name]').fill('Alex')
  await page.getByRole('button', { name: 'Sign in' }).click()
  const libraryCard = page.locator('.grid .media-card').filter({ hasText: 'Cinema' })
  await expect(libraryCard).toBeVisible()
  await libraryCard.click()
  await expect(page.getByLabel('Sort by')).toBeVisible()
  await expect(page.locator('.grid .media-card').filter({ hasText: 'River' })).toBeVisible()
})

test('Forward reopens the current player once and Back returns to its detail page', async ({ page }) => {
  const app = await mock(page)
  await login(page)
  await page.getByRole('button', { name: 'Details', exact: true }).click()
  await page.locator('.summary .primary').click()
  const video = page.locator('video')
  await expect(video).toHaveJSProperty('paused', false)
  await video.evaluate((v: HTMLVideoElement) => (v.currentTime = 25))
  await expect.poll(() => video.evaluate((v: HTMLVideoElement) => v.currentTime)).toBeGreaterThan(25)
  await page.goBack()
  await expect(video).toHaveCount(0)
  await expect.poll(() => app.reports.at(-1)?.path).toBe('/Sessions/Playing/Stopped')
  await expect(page.locator('.summary h1')).toHaveText('River')
  await page.goForward()
  await expect(video).toHaveJSProperty('paused', false)
  await expect.poll(() => video.evaluate((v: HTMLVideoElement) => v.currentTime)).toBeGreaterThan(20)
  await page.goBack()
  await expect(video).toHaveCount(0)
  await expect(page.locator('.summary h1')).toHaveText('River')
  await page.goBack()
  await expect(page.locator('.feature h1')).toHaveText('River')
})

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
  await page.clock.install()
  await mock(page)
  await login(page)
  await page.locator('.feature .primary').click()
  const media = page.locator('video')
  const player = page.locator('.player')
  const { x, y } = desktopSurface
  await expect.poll(() => media.evaluate((v: HTMLVideoElement) => v.currentTime)).toBeGreaterThan(7.2)
  await page.mouse.move(x, y)
  await expect(player).toHaveAttribute('data-controls', 'true')
  await page.clock.fastForward(4100)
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
test('track choices during a slow reload keep the latest audio and subtitles on the paused version', async ({
  page,
}) => {
  await mock(page)
  const headers = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': '*' }
  let unblock!: () => void
  const wait = new Promise<void>((resume) => {
    unblock = resume
  })
  let holdNext = true
  let postponed = 0
  const requests: (number | string)[][] = []
  await page.route(origin + '/Videos/**/Subtitles/**', (route) =>
    route.request().method() === 'OPTIONS'
      ? route.fallback()
      : route.fulfill({
          contentType: 'text/vtt',
          headers,
          body: 'WEBVTT\n\n00:00:00.000 --> 00:01:00.000\nDialogue\n',
        }),
  )
  await page.route(origin + '/Items/m1/PlaybackInfo*', async (route) => {
    const req = route.request()
    if (req.method() === 'OPTIONS') return route.fallback()
    const { MediaSourceId, AudioStreamIndex, SubtitleStreamIndex } = req.postDataJSON()
    requests.push([MediaSourceId, AudioStreamIndex, SubtitleStreamIndex])
    // Hold the first choice on each pass. The viewer can still change their mind.
    if (AudioStreamIndex === 2 && holdNext) {
      holdNext = false
      postponed++
      await wait
    }
    const version = {
      ...source,
      TranscodingUrl: '/Videos/m1/stream',
      DefaultAudioStreamIndex: 1,
      MediaStreams: [
        source.MediaStreams[0],
        { ...source.MediaStreams[1], Title: 'English' },
        { Index: 2, Type: 'Audio', Codec: 'aac', Language: 'jpn', Title: 'Japanese' },
        { Index: 3, Type: 'Subtitle', Codec: 'srt', Language: 'deu', Title: 'German' },
      ],
    }
    return route.fulfill({ headers, json: { MediaSources: [version], PlaySessionId: 'ps' } })
  })
  await login(page)
  await page.locator('.feature .primary').click()
  const player = page.locator('.player')
  const media = page.locator('video')
  const audio = player.getByRole('button', { name: /^Audio tracks ·/ })
  const subtitles = player.getByRole('button', { name: /^Subtitles ·/ })
  async function pickAudio(title: string) {
    await audio.click()
    await player.getByRole('button', { name: title, exact: true }).click()
  }
  await expect(media).toHaveJSProperty('paused', false)
  await page.keyboard.press('k')
  await expect(media).toHaveJSProperty('paused', true)
  const position = await media.evaluate((v: HTMLVideoElement) => v.currentTime)
  try {
    await pickAudio('Japanese')
    await expect.poll(() => postponed).toBe(1)
    const beforeQuality = requests.length
    await player.getByRole('button', { name: 'Playback options' }).click()
    await player.getByRole('button', { name: /^Quality/ }).click()
    await player.getByRole('button', { name: '4 Mbit/s', exact: true }).click()
    await expect.poll(() => requests.slice(beforeQuality).at(-1)).toEqual(['v1', 2, -1])
    await expect.poll(() => media.evaluate((v: HTMLVideoElement) => v.readyState)).toBeGreaterThanOrEqual(2)
    await subtitles.click()
    await player.getByRole('button', { name: 'German', exact: true }).click()
    await expect.poll(() => requests.at(-1)).toEqual(['v1', 2, 3])
    await expect.poll(() => media.evaluate((v: HTMLVideoElement) => v.readyState)).toBeGreaterThanOrEqual(2)
    await expect(audio).toHaveAccessibleName(/Japanese/)
    await expect(subtitles).toHaveAccessibleName(/German/)
    await pickAudio('English')
    await expect.poll(() => requests.at(-1)).toEqual(['v1', 1, 3])
    await expect.poll(() => media.evaluate((v: HTMLVideoElement) => v.readyState)).toBeGreaterThanOrEqual(2)
    holdNext = true
    await pickAudio('Japanese')
    await expect.poll(() => postponed).toBe(2)
    const before = requests.length
    await pickAudio('English')
    await expect.poll(() => requests.slice(before).at(-1)).toEqual(['v1', 1, 3])
  } finally {
    unblock()
  }
  await expect.poll(() => media.evaluate((v: HTMLVideoElement) => v.readyState)).toBeGreaterThanOrEqual(2)
  await expect(audio).toHaveAccessibleName(/English/)
  await expect(subtitles).toHaveAccessibleName(/German/)
  await expect(media).toHaveJSProperty('paused', true)
  expect(await media.evaluate((v: HTMLVideoElement) => v.currentTime)).toBeCloseTo(position, 0)
})
test('player limits stay for the next episode and leave the device defaults intact', async ({ page }) => {
  await mock(page, true)
  await login(page, 'Alex', 'Rivers')
  const player = page.locator('.player')
  const media = player.locator('video')
  const limit = player.getByRole('combobox', { name: 'Maximum resolution' })
  const four = player.getByRole('button', { name: '4 Mbit/s', exact: true })
  const options = async () => {
    await player.getByRole('button', { name: 'Playback options' }).click()
    await player.getByRole('button', { name: /^Quality/ }).click()
  }
  await page.locator('.feature .primary').click()
  await expect(media).toHaveJSProperty('paused', false)
  await options()
  await limit.selectOption('720')
  await four.click()
  await expect(media).toHaveJSProperty('paused', false)
  await player.getByRole('button', { name: 'Next in queue', exact: true }).click()
  await expect(player.getByText(/Chapter 2/).first()).toBeVisible()
  await options()
  await expect(limit).toHaveValue('720')
  await expect(four).toHaveAttribute('aria-pressed', 'true')
  await page.goBack()
  await expect(media).toHaveCount(0)
  await page.locator('.feature .primary').click()
  await expect(media).toHaveJSProperty('paused', false)
  await options()
  await expect(limit).toHaveValue('0')
  await expect(player.getByRole('button', { name: 'Automatic', exact: true })).toHaveAttribute(
    'aria-pressed',
    'true',
  )
})

test('manual subtitles follow the episode language and Off until the player closes', async ({ page }) => {
  await mock(page, true)
  const headers = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': '*' }
  const vtt = 'WEBVTT\n\n00:00:00.000 --> 00:01:00.000\nDialogue\n'
  // Changing an HLS source detaches the media element. A direct MP4 does not exercise that cleanup.
  const segment = execFileSync('ffmpeg', ['-v', 'error', '-i', '-', '-c', 'copy', '-f', 'mpegts', '-'], {
    input: clip,
    maxBuffer: 6e6,
  })
  const manifest =
    '#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:60\n#EXTINF:60,\nsegment.ts\n#EXT-X-ENDLIST\n'
  await page.route(origin + '/Videos/hls/**', (route) =>
    route.request().method() === 'OPTIONS'
      ? route.fallback()
      : new URL(route.request().url()).pathname.endsWith('.m3u8')
        ? route.fulfill({ contentType: 'application/vnd.apple.mpegurl', headers, body: manifest })
        : route.fulfill({ contentType: 'video/mp2t', headers, body: segment }),
  )
  await page.route(origin + '/Videos/**/Subtitles/**', (route) =>
    route.request().method() === 'OPTIONS'
      ? route.fallback()
      : route.fulfill({ contentType: 'text/vtt', headers, body: vtt }),
  )
  await page.route(origin + '/Items/*/PlaybackInfo*', (route) => {
    if (route.request().method() === 'OPTIONS') return route.fallback()
    const first = new URL(route.request().url()).pathname.startsWith('/Items/s0/')
    const english = {
      Index: first ? 2 : 3,
      Type: 'Subtitle',
      Codec: 'srt',
      Language: 'eng',
      Title: 'English',
    }
    const german = { ...english, Index: first ? 3 : 2, Language: first ? 'deu' : 'ger', Title: 'German' }
    const version = {
      ...source,
      SupportsDirectPlay: false,
      TranscodingUrl: '/Videos/hls/index.m3u8',
      DefaultSubtitleStreamIndex: english.Index,
      MediaStreams: [...source.MediaStreams, english, german],
    }
    return route.fulfill({ headers, json: { MediaSources: [version], PlaySessionId: 'ps' } })
  })
  await login(page, 'Alex', 'Rivers')
  const resume = page.locator('.feature .primary')
  const player = page.locator('.player')
  const active = player.locator('.player-option[aria-pressed=true]')
  const subtitles = player.getByRole('button', { name: /^Subtitles ·/ })
  async function checkTrack(chapter: number, title: string) {
    await expect(player).toContainText('Chapter ' + chapter)
    await expect
      .poll(() => page.locator('video').evaluate((v: HTMLVideoElement) => !v.paused && v.readyState >= 2))
      .toBe(true)
    await subtitles.click()
    await expect(active).toHaveText(title)
    // Inspect the native subtitle layer too. The DOM can report a single active cue
    // while Chromium is still painting a previous track after a source change.
    const expected = title === 'Off' ? 0 : 1
    await expect
      .poll(async () => {
        const media = page.locator('video')
        return media.evaluate((v: HTMLVideoElement) =>
          Array.from(v.textTracks).reduce((n, t) => n + (t.activeCues?.length ?? 0), 0),
        )
      })
      .toBe(expected)
    const inspector = await page.context().newCDPSession(page)
    try {
      await expect
        .poll(
          async () => {
            const { root } = await inspector.send('DOM.getDocument', { depth: -1, pierce: true })
            const nodes = (node: typeof root): (typeof root)[] => [
              node,
              ...(node.children ?? []).flatMap(nodes),
              ...(node.shadowRoots ?? []).flatMap(nodes),
            ]
            const video = nodes(root).find((n) => n.nodeName === 'VIDEO')
            return video ? nodes(video).filter((n) => n.nodeValue === 'Dialogue').length : -1
          },
          { timeout: 2500 },
        )
        .toBe(expected)
    } finally {
      await inspector.detach()
    }
  }
  await resume.click()
  await checkTrack(1, 'English')
  await player.getByRole('button', { name: 'German', exact: true }).click()
  await checkTrack(1, 'German')
  await page.keyboard.press('Escape')
  await page.keyboard.press('n')
  await checkTrack(2, 'German')
  await player.getByRole('button', { name: 'Off', exact: true }).click()
  await checkTrack(2, 'Off')
  await page.keyboard.press('Escape')
  await page.keyboard.press('p')
  await checkTrack(1, 'Off')
  await page.keyboard.press('Escape')
  await page.keyboard.press('Escape')
  await expect(player).toHaveCount(0)
  await resume.click()
  await checkTrack(1, 'English')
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
  await expect.poll(currentTime).toBeGreaterThan(start + 29)
  await expect.poll(currentTime).toBeLessThan(start + 33)
  const afterForward = await currentTime()
  await page.touchscreen.tap(left, y)
  await page.touchscreen.tap(left, y)
  await expect.poll(currentTime).toBeLessThan(afterForward - 8)
  await expect.poll(currentTime).toBeGreaterThan(afterForward - 11)
  await expect(media).toHaveJSProperty('paused', false)
  expect(await page.evaluate(() => !!document.fullscreenElement)).toBe(false)

  await page.mouse.click(bounds.x + bounds.width / 2, y)
  await expect(media).toHaveJSProperty('paused', true)
})
test('a second installation uses account shortcuts and jump lengths while quality stays local', async ({
  page,
  browser,
  baseURL,
}) => {
  const accounts: Accounts = new Map()
  const app = await mock(page, false, accounts)
  await login(page)
  const account = page.getByRole('button', { name: 'Account', exact: true })
  await account.click()
  const field = (name: string) => page.getByRole('combobox', { name, exact: true })
  await field('Skip backward').selectOption('15')
  await field('Skip forward').selectOption('25')
  await field('Skip back on resume').selectOption('4')
  await field('Minimum pause').selectOption('300')
  await field('Commercial').selectOption('auto')
  await field('Audio language').selectOption('de')
  await field('Quality limit').selectOption('4000000')
  await page.getByText('Keyboard shortcuts', { exact: true }).click()
  await field('Play or pause').selectOption('j')
  await expect(field('Seek backward')).toHaveValue('k')
  await expect
    .poll(() => app.profile())
    .toMatchObject({
      shortcuts: 'jklmfsnp',
      back: '15',
      forward: '25',
      commercial: 'auto',
      audio: 'de',
      resumeBack: '4',
      minPause: '300',
    })
  expect(app.profile()).not.toHaveProperty('quality')
  expect(app.profile()).not.toHaveProperty('subtitles')
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  const other = await browser.newPage({ baseURL, locale: 'en-US' })
  try {
    await mock(other, false, accounts)
    await login(other)
    await other.locator('.who').click()
    await expect(other.getByRole('combobox', { name: 'Skip forward', exact: true })).toHaveValue('25')
    await expect(other.getByRole('combobox', { name: 'Quality limit', exact: true })).toHaveValue('0')
    await other.goBack()
    await other.locator('.feature .primary').click()
    const media = other.locator('video')
    const position = () => media.evaluate((v: HTMLVideoElement) => v.currentTime)
    await expect.poll(position).toBeGreaterThan(7.2)
    await other.keyboard.down('j')
    await expect(media).toHaveJSProperty('paused', true)
    await other.keyboard.down('j')
    await other.keyboard.up('j')
    await other.keyboard.press('Control+j')
    await expect(media).toHaveJSProperty('paused', true)
    const start = await position()
    await other.keyboard.press('l')
    await expect.poll(position).toBeCloseTo(start + 25, 0)
    await other.keyboard.press('k')
    await expect.poll(position).toBeCloseTo(start + 10, 0)
    const slider = other.getByRole('slider', { name: 'Playback position' })
    await slider.focus()
    await other.keyboard.press('j')
    await expect(media).toHaveJSProperty('paused', true)
    await other.locator('.player').focus()
    await other.keyboard.press('Space')
    await expect(media).toHaveJSProperty('paused', false)
  } finally {
    await other.close()
  }
  await page.getByRole('button', { name: 'Reset shortcuts' }).click()
  await expect(field('Play or pause')).toHaveValue('k')
  await expect.poll(() => app.profile()?.shortcuts).toBe('kjlmfsnp')
})
test('Escape closes the player menu, exits fullscreen and only then stops playback', async ({
  page,
}, testInfo) => {
  test.skip(testInfo.project.name !== 'desktop', 'Fullscreen keyboard navigation')
  const app = await mock(page)
  await login(page)
  await page.locator('.feature .primary').click()
  await expect(page.locator('video')).toHaveJSProperty('paused', false)
  const full = () => page.evaluate(() => !!document.fullscreenElement)
  await page.keyboard.press('f')
  await expect.poll(full).toBe(true)
  const options = page.getByRole('button', { name: 'Playback options', exact: true })
  await options.click()
  await expect(options).toHaveAttribute('aria-expanded', 'true')
  await page.keyboard.press('Escape')
  await expect(options).toHaveAttribute('aria-expanded', 'false')
  await expect.poll(full).toBe(true)
  await page.keyboard.press('Escape')
  await expect.poll(full).toBe(false)
  await expect(page.locator('video')).toHaveJSProperty('paused', false)
  await page.keyboard.press('Escape')
  await expect(page.locator('video')).toHaveCount(0)
  await expect.poll(() => app.reports.at(-1)?.path).toBe('/Sessions/Playing/Stopped')
})
async function startPlayer(page: Page) {
  await page.locator('.feature .primary').click()
  const media = page.locator('video')
  await expect.poll(() => media.evaluate((v: HTMLVideoElement) => v.currentTime)).toBeGreaterThan(7.2)
  await expect(media).toHaveJSProperty('paused', false)
  return media
}
const playerFocused = (page: Page) => () =>
  page.evaluate(() => document.activeElement?.classList.contains('player') ?? false)
test('pointer use of sliders and buttons leaves the keys with the player, Tab still reaches the controls', async ({
  page,
}, testInfo) => {
  test.skip(testInfo.project.name !== 'desktop', 'Mouse and keyboard focus')
  await mock(page)
  await login(page)
  const media = await startPlayer(page)
  const time = () => media.evaluate((v: HTMLVideoElement) => v.currentTime)
  const full = () => page.evaluate(() => !!document.fullscreenElement)
  const seek = page.getByRole('slider', { name: 'Playback position' })
  const volume = page.getByRole('slider', { name: 'Volume', exact: true })

  // Near the start, so the jumps below stay inside the one-minute clip.
  await seek.click({ position: { x: 8, y: 8 } })
  await expect.poll(playerFocused(page)).toBe(true)
  await page.keyboard.press('Space')
  await expect(media).toHaveJSProperty('paused', true)
  await page.keyboard.press('k')
  await expect(media).toHaveJSProperty('paused', false)
  const before = await time()
  await page.keyboard.press('ArrowRight')
  await expect.poll(time).toBeGreaterThan(before + 25)
  await page.keyboard.press('f')
  await expect.poll(full).toBe(true)
  await page.keyboard.press('f')
  await expect.poll(full).toBe(false)

  await volume.click({ position: { x: 4, y: 8 } })
  await expect.poll(playerFocused(page)).toBe(true)
  await page.keyboard.press('Space')
  await expect(media).toHaveJSProperty('paused', true)
  await page.keyboard.press('Space')
  await expect(media).toHaveJSProperty('paused', false)

  const mute = page.getByRole('button', { name: 'Mute', exact: true })
  await mute.click()
  await expect(media).toHaveJSProperty('muted', true)
  await expect.poll(playerFocused(page)).toBe(true)
  await page.keyboard.press('Space')
  await expect(media).toHaveJSProperty('paused', true)
  await expect(media).toHaveJSProperty('muted', true)
  await page.getByRole('button', { name: 'Play', exact: true }).click()
  await expect(media).toHaveJSProperty('paused', false)
  await page.keyboard.press('k')
  await expect(media).toHaveJSProperty('paused', true)
  await page.keyboard.press('k')
  await expect(media).toHaveJSProperty('paused', false)

  // Keyboard use is unchanged: Tab reaches the slider, the arrows move it, Space presses a button.
  await page.locator('.player').focus()
  for (let i = 0; i < 12 && !(await seek.evaluate((e) => e === document.activeElement)); i++)
    await page.keyboard.press('Tab')
  await expect(seek).toBeFocused()
  const slider = await time()
  await page.keyboard.press('ArrowRight')
  await expect(seek).toBeFocused()
  await page.waitForTimeout(300)
  expect(await time()).toBeLessThan(slider + 5)
  await expect(media).toHaveJSProperty('paused', false)
  await page.getByRole('button', { name: 'Unmute', exact: true }).focus()
  await page.keyboard.press('Space')
  await expect(media).toHaveJSProperty('muted', false)
  await expect(media).toHaveJSProperty('paused', false)
})
test('menus give focus back by input type and keep dropdowns usable', async ({ page }, testInfo) => {
  test.skip(testInfo.project.name !== 'desktop', 'Mouse and keyboard focus')
  await mock(page)
  await login(page)
  const media = await startPlayer(page)
  const options = page.getByRole('button', { name: 'Playback options', exact: true })
  await options.click()
  const speed = page.getByRole('combobox', { name: 'Playback speed' })
  await speed.click()
  await expect(speed).toBeFocused()
  await speed.selectOption('1.5')
  await expect(speed).toBeFocused()
  await expect.poll(() => media.evaluate((v: HTMLVideoElement) => v.playbackRate)).toBe(1.5)
  await page.getByRole('button', { name: 'Close options', exact: true }).click()
  await expect(options).toHaveAttribute('aria-expanded', 'false')
  await expect.poll(playerFocused(page)).toBe(true)

  await options.click()
  await expect(options).toHaveAttribute('aria-expanded', 'true')
  await page.keyboard.press('Escape')
  await expect(options).toHaveAttribute('aria-expanded', 'false')
  await expect.poll(playerFocused(page)).toBe(true)
  await page.keyboard.press('Space')
  await expect(media).toHaveJSProperty('paused', true)
  await page.keyboard.press('Space')
  await expect(media).toHaveJSProperty('paused', false)

  await options.focus()
  await page.keyboard.press('Enter')
  await expect(options).toHaveAttribute('aria-expanded', 'true')
  await expect(page.locator('.player-panel')).toBeFocused()
  const volume = await media.evaluate((v: HTMLVideoElement) => v.volume)
  const position = await media.evaluate((v: HTMLVideoElement) => v.currentTime)
  await page.keyboard.press('ArrowDown')
  const close = page.getByRole('button', { name: 'Close options', exact: true })
  await expect(close).toBeFocused()
  await page.keyboard.press('ArrowRight')
  await expect(close).not.toBeFocused()
  await expect(media).toHaveJSProperty('volume', volume)
  expect(await media.evaluate((v: HTMLVideoElement) => v.currentTime)).toBeLessThan(position + 5)
  await page.keyboard.press('Escape')
  await expect(options).toHaveAttribute('aria-expanded', 'false')
  await expect(options).toBeFocused()

  await options.focus()
  await page.keyboard.press('Enter')
  await page.getByRole('button', { name: 'Close options', exact: true }).click()
  await expect(options).toHaveAttribute('aria-expanded', 'false')
  await expect.poll(playerFocused(page)).toBe(true)
  await expect(media).toHaveJSProperty('paused', false)
})
test('closing the player by keyboard gives focus back to the start button', async ({ page }, testInfo) => {
  test.skip(testInfo.project.name !== 'desktop', 'Keyboard focus')
  await mock(page)
  await login(page)
  const start = page.locator('.feature .primary')
  await start.focus()
  await page.keyboard.press('Enter')
  const media = page.locator('video')
  await expect.poll(() => media.evaluate((v: HTMLVideoElement) => v.currentTime)).toBeGreaterThan(7.2)
  await page.keyboard.press('Escape')
  await expect(media).toHaveCount(0)
  await expect(start).toBeFocused()
  await page.keyboard.press('Enter')
  await expect(page.locator('video')).toHaveCount(1)
  await page.keyboard.press('Escape')
  await expect(start).toBeFocused()
})
test('quick toggles follow the video element, also before the first frame', async ({ page }, testInfo) => {
  test.skip(testInfo.project.name !== 'desktop', 'Keyboard playback controls')
  await mock(page)
  let release = () => {}
  const gate = new Promise<void>((resolve) => (release = resolve))
  let hold = true
  await page.route(origin + '/Items/m1/PlaybackInfo**', async (route) => {
    if (hold) await gate
    return route.fallback()
  })
  await login(page)
  await page.locator('.feature .primary').click()
  const media = page.locator('video')
  await page.locator('.player').waitFor()
  // A press while the stream loads cancels the pending start, a second one restores it.
  await page.keyboard.press('k')
  await page.keyboard.press('k')
  await page.keyboard.press('k')
  hold = false
  release()
  await expect(page.getByRole('button', { name: 'Play', exact: true })).toBeEnabled()
  await page.waitForTimeout(500)
  await expect(media).toHaveJSProperty('paused', true)
  await page.keyboard.press('k')
  await expect(media).toHaveJSProperty('paused', false)
  await expect.poll(() => media.evaluate((v: HTMLVideoElement) => v.currentTime)).toBeGreaterThan(7.4)

  // Several presses within one task, before any media event or render: each one alternates.
  const press = (count: number) =>
    page.evaluate((count) => {
      for (let i = 0; i < count; i++) window.dispatchEvent(new KeyboardEvent('keydown', { key: 'k' }))
    }, count)
  for (const [count, paused] of [
    [2, false],
    [3, true],
    [3, false],
    [4, false],
  ] as const) {
    await press(count)
    await page.waitForTimeout(300)
    await expect(media).toHaveJSProperty('paused', paused)
    await expect(page.getByRole('button', { name: paused ? 'Play' : 'Pause', exact: true })).toBeVisible()
  }
  // A stalled stream still counts as playing.
  await media.evaluate((v: HTMLVideoElement) => v.dispatchEvent(new Event('waiting')))
  await press(1)
  await expect(media).toHaveJSProperty('paused', true)
})
test('the shared 500 ms click window decides, not the system double-click time', async ({
  page,
}, testInfo) => {
  test.skip(testInfo.project.name !== 'desktop', 'Mouse playback controls')
  await page.clock.install()
  await mock(page)
  await login(page)
  const media = await startPlayer(page)
  const events = await media.evaluateHandle((v) => {
    const list: string[] = []
    v.addEventListener('play', () => list.push('play'))
    v.addEventListener('pause', () => list.push('pause'))
    return list
  })
  const full = () => page.evaluate(() => !!document.fullscreenElement)
  const { x, y } = desktopSurface

  // A second click after the window, even one the system counts as a double-click, is a new click.
  await page.mouse.click(x, y)
  await page.clock.fastForward(650)
  await expect(media).toHaveJSProperty('paused', true)
  await page.mouse.down({ clickCount: 2 })
  await page.mouse.up({ clickCount: 2 })
  await page.clock.fastForward(600)
  await expect(media).toHaveJSProperty('paused', false)
  expect(await full()).toBe(false)

  // A second click inside the window only changes fullscreen, even when the system counts one click.
  await page.mouse.click(x, y)
  await page.clock.fastForward(450)
  await page.mouse.click(x, y)
  await expect.poll(full).toBe(true)
  await page.clock.fastForward(600)
  await expect(media).toHaveJSProperty('paused', false)

  // A triple click stays one fullscreen change.
  await page.mouse.click(x, y, { clickCount: 3 })
  await expect.poll(full).toBe(false)
  await page.clock.fastForward(600)
  await expect(media).toHaveJSProperty('paused', false)
  expect(await full()).toBe(false)
  expect(await events.jsonValue()).toEqual(['pause', 'play'])
})
test('a click resume skips back after a viewer pause, a double-click does not', async ({
  page,
}, testInfo) => {
  test.skip(testInfo.project.name !== 'desktop', 'Mouse playback controls')
  await page.clock.install()
  await mock(page)
  await login(page)
  await page.getByRole('button', { name: 'Account', exact: true }).click()
  await page.getByRole('combobox', { name: 'Skip back on resume', exact: true }).selectOption('4')
  await page.goBack()
  const media = await startPlayer(page)
  const seeks = await media.evaluateHandle((v: HTMLVideoElement) => {
    const list: number[] = []
    v.addEventListener('seeking', () => list.push(v.currentTime))
    return list
  })
  const { x, y } = desktopSurface
  const time = () => media.evaluate((v: HTMLVideoElement) => v.currentTime)
  await page.mouse.click(x, y)
  await page.clock.fastForward(600)
  await expect(media).toHaveJSProperty('paused', true)
  const pausedAt = await time()
  // Fullscreen while paused is no resume.
  const full = () => page.evaluate(() => !!document.fullscreenElement)
  await page.mouse.dblclick(x, y)
  await expect.poll(full).toBe(true)
  await page.clock.fastForward(600)
  await expect(media).toHaveJSProperty('paused', true)
  expect(await seeks.jsonValue()).toEqual([])
  await page.mouse.dblclick(x, y)
  await expect.poll(full).toBe(false)
  await page.clock.fastForward(600)
  await page.mouse.click(x, y)
  await page.clock.fastForward(600)
  await expect(media).toHaveJSProperty('paused', false)
  await expect.poll(() => seeks.evaluate((list) => list.length)).toBe(1)
  expect((await seeks.jsonValue())[0]).toBeCloseTo(pausedAt - 4, 0)
  expect(await page.evaluate(() => !!document.fullscreenElement)).toBe(false)
})
test('media session commands act once and drop a pending video click', async ({ page }, testInfo) => {
  test.skip(testInfo.project.name !== 'desktop', 'Media keys')
  await page.addInitScript(() => {
    const handlers: Record<string, ((details: object) => void) | null> = {}
    Object.assign(window, { mediaHandlers: handlers })
    const session = navigator.mediaSession
    const original = session.setActionHandler.bind(session)
    session.setActionHandler = (action, handler) => {
      handlers[action] = handler as ((details: object) => void) | null
      original(action, handler)
    }
  })
  await page.clock.install()
  await mock(page)
  await login(page)
  const media = await startPlayer(page)
  const command = (action: string, details: object = {}) =>
    page.evaluate(
      ([action, details]) =>
        (window as unknown as { mediaHandlers: Record<string, (d: object) => void> }).mediaHandlers[
          action as string
        ]({ action, ...(details as object) }),
      [action, details] as const,
    )
  const state = () => page.evaluate(() => navigator.mediaSession.playbackState)
  const time = () => media.evaluate((v: HTMLVideoElement) => v.currentTime)
  await command('pause')
  await expect(media).toHaveJSProperty('paused', true)
  await expect.poll(state).toBe('paused')
  await command('pause')
  await expect(media).toHaveJSProperty('paused', true)
  await command('play')
  await expect(media).toHaveJSProperty('paused', false)
  await expect.poll(state).toBe('playing')

  const { x, y } = desktopSurface
  await page.mouse.click(x, y)
  await command('pause')
  await page.clock.fastForward(600)
  await expect(media).toHaveJSProperty('paused', true)
  await page.mouse.click(x, y)
  await command('play')
  await page.clock.fastForward(600)
  await expect(media).toHaveJSProperty('paused', false)

  const before = await time()
  await command('seekforward')
  await expect.poll(time).toBeGreaterThan(before + 25)
  const ahead = await time()
  await command('seekbackward', { seekOffset: 5 })
  await expect.poll(time).toBeLessThan(ahead - 3)
  await command('seekto', { seekTime: 12 })
  await expect.poll(time).toBeLessThan(14)
  await expect(media).toHaveJSProperty('paused', false)
  await command('stop')
  await expect(media).toHaveCount(0)
})
test('held F, Escape and N act once', async ({ page }, testInfo) => {
  test.skip(testInfo.project.name !== 'desktop', 'Keyboard playback controls')
  const app = await mock(page, true)
  await login(page, 'Alex', 'Rivers')
  await page.locator('.feature .primary').click()
  const starts = () => app.reports.filter((r) => r.path === '/Sessions/Playing').length
  await expect.poll(starts).toBe(1)
  const full = () => page.evaluate(() => !!document.fullscreenElement)
  await page.keyboard.down('f')
  await expect.poll(full).toBe(true)
  await page.keyboard.down('f')
  await page.keyboard.down('f')
  await page.keyboard.up('f')
  await page.waitForTimeout(300)
  expect(await full()).toBe(true)

  const options = page.getByRole('button', { name: 'Playback options', exact: true })
  await options.click()
  await expect(options).toHaveAttribute('aria-expanded', 'true')
  await page.keyboard.down('Escape')
  await expect(options).toHaveAttribute('aria-expanded', 'false')
  await page.keyboard.down('Escape')
  await page.keyboard.down('Escape')
  await page.keyboard.up('Escape')
  await page.waitForTimeout(300)
  expect(await full()).toBe(true)
  await expect(page.locator('video')).toHaveCount(1)
  await page.keyboard.press('f')
  await expect.poll(full).toBe(false)

  await page.keyboard.down('n')
  await expect.poll(starts).toBe(2)
  await page.keyboard.down('n')
  await page.keyboard.down('n')
  await page.keyboard.up('n')
  await page.waitForTimeout(1000)
  expect(starts()).toBe(2)
  await expect(page.locator('.player-title span')).toContainText('Chapter 2')
})
test('changing the UI language in settings survives reload without changing the account or tracks', async ({
  page,
}) => {
  const app = await mock(page)
  await login(page)
  await page.locator('.who').click()
  const audio = page.getByRole('combobox', { name: 'Audio language', exact: true })
  await audio.selectOption('de')
  await expect.poll(() => app.profile()?.audio).toBe('de')
  await page.getByRole('combobox', { name: 'Language', exact: true }).selectOption('fr')
  await expect(page.locator('h1')).toHaveText(french.Settings)
  await page.reload()
  await expect(page.locator('.feature h1')).toHaveText('River')
  await expect(page.locator('html')).toHaveAttribute('lang', 'fr')
  await expect(page.locator('.who span')).toHaveText('Alex')
  await page.locator('.who').click()
  await expect(page.locator('h1')).toHaveText(french.Settings)
  await expect(page.getByRole('combobox', { name: french.Language, exact: true })).toHaveValue('fr')
  await expect(page.getByRole('combobox', { name: french['Audio language'], exact: true })).toHaveValue('de')
  expect(app.profile()?.audio).toBe('de')
  expect(app.profile()).not.toHaveProperty('language')
})

test('account theme, language and switching', async ({ page }) => {
  const app = await mock(page)
  await login(page)
  await page.getByRole('button', { name: 'Account', exact: true }).click()
  await page.getByRole('button', { name: 'Purple' }).click()
  await expect.poll(app.theme).toMatchObject({ theme: 'PURPLE' })
  await page.getByRole('combobox', { name: 'Skip backward', exact: true }).selectOption('20')
  await expect.poll(() => app.profile()?.back).toBe('20')
  await page.getByRole('combobox', { name: 'Language', exact: true }).selectOption('de')
  await page.getByRole('button', { name: 'Konto wechseln' }).click()
  await page.locator('[name=name]').fill('Kim')
  await page.getByRole('button', { name: 'Anmelden', exact: true }).click()
  await expect(page.locator('.who span')).toHaveText('Kim')
  await page.getByRole('button', { name: 'Konto', exact: true }).click()
  await expect(page.getByRole('combobox', { name: 'Zurückspringen', exact: true })).toHaveValue('10')
  expect(app.profile('Kim')).toBeUndefined()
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
  const app = await mock(page, true, undefined, [['jpn', 'eng'], ['jpn'], ['jpn', 'deu', 'en-US']])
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
  const language = page.getByRole('combobox', { name: 'Audio language', exact: true })
  await expect(language).toHaveValue('')
  await language.selectOption('ja')
  await page.goBack()
  await resume.click()
  await expect.poll(starts).toEqual([1, 2, 1, 3, 2, 1])
})
test('a Japanese-only episode leaves the next English default intact', async ({ page }) => {
  const app = await mock(page, true, undefined, [['jpn'], ['eng', 'jpn'], ['jpn', 'eng']])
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
test('the second audio language plays in episodes without the first one', async ({ page }) => {
  const app = await mock(page, true, undefined, [
    ['jpn', 'eng'],
    ['jpn', 'eng', 'ger'],
    ['jpn', 'fra'],
  ])
  const starts = () => app.reports.filter((r) => r.path === '/Sessions/Playing').map((r) => r.audio)
  await login(page, 'Alex', 'Rivers')
  await page.getByRole('button', { name: 'Account', exact: true }).click()
  const field = (name: string) => page.getByRole('combobox', { name, exact: true })
  // Server default names no language that could be missing.
  await expect(field('Second audio language')).toHaveCount(0)
  await field('Audio language').selectOption('de')
  await field('Second audio language').selectOption('en')
  await expect.poll(() => app.profile()).toMatchObject({ audio: 'de', audioFallback: 'en' })
  await page.goBack()
  await page.locator('.feature .primary').click()
  await expect.poll(starts).toEqual([2])
  const next = page.getByRole('button', { name: 'Next in queue', exact: true })
  await next.click()
  await expect.poll(starts).toEqual([2, 3])
  // Neither language: the server's choice.
  await next.click()
  await expect.poll(starts).toEqual([2, 3, 1])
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
    tab.evaluate(async () => (await caches.keys()).filter((key) => key.startsWith('chilifin-app-shell-')))
  const next = expect.stringMatching(/^chilifin-app-shell-next-/)
  try {
    await page.goto(url)
    await page.getByRole('button', { name: 'Continue', exact: true }).click()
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
  await page.clock.install()
  const app = await mock(page, true, undefined, [['eng', 'jpn'], ['jpn', 'eng'], ['eng']])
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
    if (n === 1) {
      await expect(page.getByText(/^Starts in \d+ s$/)).toBeVisible()
      await page.clock.fastForward(10_000)
    }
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
test('continue watching prefers the video scene to the folder backdrop', async ({ page }) => {
  await mock(page)
  const recording = {
    ...movie,
    Type: 'Video',
    ImageTags: { Primary: 'scene' },
    ParentBackdropItemId: 'folder',
    ParentBackdropImageTags: ['background'],
  }
  await page.route(origin + '/UserItems/Resume**', (route) =>
    route.fulfill({
      headers: { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': '*' },
      json: { Items: [recording], TotalRecordCount: 1 },
    }),
  )
  await login(page)
  await expect(page.locator('.media-tile .cover img').first()).toHaveAttribute(
    'src',
    /\/m1\/Images\/Primary\?.*tag=scene/,
  )
})
test('a folder without artwork shows its videos in landscape', async ({ page }) => {
  await mock(page)
  await login(page)
  const headers = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': '*' }
  const folder = { Id: 'm1', Type: 'Folder', IsFolder: true, Name: 'Recordings', ImageTags: {} }
  const video = {
    Id: 'v1',
    Type: 'Video',
    Name: 'Live session',
    MediaType: 'Video',
    ImageTags: { Primary: 'scene' },
  }
  await page.route(origin + '/Items/m1*', (route) => route.fulfill({ headers, json: folder }))
  await page.route(origin + '/Items?**', (route) => route.fulfill({ headers, json: { Items: [video] } }))
  await page.route(origin + '/Items/v1*', (route) => route.fulfill({ headers, json: video }))
  await page.route(origin + '/Items/v1/Images/**', (route) =>
    route.fulfill({
      headers,
      contentType: 'image/svg+xml',
      body: '<svg xmlns="http://www.w3.org/2000/svg" width="640" height="360"><rect width="640" height="360" fill="#125772"/></svg>',
    }),
  )
  await page.getByRole('button', { name: 'Details', exact: true }).click()
  const card = page.getByRole('button', { name: 'Live session' })
  await expect(card.locator('.cover')).toHaveCSS('aspect-ratio', '16 / 9')
  await expect(card.locator('img')).toHaveAttribute('src', /\/v1\/Images\/Primary\?.*tag=scene/)
  await expect(page.locator('.detail h1')).toHaveText('Recordings')
  await expect(page.locator('.detail .poster')).toHaveCount(0)
  await card.click()
  await expect(page.locator('.detail h1')).toHaveText('Live session')
  const preview = page.locator('.detail .poster')
  await expect(preview).toBeVisible()
  await expect(preview).toHaveCSS('aspect-ratio', '16 / 9')
  const box = await preview.boundingBox()
  expect(box!.width / box!.height).toBeCloseTo(16 / 9, 2)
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
    { ...movie, Id: 'recording', Type: 'Video', UserData: episode.UserData },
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
  await expect(cards.nth(3).locator('.cover')).toHaveCSS('aspect-ratio', '2 / 3')
  await expect(cards.nth(4).locator('.cover')).toHaveCSS('aspect-ratio', '16 / 9')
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
  await page.getByLabel('Username').fill('Viewer')
  await page.getByRole('combobox').selectOption('de')
  await expect(page.getByRole('alert')).toContainText('Sitzung abgelaufen')
  await expect(page.getByLabel('Benutzername')).toHaveValue('Viewer')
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

test('clean saved library filters before querying and use the shared SD cutoff', async ({ page }) => {
  await mock(page)
  await login(page)
  const waitItems = (matches: (q: URLSearchParams) => boolean) =>
    page.waitForRequest((req) => {
      const { pathname, searchParams } = new URL(req.url())
      return (
        pathname === '/Items' &&
        searchParams.get('parentId') === 'lib' &&
        searchParams.has('includeItemTypes') &&
        matches(searchParams)
      )
    })
  const open = async () => {
    await page.getByRole('button', { name: 'Libraries' }).first().click()
    const loading = waitItems(() => true)
    await page.locator('.grid button').first().click()
    return new URL((await loading).url()).searchParams
  }
  expect((await open()).get('sortBy')).toContain('SortName')
  const sort = page.getByLabel('Sort by')
  const options = await sort.locator('option').allTextContents()
  expect(options).not.toContain('Last episode added')
  expect(options).toContain('Plays')
  const sorted = waitItems((q) => q.getAll('sortBy').join(',').includes('PremiereDate'))
  await sort.selectOption('PremiereDate')
  await sorted
  await page.evaluate(() => {
    const key = Object.keys(localStorage).find((k) => k.startsWith('filters.') && k.endsWith('.lib'))
    if (!key) throw Error('Missing library settings')
    localStorage.setItem(
      key,
      JSON.stringify({ sort: 'Random', desc: true, kind: 'Episode', quality: '8k', year: '20', rating: 7 }),
    )
  })
  const q = await open()
  expect(q.toString()).not.toContain('Random')
  expect(q.toString()).not.toContain('Episode')
  expect(q.get('minCommunityRating')).toBe('7')
  expect(q.get('years')).toBeNull()
  expect(q.get('isHd')).toBeNull()
  await page.getByRole('button', { name: 'Filter', exact: true }).click()
  await expect(page.getByLabel('Year')).toHaveValue('20')
  await expect(sort).toHaveValue('SortName')
  const sd = waitItems((q) => q.get('isHd') === 'false')
  await page.getByLabel('Resolution').selectOption({ label: 'SD' })
  expect(new URL((await sd).url()).searchParams.get('is4K')).toBeNull()
})

test('a hidden preview cannot cover an intro, and auto-skip only runs once', async ({ page }) => {
  const account = new Map([['ChiliFin.Playback/Alex', { commercial: 'auto', 'commercial.changedAt': '123' }]])
  await mock(page, false, account)
  await page.route(origin + '/MediaSegments/m1**', (route) =>
    route.fulfill({
      headers: { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': '*' },
      json: {
        Items: [
          { Id: 'preview', Type: 'Preview', StartTicks: 0, EndTicks: 40e7 },
          { Id: 'intro', Type: 'Intro', StartTicks: 1e7, EndTicks: 20e7 },
          { Id: 'ad', Type: 'Commercial', StartTicks: 25e7, EndTicks: 32e7 },
        ],
      },
    }),
  )
  await login(page)
  const media = await startPlayer(page)
  const time = () => media.evaluate((v: HTMLVideoElement) => v.currentTime)
  const seek = (at: number) =>
    media.evaluate((v: HTMLVideoElement, n) => {
      v.currentTime = n
    }, at)
  await page.keyboard.press('k')
  await expect(media).toHaveJSProperty('paused', true)
  await expect(page.getByRole('button', { name: 'Skip intro' })).toBeVisible()
  await page.keyboard.press('s')
  await expect.poll(time).toBeCloseTo(20, 1)
  await seek(26)
  await expect.poll(time).toBeCloseTo(32, 1)
  await seek(26)
  await page.waitForTimeout(500)
  expect(await time()).toBeCloseTo(26, 1)
  await page.keyboard.press('s')
  expect(await time()).toBeCloseTo(26, 1)
})

test('Escape during the credits dismisses only the card until the title ends', async ({ page }) => {
  const account = new Map([
    [
      'ChiliFin.Playback/Alex',
      { nextWhen: 'credits', 'nextWhen.changedAt': '123', delay: '30', 'delay.changedAt': '123' },
    ],
  ])
  await mock(page, true, account)
  await login(page, 'Alex', 'Rivers')
  const media = await startPlayer(page)
  const card = page.locator('.player-next')
  await media.evaluate((v: HTMLVideoElement) => {
    v.currentTime = 31
  })
  await expect(card).toBeVisible()
  await page.keyboard.press('Escape')
  await expect(card).toHaveCount(0)
  await expect(media).toHaveJSProperty('paused', false)
  await media.evaluate((v: HTMLVideoElement) => {
    v.currentTime = 59.6
  })
  await expect(media).toHaveJSProperty('ended', true)
  await expect(card.getByRole('button', { name: 'Cancel countdown' })).toBeVisible()
})

test('pausing during the credits cancels the countdown for this title, including at the end', async ({
  page,
}) => {
  const account = new Map([
    [
      'ChiliFin.Playback/Alex',
      { nextWhen: 'credits', 'nextWhen.changedAt': '123', delay: '5', 'delay.changedAt': '123' },
    ],
  ])
  await mock(page, true, account)
  await login(page, 'Alex', 'Rivers')
  const media = await startPlayer(page)
  const card = page.locator('.player-next')
  const counting = card.getByRole('button', { name: 'Cancel countdown' })
  await media.evaluate((v: HTMLVideoElement) => {
    v.currentTime = 31
  })
  await expect(counting).toBeVisible()
  await page.keyboard.press('Space')
  await expect(media).toHaveJSProperty('paused', true)
  await expect(counting).toHaveCount(0)
  await expect(card).toContainText('Chapter 2')
  await media.evaluate((v: HTMLVideoElement) => {
    v.currentTime = 29
  })
  await expect(card).toHaveCount(0)
  await media.evaluate((v: HTMLVideoElement) => {
    v.currentTime = 59.4
  })
  await page.keyboard.press('Space')
  await expect(media).toHaveJSProperty('ended', true)
  await expect(card).toContainText('Chapter 2')
  await expect(counting).toHaveCount(0)
  await card.getByRole('button', { name: 'Play now' }).click()
  await expect(page.locator('.player-title span')).toContainText('Chapter 2')
})

test('custom home rows are editable after hiding all titles and persist when reopened', async ({ page }) => {
  await mock(page)
  await login(page)
  const customize = page.getByRole('button', { name: 'Customize home' })
  await customize.click()
  const rows = page.locator('.setting')
  await rows.filter({ hasText: 'Cinema' }).getByLabel('Move up').click()
  await expect(rows.nth(1)).toContainText('Cinema')
  await rows.filter({ hasText: 'Cinema' }).getByLabel('Show or hide').click()
  await rows.filter({ hasText: 'Continue watching' }).getByLabel('Show or hide').click()
  await expect(page.locator('.grid .media-card')).toContainText('Cinema')
  await page.reload()
  await expect(page.locator('.grid .media-card')).toContainText('Cinema')
  await customize.click()
  await expect(rows.nth(1)).toContainText('Cinema')
  await rows.filter({ hasText: 'Continue watching' }).getByLabel('Show or hide').click()
  await expect(page.locator('.feature h1')).toHaveText('River')
})
test('the player asks before adding a subtitle and keeps a paused title across renumbering', async ({
  page,
}) => {
  await mock(page)
  const headers = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': '*' }
  const id = '34500000000000000000000000000009'
  let added = false
  let searches = 0
  let posts = 0
  const version = () => ({
    ...source,
    Id: id,
    MediaStreams: [
      source.MediaStreams[0],
      { ...source.MediaStreams[1], Index: added ? 2 : 1, Title: 'Stereo' },
      {
        Index: added ? 3 : 2,
        Type: 'Subtitle',
        Codec: 'srt',
        Language: 'eng',
        IsExternal: true,
        Title: 'English',
      },
      ...(added
        ? [{ Index: 1, Type: 'Subtitle', Codec: 'srt', Language: 'deu', Title: 'German', IsExternal: true }]
        : []),
    ],
  })
  await page.route(origin + '/Users/Me*', (r) =>
    r.request().method() === 'OPTIONS'
      ? r.fallback()
      : r.fulfill({
          headers,
          json: { Id: 'Alex', Policy: { EnableSubtitleManagement: true, EnableContentDownloading: true } },
        }),
  )
  await page.route(origin + '/Items/m1*', (route) => {
    const req = route.request()
    if (req.method() === 'OPTIONS' || new URL(req.url()).pathname !== '/Items/m1') return route.fallback()
    return route.fulfill({ headers, json: { ...movie, MediaSources: [version()] } })
  })
  await page.route(origin + '/Items/m1/PlaybackInfo*', (route) =>
    route.request().method() === 'OPTIONS'
      ? route.fallback()
      : route.fulfill({ headers, json: { MediaSources: [version()], PlaySessionId: 'ps' } }),
  )
  await page.route(origin + '/Videos/**/Subtitles/**', (route) =>
    route.request().method() === 'OPTIONS'
      ? route.fallback()
      : route.fulfill({
          contentType: 'text/vtt',
          headers,
          body: 'WEBVTT\n\n00:00:00.000 --> 00:01:00.000\nGuten Morgen\n',
        }),
  )
  await page.route(origin + '/Items/' + id + '/RemoteSearch/Subtitles/**', (route) => {
    const req = route.request()
    if (req.method() === 'OPTIONS') return route.fallback()
    if (req.method() === 'GET' && new URL(req.url()).pathname.endsWith('/ger')) {
      searches++
      return route.fulfill({
        headers,
        json: [
          {
            Id: 'id-de',
            Name: 'German version',
            ProviderName: 'Fixture',
            ThreeLetterISOLanguageName: 'ger',
            Format: 'srt',
          },
        ],
      })
    }
    if (req.method() === 'POST' && new URL(req.url()).pathname.endsWith('/id-de')) {
      ++posts
      added = true
      return route.fulfill({ headers, status: 204 })
    }
    return route.fulfill({ headers, status: 400 })
  })
  await login(page)
  await page.locator('.feature .primary').click()
  const player = page.locator('.player'),
    media = player.locator('video')
  await expect(media).toHaveJSProperty('paused', false)
  await page.keyboard.press('k')
  await expect(media).toHaveJSProperty('paused', true)
  const position = await media.evaluate((v: HTMLVideoElement) => v.currentTime)
  const subtitleButton = player.getByRole('button', { name: /^Subtitles ·/ })
  await subtitleButton.click()
  await player.getByRole('button', { name: 'Find subtitles', exact: true }).click()
  const code = player.getByLabel('Language code')
  await expect(code).toBeVisible()
  expect(searches).toBe(0)
  await code.fill('deu')
  await player.getByRole('button', { name: 'Search', exact: true }).click()
  const result = player.getByRole('button', { name: /German version/ })
  await expect(result).toBeVisible()
  expect(searches).toBe(1)
  const add = player.getByRole('button', { name: 'Add and switch on' })
  await expect(add).toBeDisabled()
  await result.click()
  expect(posts).toBe(0)
  await add.click()
  await expect(player.getByText(/German.*is on\./)).toBeVisible()
  expect(posts).toBe(1)
  await expect(subtitleButton).toHaveAccessibleName(/German/)
  await expect(player.getByRole('button', { name: /^Audio tracks ·/ })).toHaveAccessibleName(/English|Stereo/)
  await expect
    .poll(() => media.evaluate((v: HTMLVideoElement) => v.textTracks[0]?.activeCues?.length))
    .toBe(1)
  await expect(media).toHaveJSProperty('paused', true)
  expect(await media.evaluate((v: HTMLVideoElement) => v.currentTime)).toBeCloseTo(position, 0)
})
test('the player explains a missing subtitle permission without starting a search', async ({ page }) => {
  await mock(page)
  const searches: string[] = []
  await page.route(origin + '/Items/*/RemoteSearch/Subtitles/**', (route) => {
    searches.push(route.request().method())
    return route.abort()
  })
  await login(page)
  await page.locator('.feature .primary').click()
  const player = page.locator('.player')
  await player.getByRole('button', { name: /^Subtitles ·/ }).click()
  await player.getByRole('button', { name: 'Find subtitles', exact: true }).click()
  await expect(player.getByText(/This account may not add subtitles/)).toBeVisible()
  await expect(player.getByRole('button', { name: 'Search', exact: true })).toHaveCount(0)
  expect(searches).toEqual([])
})
test('a converted download remembers burned captions on offline restart and removes them with the file', async ({
  page,
  context,
}) => {
  await mock(page)
  const headers = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': '*' }
  const version = {
    ...source,
    MediaStreams: [
      ...source.MediaStreams,
      { Index: 3, Type: 'Subtitle', Codec: 'srt', Language: 'ger', Title: 'German', IsExternal: true },
    ],
  }
  await page.route(origin + '/Items/m1*', (route) =>
    route.request().method() === 'OPTIONS'
      ? route.fallback()
      : route.fulfill({ headers, json: { ...movie, MediaSources: [version] } }),
  )
  let conversion: string[] = []
  await page.route(origin + '/Videos/m1/stream.mp4*', (route) => {
    if (route.request().method() === 'OPTIONS') return route.fallback()
    const params = new URL(route.request().url()).searchParams
    conversion = ['mediaSourceId', 'subtitleStreamIndex', 'subtitleMethod'].map((k) => params.get(k) ?? '')
    return route.fulfill({ contentType: 'video/mp4', headers, body: clip })
  })
  await login(page)
  await page.evaluate(async () => {
    await navigator.serviceWorker.ready
  })
  await page.getByRole('button', { name: 'Details', exact: true }).click()
  await page.getByRole('button', { name: 'Download', exact: true }).click()
  await page.getByLabel('Burn into MP4').selectOption('3')
  await page.getByRole('button', { name: /Smaller · MP4/ }).click()
  await expect(page.getByRole('status')).toHaveText('Saved offline')
  expect(conversion).toEqual(['v1', '3', 'Encode'])
  await context.setOffline(true)
  await page.reload()
  const summary = page.getByText('MP4 720p · Subtitle burned in: German')
  await expect(summary).toBeVisible()
  await page.locator('main .primary').click()
  const player = page.locator('.player')
  const captions = player.getByRole('button', { name: /^Subtitles · German · burned in/ })
  await expect(captions).toBeVisible()
  expect(
    await captions.evaluate((button) => {
      const bounds = button.getBoundingClientRect()
      return Array.from(button.querySelectorAll('span')).every((label) => {
        const row = label.getBoundingClientRect()
        return row.left >= bounds.left && row.right <= bounds.right
      })
    }),
  ).toBe(true)
  await captions.click()
  await expect(player.getByText(/German is burned into this download/)).toBeVisible()
  await expect(player.getByRole('button', { name: 'Off', exact: true })).toHaveCount(0)
  await expect(player.getByRole('button', { name: 'Find subtitles' })).toHaveCount(0)
  await page.keyboard.press('Escape')
  await page.keyboard.press('Escape')
  await page.evaluate(() => localStorage.setItem('chili.language', JSON.stringify('de')))
  await page.reload()
  await expect(page.getByText(/Untertitel eingebrannt: Deutsch/)).toBeVisible()
  await page.locator('main .primary').click()
  const german = player.getByRole('button', { name: /Untertitel · Deutsch · eingebrannt/ })
  await expect(german).toBeVisible()
  await german.click()
  await expect(player.getByText(/Der Untertitel „Deutsch“ ist fest im Video/)).toBeVisible()
  await page.keyboard.press('Escape')
  await page.keyboard.press('Escape')
  await page.evaluate(() => localStorage.setItem('chili.language', JSON.stringify('en')))
  await page.reload()
  page.once('dialog', (d) => d.accept())
  await page.getByRole('button', { name: 'Remove download' }).click()
  await expect(summary).toHaveCount(0)
  await page.reload()
  await expect(page.locator('h1')).toHaveText('Downloads')
  await expect(page.getByRole('button', { name: 'Remove download' })).toHaveCount(0)
})

test('repeated playlist entries keep separate queue positions and restart without leaving fullscreen', async ({
  page,
}, testInfo) => {
  test.skip(testInfo.project.name !== 'desktop', 'Physical keyboard and fullscreen')
  const history = await mock(page)
  const headers = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': '*' }
  const playlist = { ...movie, Id: 'm1', Type: 'Playlist', Name: 'Repeats', MediaType: undefined }
  const entries = ['Stream', 'Stream', 'Lake'].map((Name, i) => ({
    ...movie,
    Id: i === 2 ? 'last' : 'twice',
    Name,
    PlaylistItemId: 'entry' + i,
  }))
  const playlistRoute = (json: unknown) => (route: import('@playwright/test').Route) =>
    route.request().method() === 'OPTIONS' ? route.fallback() : route.fulfill({ headers, json })
  await page.route(origin + '/Items/m1*', playlistRoute(playlist))
  await page.route(origin + '/Playlists/m1/Items*', playlistRoute({ Items: entries, TotalRecordCount: 3 }))
  await login(page)
  await page.getByRole('button', { name: 'Details', exact: true }).click()
  const play = page.getByRole('button', { name: 'Play Stream', exact: true })
  await expect(play).toHaveCount(2)
  await play.first().click()
  const video = page.locator('.player video')
  const playing = () => video.evaluate((v: HTMLVideoElement) => !v.paused && v.readyState >= 2)
  const full = () => page.evaluate(() => !!document.fullscreenElement)
  const starts = () => history.reports.filter((r) => r.path === '/Sessions/Playing').length
  await expect.poll(playing).toBe(true)
  await page.keyboard.press('f')
  await expect.poll(full).toBe(true)
  await page.keyboard.press('ArrowRight')
  const time = () => video.evaluate((v: HTMLVideoElement) => v.currentTime)
  await expect.poll(time).toBeGreaterThan(25)
  await expect.poll(starts).toBe(1)
  await page.keyboard.press('n')
  await expect.poll(starts).toBe(2)
  await expect.poll(playing).toBe(true)
  await expect.poll(time).toBeLessThan(6)
  await expect.poll(full).toBe(true)
  await page.getByRole('button', { name: 'Queue', exact: true }).click()
  const entriesInPlayer = page.locator('.player-panel').getByRole('button', { name: /Stream/ })
  await expect(entriesInPlayer).toHaveCount(2)
  await expect(entriesInPlayer.nth(1)).toContainText('Now playing')
  await entriesInPlayer.first().click()
  await expect.poll(starts).toBe(3)
  await expect.poll(playing).toBe(true)
  await expect.poll(full).toBe(true)
  await page.keyboard.press('p')
  await expect(page.getByRole('button', { name: 'Previous in queue', exact: true })).toHaveCount(0)
  expect(starts()).toBe(3)
})
test('an original keeps the chosen version’s external captions offline and can switch or hide them', async ({
  page,
  context,
}) => {
  await mock(page)
  const headers = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': '*' }
  const main = '87e3873092a3409f9e340fe162033744'
  const other = '661ecc35c81647d8832152e73ce23fa1'
  const track = {
    Type: 'Subtitle',
    IsExternal: true,
    Codec: 'srt',
    Language: 'deu',
    Index: 0,
    Title: 'German',
  }
  const alternate = {
    ...source,
    Name: 'Theatrical',
    Id: other,
    DefaultAudioStreamIndex: 4,
    DefaultSubtitleStreamIndex: 0,
    MediaStreams: [
      track,
      { ...track, Index: 1, Language: 'fra', Title: 'French' },
      { ...track, Index: 2, Language: 'spa', Title: 'Damaged' },
      ...source.MediaStreams.map((s, i) => ({ ...s, Index: i + 3 })),
    ],
  }
  await page.route(origin + '/Items/m1*', (route) =>
    route.request().method() === 'OPTIONS'
      ? route.fallback()
      : route.fulfill({
          headers,
          json: { ...movie, MediaSources: [{ ...source, Id: main, Name: 'Extended' }, alternate] },
        }),
  )
  const requests: string[] = []
  await page.route(origin + '/Videos/**/Subtitles/**', (route) => {
    if (route.request().method() !== 'GET') return route.fallback()
    const path = new URL(route.request().url()).pathname
    requests.push(path)
    if (!path.includes(other) || path.includes('/Subtitles/2/'))
      return route.fulfill({ status: 404, headers })
    const caption = path.includes('/Subtitles/0/') ? 'Hallo' : 'Bonjour'
    return route.fulfill({
      headers,
      contentType: 'text/vtt',
      body: 'WEBVTT\n\n00:00:00.000 --> 00:01:00.000\n' + caption + '\n',
    })
  })
  await login(page)
  await page.evaluate(async () => {
    await navigator.serviceWorker.ready
  })
  await page.getByRole('button', { name: 'Details', exact: true }).click()
  await page.getByRole('combobox', { name: 'Version', exact: true }).selectOption(other)
  await page.getByRole('button', { name: 'Download', exact: true }).click()
  await page.getByRole('button', { name: 'Original', exact: true }).click()
  await expect(page.getByRole('status')).toHaveText('Saved offline')
  expect(requests.map((p) => p.match(/Subtitles\/(\d+)/)?.[1]).sort()).toEqual(['0', '1', '2'])
  expect(requests.every((p) => p.includes(other))).toBe(true)
  await context.setOffline(true)
  await page.reload()
  await expect(page.locator('h1')).toHaveText('Downloads')
  await page.locator('main .primary').click()
  const player = page.locator('.player')
  const visible = () =>
    player.locator('video').evaluate((v: HTMLVideoElement) =>
      Array.from(v.textTracks)
        .filter((t) => t.mode === 'showing')
        .flatMap((t) => Array.from(t.activeCues ?? [], (c) => (c as VTTCue).text)),
    )
  await expect.poll(visible).toEqual(['Hallo'])
  await player.getByRole('button', { name: /^Subtitles ·/ }).click()
  await expect(player.getByRole('button', { name: /Damaged/ })).toHaveCount(0)
  await player.getByRole('button', { name: /French/ }).click()
  await expect.poll(visible).toEqual(['Bonjour'])
  await player.getByRole('button', { name: /^Subtitles ·/ }).click()
  await player.getByRole('button', { name: 'Off', exact: true }).click()
  await expect.poll(visible).toEqual([])
  await page.keyboard.press('Escape')
  await page.locator('main .primary').click()
  await expect.poll(visible).toEqual(['Hallo'])
  expect(requests).toHaveLength(3)
})

test('another address can recover its offline film and position with the new PIN', async ({
  page,
  context,
}, info) => {
  const alias = 'http://127.0.0.1:61996'
  await mock(page)
  await mock(page, false, undefined, undefined, alias)
  await login(page)
  await page.evaluate(async () => {
    await navigator.serviceWorker.ready
  })
  const button = (name: string) => page.getByRole('button', { name, exact: true })
  const pin = page.locator('input[name=pin]')
  const accounts = () =>
    page.evaluate(() =>
      JSON.parse(localStorage.getItem('chili.accounts') ?? '[]').map(
        (a: { server: string; token: string; lock: unknown }) => [a.server, !!a.token, !!a.lock],
      ),
    )
  await button('Details').click()
  await button('Download').click()
  await button('Original').click()
  await expect(page.getByRole('status')).toHaveText('Saved offline')
  await page.locator('.who').click()
  const signIn = async (address: string) => {
    await button('Switch account').click()
    await page.getByLabel('Jellyfin Server').fill(address)
    await page.locator('[name=name]').fill('Alex')
    await button('Sign in').click()
  }
  await signIn(alias)
  await page.locator('.who').click()
  await page.getByText('Local PIN', { exact: true }).click()
  const save = async (value: string) => {
    await pin.fill(value)
    await page.locator('input[name=repeat]').fill(value)
    await button('Save PIN').click()
  }
  await save('1234')
  await expect(page.locator('[name=current-pin]')).toBeVisible()
  await page.locator('[name=current-pin]').fill('1234')
  await save('4567')
  await expect(page.locator('[name=current-pin]')).toHaveValue('')
  await expect.poll(accounts).toEqual([
    [origin, false, true],
    [alias, false, true],
  ])
  await save('8901')
  await expect(page.getByRole('alert')).toContainText(origin)
  await info.attach('warning', { body: await page.screenshot(), contentType: 'image/png' })
  await page.getByRole('alert').getByText('Back', { exact: true }).click()
  expect(await accounts()).toHaveLength(2)
  await save('8901')
  await button('Remove and continue').click()
  await expect.poll(accounts).toEqual([[alias, false, true]])
  await signIn(origin)
  await pin.fill('4567')
  await button('Save sign-in').click()
  await expect(page.getByRole('alert')).toBeVisible()
  await info.attach('protected', { body: await page.screenshot(), contentType: 'image/png' })
  await pin.fill('8901')
  await button('Save sign-in').click()
  await expect(page.locator('.feature h1')).toHaveText('River')
  await expect.poll(accounts).toEqual([
    [alias, false, true],
    [origin, false, true],
  ])
  await context.setOffline(true)
  await page.reload()
  await page.locator('.saved button').filter({ hasText: '61997' }).click()
  await pin.fill('8901')
  await button('Unlock').click()
  await expect(page.locator('h1')).toHaveText('Downloads')
  await page.locator('main .primary').click()
  await expect
    .poll(() => page.locator('video').evaluate((v: HTMLVideoElement) => v.currentTime))
    .toBeGreaterThan(7.1)
})

test('home removal clears resume and remembers Next up across reloads', async ({ page }, info) => {
  const prefs: Accounts = new Map([['ChiliFin/Alex', { other: 'kept' }]])
  await mock(page, false, prefs)
  const writes: string[] = []
  const episode = {
    ...movie,
    Id: 's0',
    Type: 'Episode',
    SeriesName: 'Rivers',
    SeriesId: '1234567890abcdef1234567890abcdef',
  }
  const headers = {
    'Access-Control-Allow-Origin': '*',
    'Access-Control-Allow-Headers': '*',
    'Access-Control-Allow-Methods': 'GET,POST,OPTIONS,DELETE,PUT',
  }
  await page.route(origin + '/Shows/NextUp**', (route) =>
    route.fulfill({ headers, json: { Items: [episode] } }),
  )
  await page.route(origin + '/UserItems/m1/UserData**', (route) => {
    const req = route.request()
    if (req.method() !== 'POST') return route.fallback()
    expect(req.postDataJSON()).toEqual({ PlaybackPositionTicks: 0 })
    writes.push(req.method() + ' ' + new URL(req.url()).pathname)
    return route.fulfill({ headers, json: { PlaybackPositionTicks: 0, Played: false } })
  })
  await page.route(origin + '/UserPlayedItems/**', (route) => {
    if (route.request().method() === 'OPTIONS') return route.fallback()
    writes.push(route.request().method() + ' ' + new URL(route.request().url()).pathname)
    return route.fulfill({ headers, json: { PlaybackPositionTicks: 0, Played: false } })
  })
  await page.route(origin + '/UserItems/Resume**', (route) =>
    writes.length ? route.fulfill({ headers, json: { Items: [] } }) : route.fallback(),
  )
  await login(page)
  const reset = page.getByRole('button', { name: /Remove from Continue watching/ })
  const hide = page.getByRole('button', { name: /Remove series from Next up/ })
  await expect(hide).toBeVisible()
  await info.attach('rows', { body: await page.screenshot({ fullPage: true }), contentType: 'image/png' })
  page.once('dialog', (d) => d.dismiss())
  await reset.click()
  expect(writes).toEqual([])
  page.on('dialog', (d) => d.accept())
  await reset.click()
  await expect(reset).toHaveCount(0)
  await hide.click()
  await expect(hide).toHaveCount(0)
  expect(writes).toEqual(['POST /UserItems/m1/UserData', 'DELETE /UserPlayedItems/s0'])
  expect(prefs.get('ChiliFin/Alex')?.other).toBe('kept')
  expect(prefs.get('ChiliFin/Alex')?.removeNextUp).toContain('12345678-90ab-cdef-1234-567890abcdef')
  await page.reload()
  await expect(page.locator('.feature h1')).toHaveText('River')
  await expect(hide).toHaveCount(0)
  // Another episode was watched. The new next episode still has no last-played date.
  await page.route(origin + '/Items?**', (route) => {
    if (new URL(route.request().url()).searchParams.get('parentId') !== episode.SeriesId)
      return route.fallback()
    return route.fulfill({
      headers,
      json: { Items: [{ Id: 'previous', UserData: { LastPlayedDate: '2099-01-01T10:00:00Z' } }] },
    })
  })
  await page.reload()
  await expect(hide).toBeVisible()
})

test('playlist moves a specific occurrence only in original order', async ({ page }, info) => {
  await mock(page)
  const headers = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': '*' }
  const entries = ['Stream', 'Stream', 'Lake'].map((Name, i) => ({
    ...movie,
    Id: i === 2 ? 'last' : 'twice',
    Name,
    PlaylistItemId: 'entry' + i,
  }))
  const writes: string[] = []
  await page.route(origin + '/Items/m1*', (route) =>
    route.request().method() === 'OPTIONS'
      ? route.fallback()
      : route.fulfill({
          headers,
          json: { ...movie, Type: 'Playlist', Name: 'Repeats', MediaType: undefined },
        }),
  )
  await page.route(origin + '/Playlists/m1/Items**', async (route) => {
    const req = route.request()
    if (req.method() === 'OPTIONS') return route.fallback()
    if (req.method() === 'POST') {
      writes.push(new URL(req.url()).pathname)
      entries.push(entries.splice(1, 1)[0])
      return route.fulfill({ headers, status: 204 })
    }
    await route.fulfill({ headers, json: { Items: entries, TotalRecordCount: 3 } })
  })
  await login(page)
  await page.getByRole('button', { name: 'Details', exact: true }).click()
  const down = page.getByRole('button', { name: 'Move down · Stream' })
  await expect(down).toHaveCount(2)
  await info.attach('playlist', { body: await page.screenshot({ fullPage: true }), contentType: 'image/png' })
  const filter = page.getByPlaceholder('Filter playlist')
  await filter.fill('Stream')
  await expect(down).toHaveCount(0)
  await filter.fill('')
  await page.locator('.detail select').last().selectOption('reverse')
  await expect(down).toHaveCount(0)
  await page.locator('.detail select').last().selectOption('original')
  await down.last().click()
  await expect(page.locator('.chapter .entry').nth(1)).toContainText('Lake')
  expect(writes).toEqual(['/Playlists/m1/Items/entry1/Move/2'])
  entries[0].PlaylistItemId = entries[2].PlaylistItemId
  await page.reload()
  await page.getByRole('button', { name: 'Details', exact: true }).click()
  await expect(page.locator('.chapter .entry')).toHaveCount(3)
  await expect(down).toHaveCount(0)
})

test('home videos show channels once and play a recording directly with details still accessible', async ({
  page,
}, info) => {
  await mock(page)
  const headers = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': '*' }
  const channel = { Id: 'ch', Type: 'Folder', Name: 'Channel', IsFolder: true }
  const album = { Id: 'al', Type: 'PhotoAlbum', Name: 'Album', IsFolder: true }
  const video = { ...movie, Type: 'Video', Name: 'Stream', IsFolder: false }
  await page.route(origin + '/Items/lib*', (route) =>
    route.fulfill({ headers, json: { ...library, CollectionType: 'homevideos' } }),
  )
  await page.route(/\/Items\/m1(\?.*)?$/, (route) =>
    route.fulfill({
      headers,
      json: {
        ...video,
        MediaSources: [source],
        Chapters: [
          { StartPositionTicks: 0, Name: 'Estuary', ImageTag: 'frame' },
          { StartPositionTicks: 30e7 },
        ],
      },
    }),
  )
  await page.route(origin + '/Items/ch*', (route) => route.fulfill({ headers, json: channel }))
  await page.route(origin + '/Items/al*', (route) => route.fulfill({ headers, json: album }))
  await page.route(origin + '/Items?**', (route) => {
    const params = new URL(route.request().url()).searchParams
    const types = params.getAll('includeItemTypes')
    const root = params.get('parentId') === 'lib'
    const entries = root ? [channel, album] : []
    if (!root || params.get('recursive') !== 'false') entries.push(video)
    const Items = entries.filter((entry) => !types.length || types.includes(entry.Type))
    return route.fulfill({ headers, json: { Items, TotalRecordCount: Items.length } })
  })
  await login(page)
  await page.getByRole('button', { name: 'Libraries' }).first().click()
  await page.locator('.grid .media-card').first().click()
  await expect(page.locator('.grid .media-card')).toHaveText(['Channel', 'Album'])
  for (const folder of ['Channel', 'Album']) {
    await page.getByRole('button', { name: 'Details · ' + folder }).click()
    await expect(page.getByRole('heading', { name: folder, level: 1 })).toBeVisible()
    await expect(page.getByRole('button', { name: 'Favorite', exact: true })).toBeVisible()
    await expect(page.getByRole('button', { name: 'Mark watched' })).toBeVisible()
    await page.goBack()
  }
  await page.getByRole('button', { name: 'Album', exact: true }).click()
  await expect(page.locator('.catalog h1')).toHaveText('Album')
  await expect(page.getByRole('button', { name: 'Resume · Stream' })).toBeVisible()
  await page.goBack()
  await page.getByRole('button', { name: 'Filter', exact: true }).click()
  const watched = page.getByLabel('Watched state')
  await watched.selectOption('no')
  await expect(page.locator('.grid .media-card strong')).toHaveText(['Stream'])
  await watched.selectOption('')
  await page.getByRole('button', { name: 'Channel', exact: true }).click()
  await expect(page.locator('.catalog h1')).toHaveText('Channel')
  await page.getByLabel('Sort by').selectOption('DateCreated')
  const play = page.getByRole('button', { name: 'Resume · Stream' })
  await expect(play).toBeVisible()
  await info.attach('channel', { body: await page.screenshot({ fullPage: true }), contentType: 'image/png' })
  await play.click()
  await expect
    .poll(() => page.locator('video').evaluate((v: HTMLVideoElement) => v.currentTime))
    .toBeGreaterThan(7.2)
  await page.keyboard.press('Escape')
  await page.getByRole('button', { name: 'Details · Stream' }).click()
  await expect(page.locator('.summary h1')).toHaveText('Stream')
  const chapters = page.locator('.video-chapters')
  await expect(chapters.locator('img')).toHaveAttribute('src', /Images\/Chapter\/0/)
  await expect(chapters.locator('button[aria-current]')).toContainText('Estuary')
  await info.attach('details', { body: await page.screenshot({ fullPage: true }), contentType: 'image/png' })
  await chapters.getByRole('button', { name: /0:30.*Chapter 2/ }).click()
  await expect
    .poll(() => page.locator('video').evaluate((v: HTMLVideoElement) => v.currentTime))
    .toBeGreaterThan(30)
})

test('home list persists and a watched recording can be removed from another tab', async ({
  page,
  context,
}, info) => {
  const headers = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': '*' }
  let removed = false
  const recording = {
    ...movie,
    Type: 'Video',
    Name: 'Past stream',
    UserData: { ...movie.UserData, Played: true, IsFavorite: true },
  }
  const remaining = { ...movie, Id: 'm2' }
  async function setup(tab: Page) {
    await mock(tab)
    await tab.route(origin + '/UserItems/Resume**', (route) =>
      route.fulfill({ headers, json: { Items: removed ? [remaining] : [recording, remaining] } }),
    )
    await tab.route(origin + '/UserItems/m1/UserData**', (route) => {
      const req = route.request()
      if (req.method() !== 'POST') return route.fallback()
      expect(req.postDataJSON()).toEqual({ PlaybackPositionTicks: 0 })
      removed = true
      return route.fulfill({ headers, json: { ...recording.UserData, PlaybackPositionTicks: 0 } })
    })
  }
  await setup(page)
  await login(page, 'Alex', 'Past stream')
  await page.getByRole('button', { name: 'List', exact: true }).click()
  const cards = page.locator('.shelf-list').first().locator('.media-card')
  await expect(cards).toHaveCount(2)
  await cards.first().press('ArrowDown')
  await expect(cards.last()).toBeFocused()
  await expect(page.locator('.shelf .strip')).toHaveCount(0)
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  await info.attach('home-list', {
    body: await page.screenshot({ fullPage: true }),
    contentType: 'image/png',
  })
  const other = await context.newPage()
  await setup(other)
  await other.goto('/')
  await expect(other.locator('.shelf-list').first()).toBeVisible()
  await other.locator('.shelf').first().getByRole('button', { name: 'See all' }).click()
  other.once('dialog', (d) => d.accept())
  await other.getByRole('button', { name: /Remove from Continue watching · Past stream/ }).click()
  await expect(other.getByText('Past stream')).toHaveCount(0)
  await expect(page.locator('.feature h1')).toHaveText('River')
  await page.getByRole('button', { name: 'Rows', exact: true }).click()
  await expect(page.locator('.strip').first()).toBeVisible()
})

test('home in another tab picks up a late stop after its initial load', async ({ page, context }) => {
  await mock(page)
  let release!: () => void
  const delayed = new Promise<void>((resolve) => {
    release = resolve
  })
  let stopped = false
  await page.route(origin + '/Sessions/Playing/Stopped**', async (route) => {
    if (route.request().method() === 'POST') {
      await delayed
      stopped = true
    }
    await route.fallback()
  })
  await login(page)
  await page.locator('.feature .primary').click()
  await expect
    .poll(() => page.locator('video').evaluate((v: HTMLVideoElement) => v.currentTime))
    .toBeGreaterThan(7.2)
  const home = await context.newPage()
  await mock(home)
  await home.route(origin + '/UserItems/Resume**', (route) =>
    stopped
      ? route.fallback()
      : route.fulfill({
          headers: { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': '*' },
          json: { Items: [] },
        }),
  )
  await home.goto('/')
  await expect(home.locator('.feature small')).toHaveText('Recently added in Cinema')
  const stop = page.waitForRequest(
    (r) => r.method() === 'POST' && r.url().includes('/Sessions/Playing/Stopped'),
  )
  await page.keyboard.press('Escape')
  await stop
  await home.bringToFront()
  release()
  await expect(home.locator('.feature small')).toHaveText('Continue watching')
})

test('native back and forward traverse tabs, details and branched history', async ({ page }) => {
  await mock(page)
  await login(page)
  const back = page.getByRole('button', { name: 'Back', exact: true })
  const tab = (name: string) => page.locator('.rail nav, nav.dock').getByRole('button', { name, exact: true })
  const home = page.locator('.feature h1')
  const libraries = page.locator('.grid .media-card').filter({ hasText: 'Cinema' })
  const cinema = page.locator('.catalog h1').filter({ hasText: 'Cinema' })
  const detail = page.locator('.summary h1').filter({ hasText: 'River' })
  const account = page.getByRole('button', { name: 'Switch account', exact: true })

  await tab('Libraries').click()
  // Make even the one-library fixture tall enough to scroll.
  await expect(libraries).toBeVisible()
  await page.addStyleTag({ content: 'main { min-height: 200vh }' })
  await page.evaluate(() => window.scrollTo(0, 200))
  await expect.poll(() => page.evaluate(() => window.scrollY)).toBeGreaterThan(0)
  await tab('Libraries').click() // Reselecting a tab should not cost an extra Back.
  await expect.poll(() => page.evaluate(() => window.scrollY)).toBe(0)
  await libraries.click()
  await page.locator('.grid .media-card').filter({ hasText: 'River' }).click()
  await expect(detail).toBeVisible()
  await page.getByRole('button', { name: 'Account', exact: true }).click()
  await expect(account).toBeVisible()

  for (const target of [detail, cinema, libraries, home]) {
    await page.goBack()
    await expect(target).toBeVisible()
  }
  await expect(back).toHaveCount(0)
  for (const target of [libraries, cinema, detail, account]) {
    await page.goForward()
    await expect(target).toBeVisible()
    await expect(back).toBeVisible()
  }

  await page.goBack()
  await expect(detail).toBeVisible()
  await page.locator('.search-link').click()
  await expect(tab('Search')).toHaveAttribute('aria-current', 'page')
  await page.goForward()
  await expect(tab('Search')).toHaveAttribute('aria-current', 'page')
  await page.goBack()
  await expect(detail).toBeVisible()
  await page.goForward()
  await expect(page.locator('main input').first()).toBeVisible()
})
