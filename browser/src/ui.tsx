import { memo, useRef, useState } from 'react'
import { Check, ChevronLeft, ChevronRight, Film, Folder, Heart, Info, LibraryBig, Play } from 'lucide-react'
import { usesVideoThumbnail } from './generated/player.mjs'
import { formatTime, seconds } from './player/model'
import type { Context, Item, Session } from './contracts'

type CardArt = 'Poster' | 'Thumb' | 'Library' | 'Landscape'

// Build image URLs via Api.getUri instead of importing ImageUrlsApi, which extends the full ImageApi client.
export function itemImageUrl(
  api: Session['api'],
  id: string,
  type: 'Primary' | 'Backdrop' | 'Thumb',
  params: { maxWidth?: number; quality?: number; tag?: string | null },
) {
  // Fixed parameter order: one image must have one URL, or the browser loads and caches it twice.
  return api.getUri(`/Items/${id}/Images/${type}`, {
    maxWidth: params.maxWidth,
    quality: params.quality,
    tag: params.tag ?? undefined,
  })
}

// Without a quality the server encodes at full quality: a 360 px WebP poster is about 270 KB
// instead of about 90 KB at 96, the quality Wholphin requests.
const imageQuality = 96

export function backdropImageUrl(api: Session['api'], item: Item, maxWidth: number, quality?: number) {
  if (!item.Id) return undefined
  const own = item.BackdropImageTags?.[0]
  if (own) return itemImageUrl(api, item.Id, 'Backdrop', { maxWidth, quality, tag: own })
  const parentTag = item.ParentBackdropImageTags?.[0]
  if (item.ParentBackdropItemId && parentTag)
    return itemImageUrl(api, item.ParentBackdropItemId, 'Backdrop', { maxWidth, quality, tag: parentTag })
  return undefined
}

export function Art({
  ctx,
  item,
  kind = 'Primary',
  className,
}: {
  ctx: Context
  item: Item
  kind?: 'Primary' | 'Backdrop' | CardArt
  className?: string
}) {
  const { api } = ctx.session
  const wide = kind !== 'Primary' && kind !== 'Poster'
  const back = backdropImageUrl(api, item, kind === 'Backdrop' ? 1600 : 560, imageQuality)
  const primary = item.Id
    ? itemImageUrl(api, item.Id, 'Primary', {
        maxWidth: wide ? 720 : 360,
        quality: imageQuality,
        tag: item.ImageTags?.Primary,
      })
    : undefined
  const thumb =
    item.Id && item.ImageTags?.Thumb
      ? itemImageUrl(api, item.Id, 'Thumb', {
          maxWidth: 640,
          quality: imageQuality,
          tag: item.ImageTags.Thumb,
        })
      : undefined
  let sources = [primary, back]
  if (kind === 'Backdrop') sources = [back, thumb, primary]
  if (kind === 'Thumb')
    sources =
      item.Type === 'Episode' || usesVideoThumbnail(item.Type ?? null)
        ? [thumb, primary, back]
        : [thumb, back, primary]
  if (kind === 'Library' || kind === 'Landscape') sources = [primary, thumb, back]
  if (kind === 'Poster' && item.Type === 'Episode') {
    // Episode Primary is a still. Jellyfin supplies the poster owners and tags on the episode.
    const poster = (id?: string | null, tag?: string | null) =>
      id && tag ? itemImageUrl(api, id, 'Primary', { tag, maxWidth: 360, quality: imageQuality }) : undefined
    sources.unshift(
      poster(item.SeriesId, item.SeriesPrimaryImageTag),
      poster(item.ParentPrimaryImageItemId, item.ParentPrimaryImageTag),
    )
    sources.push(thumb)
  }
  const [failed, setFailed] = useState<string[]>([])
  const [fit, setFit] = useState<string>()
  const src = sources.find((s) => s && !failed.includes(s))
  return src ? (
    <>
      {fit === src && <img className="matte" alt="" decoding="async" src={src} />}
      <img
        alt=""
        className={fit === src ? 'fit' : className}
        loading={kind === 'Backdrop' ? 'eager' : 'lazy'}
        decoding={kind === 'Backdrop' ? 'sync' : 'async'}
        fetchPriority={kind === 'Backdrop' ? 'high' : undefined}
        src={src}
        onLoad={({ currentTarget: img }) => {
          // Keep a landscape fallback intact, even when the server omits its aspect ratio.
          const ratio = img.naturalWidth / img.naturalHeight
          if (
            (kind === 'Poster' && ratio >= 1) ||
            ((kind === 'Library' || kind === 'Landscape') && ratio < 1.4)
          )
            setFit(src)
        }}
        onError={() => setFailed((old) => [...old, src])}
      />
    </>
  ) : (
    <span className={'placeholder ' + (className ?? '')}>
      {kind === 'Library' ? <LibraryBig /> : item.IsFolder ? <Folder /> : <Film />}
    </span>
  )
}
export function episode(item: Item, t: Context['t']) {
  if (item.Type !== 'Episode') return ''
  const season = item.ParentIndexNumber
  const part = item.IndexNumber
  if (season != null && part != null) return t('S{0} · E{1}', 'S{0} · F{1}', season, part)
  if (season != null) return t('S{0}', 'S{0}', season)
  return part == null ? '' : t('E{0}', 'F{0}', part)
}
export function Progress({ item }: { item: Item }) {
  const pct = item.RunTimeTicks ? ((item.UserData?.PlaybackPositionTicks ?? 0) / item.RunTimeTicks) * 100 : 0
  return pct > 0 ? (
    <span className="watch-progress">
      <i style={{ width: Math.min(pct, 100) + '%' }} />
    </span>
  ) : null
}
// Memoized: grids re-render on every keystroke of a filter while the loaded items stay the same.
export const Card = memo(function Card({
  ctx,
  item,
  kind: requested = 'Poster',
  homeVideos = false,
  list = false,
}: {
  ctx: Context
  item: Item
  kind?: CardArt
  homeVideos?: boolean
  list?: boolean
}) {
  // Jellyfin's standalone videos use a scene as Primary, even in a mixed poster row.
  const kind = requested === 'Poster' && usesVideoThumbnail(item.Type ?? null) ? 'Landscape' : requested
  const library = item.Type === 'CollectionFolder' || item.Type === 'UserView'
  const number = episode(item, ctx.t)
  const series = item.Type === 'Episode' && item.SeriesName?.trim()
  const title = series || item.Name
  const subtitle =
    item.Type === 'Episode'
      ? [number, series && item.Name?.toLowerCase() !== series.toLowerCase() && item.Name]
          .filter(Boolean)
          .join(' · ')
      : (item.ProductionYear ?? item.AlbumArtist ?? '')
  const position = item.UserData?.PlaybackPositionTicks ?? 0
  let duration = ''
  if (list && item.RunTimeTicks && !item.IsFolder) {
    const minutes = Math.ceil(Math.max(0, item.RunTimeTicks - position) / 6e8)
    duration = position
      ? ctx.t('{0} min left', '{0} Min. übrig', minutes)
      : ctx.t('{0} min', '{0} min', minutes)
  }
  const folder = homeVideos && (item.Type === 'Folder' || item.Type === 'PhotoAlbum')
  const recording = homeVideos && item.Type === 'Video' && item.Id && !item.IsFolder
  const details = () => ctx.go({ page: library ? 'library' : 'detail', id: item.Id, title: item.Name ?? '' })
  const open = () => {
    if (folder) ctx.go({ page: 'library', id: item.Id, title: item.Name ?? '', homeVideoFolder: true })
    else if (recording) ctx.play({ item })
    else details()
  }
  const playLabel = item.UserData?.PlaybackPositionTicks
    ? ctx.t('Resume', 'Fortsetzen')
    : ctx.t('Play', 'Abspielen')
  const card = (
    <button
      className={'media-card' + (kind !== 'Poster' ? ' wide' : '')}
      onClick={open}
      aria-label={recording ? playLabel + ' · ' + title : undefined}
      title={series ? title + ' · ' + subtitle : (title ?? '')}
    >
      <span className="cover">
        <Art ctx={ctx} item={item} kind={kind} />
        {item.UserData?.Played && (
          <span className="watched" title={ctx.t('Watched', 'Gesehen')}>
            <Check size={16} />
          </span>
        )}
        {item.UserData?.IsFavorite && <Heart className="liked" fill="currentColor" size={16} />}
        {folder && (
          <span className="folder-mark">
            <Folder size={18} />
          </span>
        )}
        {recording && (
          <span className="video-play">
            <Play size={18} fill="currentColor" />
          </span>
        )}
        <Progress item={item} />
      </span>
      <strong>{title}</strong>
      {kind !== 'Library' && !folder && (
        <small>
          {recording && item.RunTimeTicks
            ? formatTime(seconds(item.RunTimeTicks))
            : list
              ? [subtitle, duration].filter(Boolean).join(' · ')
              : subtitle}
        </small>
      )}
    </button>
  )
  if (!recording && !folder) return card
  return (
    <div className="media-tile video-tile">
      {card}
      <button
        className="video-details"
        aria-label={ctx.t('Details', 'Details') + ' · ' + title}
        onClick={details}
      >
        <Info size={20} />
      </button>
    </div>
  )
})
export function Row({
  ctx,
  title,
  items,
  wide = false,
  list = false,
  render,
  all,
}: {
  ctx: Context
  title: string
  items: Item[]
  wide?: boolean
  list?: boolean
  render?: (item: Item) => React.ReactNode
  all?: () => void
}) {
  const ref = useRef<HTMLDivElement>(null)
  if (!items.length) return null
  function slide(sign: number) {
    const node = ref.current!
    const step = node.clientWidth * (document.documentElement.dir === 'rtl' ? -0.85 : 0.85)
    node.scrollBy({ left: sign * step, behavior: 'smooth' })
  }
  return (
    <section className="shelf">
      <header>
        <h2>{title}</h2>
        {all && (
          <button className="view-all" onClick={all}>
            {ctx.t('See all', 'Alle anzeigen')}
          </button>
        )}
        {!list && (
          <>
            <button aria-label={ctx.t('Previous', 'Zurück')} onClick={() => slide(-1)}>
              <ChevronLeft />
            </button>
            <button aria-label={ctx.t('Next', 'Weiter')} onClick={() => slide(1)}>
              <ChevronRight />
            </button>
          </>
        )}
      </header>
      <div ref={ref} className={list ? 'shelf-list' : 'strip'}>
        {items.map((item, i) =>
          render ? (
            render(item)
          ) : (
            <Card
              key={item.Id + ':' + i}
              ctx={ctx}
              item={item}
              list={list}
              kind={wide ? 'Thumb' : 'Poster'}
            />
          ),
        )}
      </div>
    </section>
  )
}
