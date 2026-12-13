// Cache only the build manifest. No account data, server responses or streaming URLs.
const version = 'chilifin-shell-BUILD_ID'
const shell = new Set(/*ASSETS*/)
const entry = '/index.html'
// A new build takes over at once. Open tabs keep their loaded code and fetch older assets from the server.
self.addEventListener('install', (event) =>
  event.waitUntil(
    caches
      .open(version)
      .then((cache) => cache.addAll([...shell]))
      .then(() => self.skipWaiting()),
  ),
)
self.addEventListener('activate', (event) =>
  event.waitUntil(
    (async () => {
      for (const key of await caches.keys())
        if (key.startsWith('chilifin-shell-') && key !== version) await caches.delete(key)
      await self.clients.claim()
    })(),
  ),
)
self.addEventListener('fetch', (event) => {
  const url = new URL(event.request.url)
  const path = url.pathname === '/' ? entry : url.pathname
  if (url.origin !== self.location.origin || event.request.method !== 'GET' || !shell.has(path) || url.search)
    return
  const cached = () => caches.open(version).then((cache) => cache.match(path))
  event.respondWith(
    path === entry
      ? // A reload shows the current release. The cached entry page is for offline starts.
        fetch(entry, { cache: 'no-cache', signal: AbortSignal.timeout(4000) })
          .then(async (response) => (response.ok ? response : (await cached()) || response))
          .catch(async () => (await cached()) || Response.error())
      : cached().then((response) => response || fetch(event.request)),
  )
})
