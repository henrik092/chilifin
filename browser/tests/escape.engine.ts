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
  return {
    url: 'http://127.0.0.1:' + address.port,
    stop() {
      server.close()
      server.closeAllConnections()
    },
  }
}

// Chromium under Playwright hands Escape to the page even in fullscreen (app.spec.ts checks that
// order). Real browsers end DOM fullscreen themselves and keep the key from the page. Whatever the
// engine does, one Escape must take away exactly one layer: menu, fullscreen or player.
test('each Escape in fullscreen with an open menu removes exactly one layer', async ({
  page,
  browserName,
}) => {
  const types: Record<string, string> = { js: 'text/javascript', css: 'text/css', svg: 'image/svg+xml' }
  const files = new Set(['index.html', 'icon.svg', 'manifest.webmanifest'])
  readdirSync('dist/assets').forEach((file) => files.add('assets/' + file))
  const web = await serve((req, res) => {
    const path = req.url === '/' ? 'index.html' : req.url!.slice(1)
    if (!files.has(path)) return void res.writeHead(404).end()
    res
      .writeHead(200, {
        'Content-Type': types[path.split('.').pop()!] ?? 'text/html',
        'Cache-Control': 'no-store',
      })
      .end(readFileSync('dist/' + path))
  })
  const api = await serve((req, res) => {
    const path = new URL(req.url!, web.url).pathname
    res.setHeader('Access-Control-Allow-Origin', web.url)
    res.setHeader('Access-Control-Allow-Headers', 'authorization,content-type,accept,accept-language,range')
    res.setHeader('Access-Control-Allow-Methods', 'GET,POST,OPTIONS,PUT,DELETE')
    if (req.method === 'OPTIONS') return void res.writeHead(204).end()
    if (path.endsWith('/stream')) {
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
      json = { AccessToken: 'fixture', ServerId: 'fake', User: { Id: 'Alex', Name: 'Alex', Policy: {} } }
    if (path.includes('Resume')) json = { Items: [movie] }
    if (path.endsWith('PlaybackInfo')) json = { MediaSources: [source], PlaySessionId: 'ps' }
    res.writeHead(200, { 'Content-Type': 'application/json' }).end(JSON.stringify(json))
  })
  try {
    await page.goto(web.url)
    await page.getByLabel('Jellyfin Server').fill(api.url)
    await page.locator('[name=name]').fill('Alex')
    await page.locator('form button.primary').click()
    await page.locator('.feature .primary').click()
    const media = page.locator('video')
    await expect.poll(() => media.evaluate((v: HTMLVideoElement) => v.currentTime)).toBeGreaterThan(7.2)
    await page.keyboard.press('f')
    const full = () => page.evaluate(() => !!document.fullscreenElement)
    const entered = await expect
      .poll(full)
      .toBe(true)
      .then(
        () => true,
        () => false,
      )
    test.skip(!entered, `${browserName} offers no DOM fullscreen here`)
    const options = page.getByRole('button', { name: 'Playback options', exact: true })
    await options.click()
    await expect(options).toHaveAttribute('aria-expanded', 'true')
    const layers = async () =>
      ((await options.count()) && (await options.getAttribute('aria-expanded')) === 'true' ? 1 : 0) +
      ((await full()) ? 1 : 0) +
      (await media.count())
    expect(await layers()).toBe(3)
    const order: string[] = []
    for (const left of [2, 1, 0]) {
      const menu = (await options.getAttribute('aria-expanded')) === 'true'
      const fullscreen = await full()
      await page.keyboard.press('Escape')
      await expect.poll(layers).toBe(left)
      // Give a late key or fullscreen event the chance to take a second layer.
      await page.waitForTimeout(500)
      expect(await layers()).toBe(left)
      if (left > 0) {
        if (menu && (await options.getAttribute('aria-expanded')) === 'false') order.push('menu')
        else if (fullscreen && !(await full())) order.push('fullscreen')
      } else order.push('player')
    }
    if (browserName === 'firefox') expect(order).toEqual(['fullscreen', 'menu', 'player'])
    else expect(order.at(-1)).toBe('player')
  } finally {
    web.stop()
    api.stop()
  }
})
