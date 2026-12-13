import { test, expect } from '@playwright/test'
import { createServer, type RequestListener } from 'node:http'
import { readFileSync, readdirSync } from 'node:fs'
import { once } from 'node:events'
import { movie, source, clip } from './fixture'

async function serve(handle: RequestListener) {
  const server = createServer(handle).listen(0, '127.0.0.1')
  await once(server, 'listening')
  const address = server.address()
  if (!address || typeof address === 'string') throw Error('Missing local address')
  let closed = false
  return {
    url: 'http://127.0.0.1:' + address.port,
    stop() {
      if (closed) return
      closed = true
      server.close()
      server.closeAllConnections()
    },
  }
}

test('cross-origin reports and offline restart with both servers stopped', async ({ page }) => {
  const reports: string[] = []
  const files = new Set([
    'index.html',
    'icon.svg',
    'sw.js',
    'manifest.webmanifest',
    ...readdirSync('dist/assets').map((i) => 'assets/' + i),
  ])
  const web = await serve((req, res) => {
    const path = req.url === '/' ? 'index.html' : req.url!.slice(1)
    if (!files.has(path)) {
      res.writeHead(404).end()
      return
    }
    const type = path.endsWith('.js')
      ? 'text/javascript'
      : path.endsWith('.css')
        ? 'text/css'
        : path.endsWith('.svg')
          ? 'image/svg+xml'
          : 'text/html'
    res
      .writeHead(200, { 'Content-Type': type, 'Cache-Control': 'no-store' })
      .end(readFileSync('dist/' + path))
  })
  const api = await serve((req, res) => {
    const path = new URL(req.url!, web.url).pathname
    res.setHeader('Access-Control-Allow-Origin', web.url)
    res.setHeader('Access-Control-Allow-Headers', 'authorization,content-type,accept,accept-language,range')
    res.setHeader('Access-Control-Allow-Methods', 'GET,POST,OPTIONS,PUT,DELETE')
    if (req.method === 'OPTIONS') {
      res.writeHead(204).end()
      return
    }
    if (path.endsWith('/stream') || path.endsWith('/Download')) {
      const range = req.headers.range
      const start = Number(range?.match(/bytes=(\d+)/)?.[1] ?? 0)
      const end = Math.min(clip.length - 1, Number(range?.match(/-(\d+)/)?.[1] ?? clip.length - 1))
      if (range) res.setHeader('Content-Range', 'bytes ' + start + '-' + end + '/' + clip.length)
      res
        .writeHead(range ? 206 : 200, {
          'Content-Type': 'video/mp4',
          'Content-Length': end - start + 1,
          'Accept-Ranges': 'bytes',
        })
        .end(clip.subarray(start, end + 1))
      return
    }
    let json: unknown = { Items: [] }
    if (path.endsWith('LocalTrailers') || path === '/Sessions') json = []
    if (path.endsWith('/Items/m1')) json = movie
    if (path.endsWith('/UserData')) json = movie.UserData
    if (path.endsWith('AuthenticateByName'))
      json = {
        AccessToken: 'fixture',
        ServerId: 'fake',
        User: { Id: 'Alex', Name: 'Alex', Policy: { EnableContentDownloading: true } },
      }
    if (path.includes('Resume')) json = { Items: [movie] }
    if (path.endsWith('PlaybackInfo')) json = { MediaSources: [source], PlaySessionId: 'ps' }
    if (path.startsWith('/Sessions/Playing')) reports.push(path)
    res.writeHead(200, { 'Content-Type': 'application/json' }).end(JSON.stringify(json))
  })
  try {
    await page.goto(web.url)
    await page.getByLabel('Jellyfin Server').fill(api.url)
    await page.locator('[name=name]').fill('Alex')
    await page.locator('form button.primary').click()
    await page.locator('.feature .primary').click()
    const playing = () =>
      page.waitForFunction(() => {
        const v = document.querySelector('video')
        return v && v.currentTime > 7.5 && v.videoWidth > 0 && !v.paused
      })
    await playing()
    const surface = page.locator('.player-touch')
    const video = page.locator('video')
    const fullscreen = () =>
      page.evaluate(() => document.fullscreenElement?.classList.contains('player') ?? false)
    const events = await video.evaluateHandle((v) => {
      const changes: string[] = []
      v.addEventListener('play', () => changes.push('play'))
      v.addEventListener('pause', () => changes.push('pause'))
      return changes
    })
    for (const paused of [true, false]) {
      await surface.click()
      await expect(video).toHaveJSProperty('paused', paused)
      for (const target of [true, false]) {
        await surface.dblclick()
        await expect.poll(fullscreen).toBe(target)
        // Wait beyond the single-click window to also catch delayed play/pause events.
        await page.waitForTimeout(600)
        await expect(video).toHaveJSProperty('paused', paused)
        expect(await events.jsonValue()).toEqual(paused ? ['pause'] : ['pause', 'play'])
      }
    }
    await playing()
    await page.keyboard.press('Escape')
    await expect.poll(() => reports.at(-1)).toBe('/Sessions/Playing/Stopped')
    expect(reports).toContain('/Sessions/Playing/Progress')
    expect(reports[0]).toBe('/Sessions/Playing')
    await page.evaluate(async () => {
      await navigator.serviceWorker.ready
    })
    await page.getByRole('button', { name: 'Details', exact: true }).click()
    await page.getByRole('button', { name: 'Download', exact: true }).click()
    await page.getByRole('button', { name: 'Original', exact: true }).click()
    await expect(page.getByRole('status')).toHaveText('Saved offline')
    web.stop()
    api.stop()
    await page.reload()
    await page.locator('.rail').getByText('Downloads', { exact: true }).click()
    await page.locator('main .primary').click()
    await playing()
    await page.keyboard.press('Escape')
    page.on('dialog', (dialog) => dialog.accept())
    await page.getByRole('button', { name: 'Remove download' }).click()
    await expect(page.getByText('Choose Download on a movie or episode page.')).toBeVisible()
  } finally {
    web.stop()
    api.stop()
  }
})
