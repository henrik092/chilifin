import { versionId } from './mediaVersion'
import { expect, it } from 'vitest'
import { Api } from '@jellyfin/sdk'
import axios from 'axios'
import type { MediaStream } from '@jellyfin/sdk/lib/generated-client/models'
import type { Session } from './contracts'
import {
  addedSubtitle,
  bestFirst,
  indexMap,
  initialSearchLanguage,
  mayManageSubtitles,
  remoteSubtitleSource,
  SubtitleNotVisible,
  SubtitleSearchController,
  toRemoteSubtitle,
  type DownloadedSubtitle,
  type RemoteSubtitle,
  type RemoteSubtitleSource,
  type SearchTarget,
} from './subtitleSearch'

// Synthetic streams: Jellyfin may renumber all streams when an external subtitle file appears.
const before: MediaStream[] = [
  { Type: 'Video', Index: 0 },
  { Type: 'Audio', Index: 1, Language: 'ger', Codec: 'ac3' },
  { Type: 'Audio', Index: 2, Language: 'eng', Codec: 'aac' },
  { Type: 'Subtitle', Index: 3, Language: 'eng', Codec: 'subrip' },
  { Type: 'Subtitle', Index: 4, Language: 'fre', Codec: 'srt', IsExternal: true, Path: '/m/a.fr.srt' },
]
// The server lists external subtitles first: every index moves.
const after: MediaStream[] = [
  { Type: 'Subtitle', Index: 0, Language: 'ger', Codec: 'srt', IsExternal: true, Path: '/m/a.de.srt' },
  { Type: 'Subtitle', Index: 1, Language: 'fre', Codec: 'srt', IsExternal: true, Path: '/m/a.fr.srt' },
  { Type: 'Video', Index: 2 },
  { Type: 'Audio', Index: 3, Language: 'ger', Codec: 'ac3' },
  { Type: 'Audio', Index: 4, Language: 'eng', Codec: 'aac' },
  { Type: 'Subtitle', Index: 5, Language: 'eng', Codec: 'subrip' },
]

it('moves every kept audio and subtitle index to the new numbering', () => {
  const moved = indexMap(before, after)
  expect(moved.get(1)).toBe(3)
  expect(moved.get(2)).toBe(4)
  expect(moved.get(3)).toBe(5)
  expect(moved.get(4)).toBe(1)
  expect(moved.has(0)).toBe(false)
})

it('finds only the new external subtitle and prefers the searched language', () => {
  expect(addedSubtitle(before, after, 'de')?.Index).toBe(0)
  expect(addedSubtitle(before, before, 'de')).toBeUndefined()
  // Two new ones without paths: told apart by description, the searched language wins.
  const hidden = (list: MediaStream[]) => list.map(({ Path, ...rest }) => rest)
  const two = [
    ...hidden(before),
    { Type: 'Subtitle', Index: 5, Language: 'spa', Codec: 'srt', IsExternal: true },
    { Type: 'Subtitle', Index: 6, Language: 'ger', Codec: 'srt', IsExternal: true },
  ] satisfies MediaStream[]
  expect(addedSubtitle(hidden(before), two, 'ger')?.Index).toBe(6)
  expect(addedSubtitle(hidden(before), two, 'ita')?.Index).toBe(5)
  // An embedded stream is never taken for the download.
  const embedded = [...before, { Type: 'Subtitle', Index: 5, Language: 'ger' }] satisfies MediaStream[]
  expect(addedSubtitle(before, embedded, 'ger')).toBeUndefined()
})

it('keeps provider results with an id, best matches first', () => {
  expect(toRemoteSubtitle({ Id: ' ', Name: 'x' })).toBeUndefined()
  const list = [
    { Id: 'a', CommunityRating: 9 },
    { Id: 'b', IsHashMatch: true, CommunityRating: 1 },
    { Id: 'c', CommunityRating: 9, DownloadCount: 50 },
    { Id: 'd', AiTranslated: true },
  ].map((r) => toRemoteSubtitle(r)!)
  expect(bestFirst(list).map((r) => r.id)).toEqual(['b', 'c', 'a', 'd'])
  expect(list[3].machineTranslated).toBe(true)
})

it('starts with the account language, then the profile, then the UI language', () => {
  expect(initialSearchLanguage({ subtitle: 'de', language: 'en' })).toBe('ger')
  expect(
    initialSearchLanguage({ subtitle: '', profileLanguages: { subtitle: 'fra' } as never, language: 'en' }),
  ).toBe('fre')
  expect(initialSearchLanguage({ subtitle: 'und', language: 'de' })).toBe('ger')
  expect(initialSearchLanguage({ subtitle: '', language: 'pt-BR' })).toBe('por')
  expect(initialSearchLanguage({ subtitle: '', language: 'zh-TW' })).toBe('chi')
  expect(initialSearchLanguage({ subtitle: 'de', language: 'pt-BR' })).toBe('ger')
})

it('allows administrators and subtitle managers only', () => {
  expect(mayManageSubtitles({ Policy: { IsAdministrator: true } } as never)).toBe(true)
  expect(mayManageSubtitles({ Policy: { EnableSubtitleManagement: true } } as never)).toBe(true)
  expect(mayManageSubtitles({ Policy: {} } as never)).toBe(false)
  expect(mayManageSubtitles(undefined)).toBe(false)
})

it('searches an alternate version by its own id', () => {
  const id = '0123456789abcdef0123456789abcdef'
  expect(versionId({ itemId: 'item', sourceId: id })).toBe(id)
  expect(versionId({ itemId: 'item', sourceId: 'mediasource_7' })).toBe('item')
  expect(versionId({ itemId: 'item' })).toBe('item')
})

// A controllable source: every call waits until the test answers it.
type Call = {
  kind: string
  args: unknown[]
  signal: AbortSignal
  resolve: (v: unknown) => void
  reject: (e: unknown) => void
}
function fakeSource() {
  const calls: Call[] = []
  const call =
    (kind: string) =>
    (...args: unknown[]) =>
      new Promise<never>((resolve, reject) =>
        calls.push({ kind, args, signal: args.at(-1) as AbortSignal, resolve: resolve as never, reject }),
      )
  const source: RemoteSubtitleSource = {
    canManage: call('canManage'),
    search: call('search'),
    download: call('download'),
  }
  const last = (kind: string) => calls.filter((c) => c.kind === kind).at(-1)!
  return { source, calls, last }
}
const tick = () => new Promise((resolve) => setTimeout(resolve, 0))
const a: SearchTarget = { itemId: 'a', sourceId: 'sa' }
const result = (id: string): RemoteSubtitle => ({
  id,
  hashMatch: false,
  forced: false,
  hearingImpaired: false,
  machineTranslated: false,
})
const downloaded: DownloadedSubtitle = {
  streams: after,
  track: after[0] as DownloadedSubtitle['track'],
}

async function ready(adopt: (s: SearchTarget, r: DownloadedSubtitle) => boolean = () => true) {
  const fake = fakeSource()
  const controller = new SubtitleSearchController(fake.source, adopt)
  controller.follow(a)
  controller.open('de')
  fake.last('canManage').resolve(true)
  await tick()
  return { controller, ...fake }
}

it('sends nothing but the permission check until the viewer searches', async () => {
  const { controller, calls } = await ready()
  expect(calls.map((c) => c.kind)).toEqual(['canManage'])
  expect(controller.ui).toMatchObject({ permission: 'allowed', language: 'ger', phase: 'idle' })
  controller.download()
  expect(calls).toHaveLength(1)
})

it('never searches or downloads for an account without permission', async () => {
  const fake = fakeSource()
  const controller = new SubtitleSearchController(fake.source, () => true)
  controller.follow(a)
  controller.open('en')
  fake.last('canManage').resolve(false)
  await tick()
  controller.search()
  expect(controller.ui.permission).toBe('denied')
  expect(fake.calls.map((c) => c.kind)).toEqual(['canManage'])
})

it('drops a late search answer after the language changed', async () => {
  const { controller, last } = await ready()
  controller.search()
  const first = last('search')
  expect(first.args[1]).toBe('ger')
  controller.setLanguage('fr')
  expect(first.signal.aborted).toBe(true)
  first.resolve([result('late')])
  await tick()
  expect(controller.ui).toMatchObject({ language: 'fre', phase: 'idle', results: [] })
})

it('downloads only the chosen result and hands it to the player', async () => {
  const adopted: [SearchTarget, DownloadedSubtitle][] = []
  const { controller, last } = await ready((s, r) => {
    adopted.push([s, r])
    return true
  })
  controller.search()
  last('search').resolve([result('x'), result('y')])
  await tick()
  controller.download()
  expect(controller.ui.phase).toBe('results')
  controller.select('y')
  controller.download()
  expect((last('download').args[1] as RemoteSubtitle).id).toBe('y')
  expect(controller.ui.phase).toBe('downloading')
  last('download').resolve(downloaded)
  await tick()
  expect(adopted).toEqual([[a, downloaded]])
  expect(controller.ui).toMatchObject({ phase: 'switching', added: downloaded.track, results: [] })
  controller.settle('on', false)
  expect(controller.ui).toMatchObject({ phase: 'done', switched: 'on', burned: false })
})

it('never switches another title to a late download', async () => {
  let calls = 0
  const { controller, last } = await ready(() => {
    calls++
    return true
  })
  controller.search()
  last('search').resolve([result('x')])
  await tick()
  controller.select('x')
  controller.download()
  const job = last('download')
  controller.follow({ itemId: 'b', sourceId: 'sb' })
  expect(job.signal.aborted).toBe(true)
  job.resolve(downloaded)
  await tick()
  expect(calls).toBe(0)
  expect(controller.ui).toMatchObject({ phase: 'idle', results: [], permission: 'allowed' })
})

it('explains a refused switch, a failed download and a slow server', async () => {
  const { controller, last } = await ready(() => false)
  controller.search()
  last('search').resolve([result('x')])
  await tick()
  controller.select('x')
  controller.download()
  last('download').resolve(downloaded)
  await tick()
  expect(controller.ui).toMatchObject({ phase: 'results', problem: 'titleChanged' })
  controller.download()
  last('download').reject(new SubtitleNotVisible())
  await tick()
  expect(controller.ui.problem).toBe('notVisible')
  controller.download()
  last('download').reject(new Error('403'))
  await tick()
  expect(controller.ui.problem).toBe('download')
})

it('keeps results across a reload of the same version and forgets them on dispose', async () => {
  const { controller, last } = await ready()
  controller.search()
  last('search').resolve([result('x')])
  await tick()
  controller.follow({ ...a })
  expect(controller.ui.results).toHaveLength(1)
  controller.dispose()
  expect(controller.ui).toMatchObject({ permission: 'unknown', results: [] })
})

it('sends nothing without a source (downloads)', () => {
  const controller = new SubtitleSearchController(undefined, () => true)
  controller.follow(a)
  controller.open('de')
  controller.search()
  expect(controller.ui.permission).toBe('unknown')
})

// The SDK source against a synthetic server.
function session(handler: (method: string, url: URL, body: unknown) => unknown) {
  const api = new Api(
    'https://example.org',
    { name: 'test', version: '1' },
    { name: 'b', id: 'd' },
    '',
    axios.create(),
  )
  api.axiosInstance.interceptors.request.use((config) => {
    config.adapter = async (c) => {
      const url = new URL(api.axiosInstance.getUri(c))
      const data = handler(c.method!.toUpperCase(), url, c.data ? JSON.parse(c.data) : undefined)
      return { data, status: 200, statusText: 'OK', headers: {}, config: c }
    }
    return config
  })
  return { key: 'k', api, name: 'k', userId: 'u', server: api.basePath, canDownload: true } satisfies Session
}

it('downloads for the played version and waits until the server lists the subtitle', async () => {
  const version = 'fedcba9876543210fedcba9876543210'
  const requests: string[] = []
  let refreshed = 0
  const s = session((method, url) => {
    requests.push(`${method} ${url.pathname}${url.search}`)
    if (url.pathname.startsWith('/Items/item1')) {
      const streams = refreshed++ < 2 ? before : after
      return { Id: 'item1', MediaSources: [{ Id: 'other' }, { Id: version, MediaStreams: streams }] }
    }
    if (url.pathname.includes('/RemoteSearch/Subtitles/')) return ''
    return { Policy: { EnableSubtitleManagement: true } }
  })
  const source = remoteSubtitleSource(() => s, { pollMs: 1, attempts: 5 })
  const target = { itemId: 'item1', sourceId: version }
  expect(await source.canManage(new AbortController().signal)).toBe(true)
  const done = await source.download(target, result('prov:1'), new AbortController().signal)
  expect(done.track.Index).toBe(0)
  expect(done.streams).toEqual(after)
  expect(requests.filter((r) => r.startsWith('POST'))).toEqual([
    `POST /Items/${version}/RemoteSearch/Subtitles/prov%3A1`,
  ])
})

it('reports a subtitle the server does not list in time', async () => {
  const s = session((_method, url) =>
    url.pathname.startsWith('/Items/item1') ? { MediaSources: [{ Id: 'v2', MediaStreams: before }] } : '',
  )
  const source = remoteSubtitleSource(() => s, { pollMs: 1, attempts: 2 })
  await expect(
    source.download({ itemId: 'item1', sourceId: 'v2' }, result('p'), new AbortController().signal),
  ).rejects.toBeInstanceOf(SubtitleNotVisible)
})

it('searches with the provider code and returns the best match first', async () => {
  let query = ''
  const s = session((_method, url) => {
    query = url.pathname
    return [{ Id: 'a' }, { Id: 'b', IsHashMatch: true }, { Name: 'no id' }]
  })
  const source = remoteSubtitleSource(() => s)
  const found = await source.search({ itemId: 'i' }, 'de', new AbortController().signal)
  expect(query).toBe('/Items/i/RemoteSearch/Subtitles/ger')
  expect(found.map((r) => r.id)).toEqual(['b', 'a'])
})
