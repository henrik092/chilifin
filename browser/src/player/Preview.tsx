import { useEffect, useRef, useState } from 'react'
import { getTrickPlayApi } from '@jellyfin/sdk/lib/utils/api/trick-play-api'
import type { Item, Session } from '../contracts'
import { formatTime } from './model'

const MAX_CACHED_TILES = 8

export function Preview({
  session,
  item,
  manifest,
  source,
  position,
}: {
  session: Session
  item: Item
  manifest?: Item['Trickplay']
  source?: string | null
  position?: number
}) {
  const [tile, display] = useState<{ url: string; key: string }>()
  const cache = useRef(new Map<string, string>())
  const itemId = item.Id!
  useEffect(() => {
    const tiles = cache.current
    return () => {
      for (const url of tiles.values()) URL.revokeObjectURL(url)
      tiles.clear()
    }
  }, [])
  const variants = (manifest ?? item.Trickplay)?.[source ?? itemId]
  const info = Object.values(variants ?? {}).find(
    (x) => x.Width && x.Height && x.TileWidth && x.TileHeight && x.Interval,
  )
  const columns = info?.TileWidth || 1,
    rows = info?.TileHeight || 1
  const frame = Math.min(
    (info?.ThumbnailCount ?? Infinity) - 1,
    Math.floor(((position ?? 0) * 1000) / (info?.Interval || 1)),
  )
  const index = Math.floor(frame / (columns * rows))
  const width = info?.Width
  const visible = position !== undefined
  const key = JSON.stringify([source, width, index])
  useEffect(() => {
    if (!visible || !width || index < 0) return
    const cached = cache.current.get(key)
    if (cached) {
      display({ url: cached, key })
      return
    }
    const abort = new AbortController()
    const timer = setTimeout(
      () =>
        void getTrickPlayApi(session.api)
          .getTrickplayTileImage(
            { itemId, width, index, mediaSourceId: source ?? undefined },
            { responseType: 'blob', signal: abort.signal },
          )
          .then((r) => {
            if (!abort.signal.aborted) {
              const url = URL.createObjectURL(r.data)
              const tiles = cache.current
              if (tiles.size >= MAX_CACHED_TILES) {
                const oldest = tiles.keys().next().value
                if (oldest !== undefined) {
                  URL.revokeObjectURL(tiles.get(oldest)!)
                  tiles.delete(oldest)
                }
              }
              tiles.set(key, url)
              display({ url, key })
            }
          })
          .catch(() => {}),
      80,
    )
    return () => {
      clearTimeout(timer)
      abort.abort()
    }
  }, [session, source, itemId, index, width, key, visible])
  if (position === undefined) return null
  return (
    <div className="preview-frame">
      {tile?.key === key && info && (
        <div
          style={{
            aspectRatio: String(info.Width! / info.Height!),
            backgroundImage: 'url(' + tile.url + ')',
            backgroundSize: columns * 100 + '% ' + rows * 100 + '%',
            backgroundPosition:
              ((frame % columns) / Math.max(1, columns - 1)) * 100 +
              '% ' +
              ((Math.floor(frame / columns) % rows) / Math.max(1, rows - 1)) * 100 +
              '%',
          }}
        />
      )}
      {formatTime(position)}
    </div>
  )
}
