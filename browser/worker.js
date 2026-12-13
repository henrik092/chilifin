// Cache only the build manifest. No account data, server responses or streaming URLs.
const prefix = 'chilifin-shell-'
const version = prefix + 'BUILD_ID'
const shell = new Set(/*ASSETS*/)
const entry = '/index.html'
const current = (path) => caches.open(version).then((cache) => cache.match(path))
// Open tabs keep running the code they loaded. Their assets stay cached until no tab is open.
async function earlier(path) {
  for (const key of await caches.keys()) {
    if (!key.startsWith(prefix) || key === version) continue
    const hit = await (await caches.open(key)).match(path)
    if (hit) return hit
  }
}
async function prune() {
  const tabs = await self.clients.matchAll({ type: 'window', includeUncontrolled: true })
  if (tabs.length) return
  for (const key of await caches.keys())
    if (key.startsWith(prefix) && key !== version) await caches.delete(key)
}
// A new build takes over at once, so the offline shell follows the release.
self.addEventListener('install', (event) =>
  event.waitUntil(
    caches
      .open(version)
      .then((cache) => cache.addAll([...shell]))
      .then(() => self.skipWaiting()),
  ),
)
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
