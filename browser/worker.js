// Cache only the build manifest. No account data, server responses or streaming URLs.
// The worker shipped through 1.1.1 deletes every other cache under its own prefix.
const legacy = 'chilifin-shell-'
const prefix = 'chilifin-app-shell-'
const version = prefix + 'BUILD_ID'
const shell = new Set(/*ASSETS*/)
const entry = '/index.html'
const isShell = (key) => key.startsWith(prefix) || key.startsWith(legacy)
// Every installation gets a new place in CacheStorage's creation order, even a rollback.
// The worker may restart between events. Resolve its cache again without recreating it.
let installed
async function currentName() {
  if (!installed) {
    installed = (await caches.keys()).reverse().find((key) => key.startsWith(version + ':'))
  }
  return installed
}
async function current(path) {
  const cacheName = await currentName()
  if (cacheName) return caches.match(path, { cacheName })
}
// Open tabs can still request a lazy chunk from an earlier build.
async function earlier(path) {
  for (const key of await caches.keys()) {
    if (!isShell(key)) continue
    const hit = await caches.match(path, { cacheName: key })
    if (hit) return hit
  }
}
async function prune() {
  const tabs = await self.clients.matchAll({ type: 'window', includeUncontrolled: true })
  if (tabs.length) return
  const name = await currentName()
  const shells = (await caches.keys()).filter(isShell)
  // Never delete a newer, possibly still installing build. A missing cache deletes nothing.
  const index = shells.indexOf(name)
  for (let i = 0; i < index; i++) await caches.delete(shells[i])
}
async function install() {
  installed = version + ':' + crypto.randomUUID()
  try {
    const cache = await caches.open(installed)
    await cache.addAll([...shell])
    await self.skipWaiting()
  } catch (error) {
    await caches.delete(installed)
    throw error
  }
}
self.addEventListener('install', (event) => event.waitUntil(install()))
self.addEventListener('activate', (event) => event.waitUntil(prune().then(() => self.clients.claim())))
self.addEventListener('fetch', (event) => {
  const url = new URL(event.request.url)
  const path = url.pathname === '/' ? entry : url.pathname
  if (url.origin !== self.location.origin || event.request.method !== 'GET' || url.search) return
  if (path === entry) {
    // A reload shows the current release. The cached entry page is for offline starts.
    event.waitUntil(prune())
    event.respondWith(
      fetch(entry, { cache: 'no-cache', signal: AbortSignal.timeout(4000) })
        .then(async (response) => (response.ok ? response : (await current(path)) || response))
        .catch(async () => (await current(path)) || Response.error()),
    )
  } else if (shell.has(path)) {
    event.respondWith(current(path).then((response) => response || fetch(event.request)))
  } else if (path.startsWith('/assets/')) {
    event.respondWith(earlier(path).then((response) => response || fetch(event.request)))
  }
})
