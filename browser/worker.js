// Cache only the build manifest. No account data, server responses or streaming URLs.
const version = 'chilifin-shell-BUILD_ID'
const shell = new Set(/*ASSETS*/)
self.addEventListener('install', (event) =>
  event.waitUntil(caches.open(version).then((cache) => cache.addAll([...shell]))),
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
  const path = url.pathname === '/' ? '/index.html' : url.pathname
  if (url.origin === self.location.origin && event.request.method === 'GET' && shell.has(path) && !url.search)
    event.respondWith(
      caches.open(version).then(async (cache) => (await cache.match(path)) || fetch(event.request)),
    )
})
