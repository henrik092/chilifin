import { useEffect, useState } from 'react'
import { getTrickPlayApi } from '@jellyfin/sdk/lib/utils/api/trick-play-api'
import { getLibraryApi } from '@jellyfin/sdk/lib/utils/api/library-api'
import type { Item, Session } from '../contracts'
import { formatTime } from './model'

export function Preview({
  session,
  item,
  source,
  position,
}: {
  session: Session
  item: Item
  source?: string | null
  position?: number
}) {
  const [manifest, set] = useState(item.Trickplay)
  const [tile, display] = useState<{ url: string; key: string }>()
  const itemId = item.Id!
  useEffect(() => {
    if (item.Trickplay) return
    const abort = new AbortController()
    void getLibraryApi(session.api)
      .getItems({ userId: session.userId, ids: [itemId], fields: ['Trickplay'] }, { signal: abort.signal })
      .then((r) => set(r.data.Items?.[0]?.Trickplay))
      .catch(() => {})
    return () => abort.abort()
  }, [itemId, item, session])
  const variants = manifest?.[source ?? itemId]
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
    const abort = new AbortController()
    let url: string | undefined
    const timer = setTimeout(
      () =>
        void getTrickPlayApi(session.api)
          .getTrickplayTileImage(
            { itemId, width, index, mediaSourceId: source ?? undefined },
            { responseType: 'blob', signal: abort.signal },
          )
          .then((r) => {
            if (!abort.signal.aborted) {
              url = URL.createObjectURL(r.data)
              display({ url, key })
            }
          })
          .catch(() => {}),
      80,
    )
    return () => {
      clearTimeout(timer)
      abort.abort()
      if (url) URL.revokeObjectURL(url)
      display(undefined)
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
