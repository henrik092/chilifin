import { test, expect, chromium, firefox, webkit, type BrowserContext, type Page } from '@playwright/test'
import { createServer } from 'node:http'
import { readFileSync } from 'node:fs'
import { once } from 'node:events'

// Runs the real worker.js against a tiny synthetic site on loopback, so no build is needed.
const template = readFileSync('worker.js', 'utf8')
const shell = (build: number) => 'chilifin-app-shell-build-' + build

// Reproduce the cleanup in the already deployed worker. The new worker cannot change it.
const legacyWorker = `
const name = 'chilifin-shell-build-1'
self.oninstall = e => e.waitUntil(caches.open(name).then(c => c.addAll(['/index.html', '/assets/app-1.js'])))
self.onactivate = e => e.waitUntil(self.clients.claim())
self.onfetch = e => {
  e.waitUntil((async () => {
    if ((await self.clients.matchAll({ includeUncontrolled: true })).length) return
    for (const key of await caches.keys()) if (key.startsWith('chilifin-shell-') && key !== name) await caches.delete(key)
  })())
}
`

async function site(legacy = false) {
  const state = { build: 1, offline: false, slow: '', requests: [] as string[] }
  let release = () => {}
  let held = new Promise<void>((resolve) => (release = resolve))
  const server = createServer(async (req, res) => {
    const path = req.url === '/' ? '/index.html' : req.url!
    state.requests.push(path)
    if (state.offline) {
      req.socket.destroy()
      return
    }
    const build = state.build
    if (path === state.slow) await held
    if (path === '/index.html') {
      const page = `<!doctype html><title>Build ${build}</title><script>navigator.serviceWorker.register('/sw.js')</script>`
      res.writeHead(200, { 'Content-Type': 'text/html', 'Cache-Control': 'no-cache' }).end(page)
    } else if (path === '/sw.js') {
      const assets = ['/index.html', `/assets/app-${build}.js`, `/assets/late-${build}.js`]
      const body =
        legacy && build === 1
          ? legacyWorker
          : template.replace('BUILD_ID', 'build-' + build).replace('/*ASSETS*/', JSON.stringify(assets))
      res.writeHead(200, { 'Content-Type': 'text/javascript', 'Cache-Control': 'no-cache' }).end(body)
    } else if (/^\/assets\/(app|late)-\d+\.js$/.test(path)) {
      res.writeHead(200, { 'Content-Type': 'text/javascript' }).end('// ' + path)
    } else res.writeHead(404).end()
  }).listen(0, '127.0.0.1')
  await once(server, 'listening')
  const address = server.address()
  if (!address || typeof address === 'string') throw Error('Missing local address')
  return {
    url: 'http://127.0.0.1:' + address.port,
    state,
    // Holds one file of the next install until release() is called.
    hold(path: string) {
      state.slow = path
      held = new Promise<void>((resolve) => (release = resolve))
    },
    release: () => release(),
    stop() {
      release()
      server.close()
      server.closeAllConnections()
    },
  }
}

const shells = (tab: Page) =>
  tab.evaluate(async () =>
    (await caches.keys())
      .filter((key) => /^chilifin-(app-)?shell-/.test(key))
      .map((key) => key.split(':')[0]),
  )
// The newest worker controls the tab and nothing is installing or waiting.
const settled = (tab: Page) =>
  tab.evaluate(async () => {
    const worker = await navigator.serviceWorker.getRegistration()
    return (
      worker?.active?.state === 'activated' &&
      !worker.installing &&
      !worker.waiting &&
      navigator.serviceWorker.controller?.scriptURL === worker.active.scriptURL
    )
  })
async function open(context: BrowserContext, url: string) {
  const tab = await context.newPage()
  await tab.goto(url)
  return tab
}

for (const engine of [chromium, firefox, webkit]) {
  test.describe(engine.name(), () => {
    test.beforeEach(({}, testInfo) => test.skip(testInfo.project.name !== 'desktop', 'One run per engine'))

    for (const legacy of [true, false]) {
      test(
        'reopening during an update from ' +
          (legacy ? '1.1.1' : 'a fixed build') +
          ' keeps the new build offline',
        async () => {
          const browser = await engine.launch({ args: [] })
          const server = await site(legacy)
          try {
            const context = await browser.newContext()
            const first = await open(context, server.url)
            await expect.poll(() => settled(first)).toBe(true)
            expect(await shells(first)).toEqual([legacy ? 'chilifin-shell-build-1' : shell(1)])
            // Build 2 starts installing and one of its files loads slowly.
            server.state.build = 2
            server.hold('/assets/late-2.js')
            void first.evaluate(() => navigator.serviceWorker.getRegistration().then((r) => r?.update()))
            await expect.poll(() => server.state.requests.includes('/assets/late-2.js')).toBe(true)
            // The last tab closes and the app opens again while build 1 still controls it.
            await first.close()
            const second = await open(context, server.url)
            await expect(second).toHaveTitle('Build 2')
            await expect.poll(() => second.evaluate(() => !!navigator.serviceWorker.controller)).toBe(true)
            expect(await shells(second)).toContain(shell(2))
            server.release()
            await expect.poll(() => settled(second)).toBe(true)
            await second.close()
            // Offline start after the install finished.
            server.state.offline = true
            const third = await open(context, server.url)
            await expect(third).toHaveTitle('Build 2')
            await expect.poll(() => shells(third)).toEqual([shell(2)])
            await context.close()
          } finally {
            server.stop()
            await browser.close()
          }
        },
      )
    }

    test('several updates show on reload, keep an old tab working offline and clean up afterwards', async () => {
      const browser = await engine.launch({ args: [] })
      const server = await site()
      try {
        const context = await browser.newContext()
        const old = await open(context, server.url)
        await expect.poll(() => settled(old)).toBe(true)
        const current = await open(context, server.url)
        const expected = [shell(1)]
        for (const build of [2, 3, 2]) {
          expected.push(shell(build))
          server.state.build = build
          await current.reload()
          await expect(current).toHaveTitle('Build ' + build)
          await expect.poll(async () => ((await settled(current)) ? shells(current) : [])).toEqual(expected)
        }
        server.state.offline = true
        // The old tab still loads the code of build 1 after rollback to build 2.
        expect(await old.evaluate(() => fetch('/assets/app-1.js').then((r) => r.text()))).toBe(
          '// /assets/app-1.js',
        )
        await old.close()
        await current.close()
        const fresh = await open(context, server.url)
        await expect(fresh).toHaveTitle('Build 2')
        await expect.poll(() => shells(fresh)).toEqual([shell(2)])
        await context.close()
      } finally {
        server.stop()
        await browser.close()
      }
    })
  })
}
