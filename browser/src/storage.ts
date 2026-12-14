import { openDB, type DBSchema } from 'idb'
import type { Item, Session } from './contracts'
import { getLibraryApi } from '@jellyfin/sdk/lib/utils/api/library-api'

export interface Download {
  owner: string
  item: Item
  size: number
  file?: string
  cachePath?: string
}
interface Files extends DBSchema {
  files: { key: string; value: Download; indexes: { owner: string } }
}
const openFiles = () =>
  openDB<Files>('chilifin-media', 1, {
    upgrade(db) {
      db.createObjectStore('files').createIndex('owner', 'owner')
    },
  })
let connection: ReturnType<typeof openFiles> | undefined
function database() {
  return (connection ??= openFiles().catch((error) => {
    connection = undefined
    throw error
  }))
}
// Separate media from the worker's shell. Use random local keys and discard server headers and URLs.
const mediaCache = () => caches.open('chilifin-media-v1')
const key = (s: Session, item: Item) => JSON.stringify([s.key, item.Id])
export async function list(s: Session) {
  return (await database()).getAllFromIndex('files', 'owner', s.key)
}
export async function remove(s: Session, item: Item) {
  const db = await database()
  const row = await db.get('files', key(s, item))
  if (row?.file) await (await navigator.storage.getDirectory()).removeEntry(row.file)
  if (row?.cachePath) await (await mediaCache()).delete(row.cachePath)
  await db.delete('files', key(s, item))
}
export async function offlineUrl(s: Session, item: Item) {
  const row = await (await database()).get('files', key(s, item))
  if (!row) throw Error()
  const file = row.file
    ? await (await (await navigator.storage.getDirectory()).getFileHandle(row.file)).getFile()
    : row.cachePath && (await (await mediaCache()).match(row.cachePath))?.blob()
  if (!file) throw Error()
  return URL.createObjectURL(await file)
}
export async function download(
  s: Session,
  item: Item,
  compact: boolean,
  selection: { mediaSourceId?: string; audioStreamIndex?: number; subtitleStreamIndex?: number },
  signal: AbortSignal,
  progress: (bytes: number) => void,
) {
  if (!s.canDownload || !item.Id) throw Error()
  const db = await database()
  if (await db.get('files', key(s, item))) throw Error()
  const options = {
    signal,
    timeout: 0,
    adapter: 'fetch',
    responseType: 'stream' as const,
    onDownloadProgress: ({ loaded }: { loaded: number }) => progress(loaded),
  }
  const response = compact
    ? await (async () => {
        const { getVideoApi } = await import('@jellyfin/sdk/lib/utils/api/video-api')
        signal.throwIfAborted()
        return getVideoApi(s.api).getVideoStreamByContainer(
          {
            itemId: item.Id!,
            container: 'mp4',
            ...selection,
            subtitleMethod:
              selection.subtitleStreamIndex != null && selection.subtitleStreamIndex >= 0
                ? 'Encode'
                : undefined,
            audioCodec: 'aac',
            videoCodec: 'h264',
            maxWidth: 1280,
            maxHeight: 720,
            maxAudioChannels: 2,
            videoBitRate: 2000000,
            audioBitRate: 128000,
            deviceId: crypto.randomUUID(),
            playSessionId: crypto.randomUUID(),
            enableAutoStreamCopy: false,
          },
          options,
        )
      })()
    : await getLibraryApi(s.api).getDownload({ itemId: item.Id }, options)
  const stream = response.data as unknown as ReadableStream<Uint8Array>
  // Persist only display/resume metadata. A MediaSource may contain signed stream URLs.
  const meta: Item = {
    Id: item.Id,
    Name: item.Name,
    SeriesId: item.SeriesId,
    SeriesName: item.SeriesName,
    IndexNumber: item.IndexNumber,
    ParentIndexNumber: item.ParentIndexNumber,
    Type: item.Type,
    RunTimeTicks: item.RunTimeTicks,
    MediaType: item.MediaType,
    UserData: item.UserData,
  }
  const record: Download = { item: meta, owner: s.key, size: 0 }
  const directory = await navigator.storage.getDirectory?.().catch(() => undefined)
  try {
    if (directory && 'createWritable' in FileSystemFileHandle.prototype) {
      record.file =
        crypto.randomUUID() +
        '.' +
        (compact
          ? 'mp4'
          : item.Container?.includes('mp4')
            ? 'mp4'
            : item.Container?.split(',')[0].replace(/[^a-z0-9]/gi, '') || 'bin')
      const handle = await directory.getFileHandle(record.file, { create: true })
      await stream.pipeTo(await handle.createWritable(), { signal })
      record.size = (await handle.getFile()).size
    } else {
      const cache = await mediaCache()
      record.cachePath = '/offline/' + crypto.randomUUID()
      const type = compact
        ? 'video/mp4'
        : String(response.headers['content-type'] || 'application/octet-stream')
      const count = new TransformStream<Uint8Array, Uint8Array>({
        transform(chunk, controller) {
          record.size += chunk.byteLength
          controller.enqueue(chunk)
        },
      })
      await cache.put(
        record.cachePath,
        new Response(stream.pipeThrough(count, { signal }), {
          headers: { 'Content-Type': type },
        }),
      )
    }
    signal.throwIfAborted()
    if (!record.size || Number(response.headers['content-length']) > record.size) throw Error()
    await db.add('files', record, key(s, item))
  } catch (error) {
    if (record.file) await directory?.removeEntry(record.file).catch(() => {})
    if (record.cachePath)
      await mediaCache()
        .then((c) => c.delete(record.cachePath!))
        .catch(() => {})
    throw error
  }
}
