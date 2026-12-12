import { useRef, useState } from 'react'
import { Check, ChevronLeft, ChevronRight, Film, Heart } from 'lucide-react'
import { getImageApi } from '@jellyfin/sdk/lib/utils/api/image-api'
import type { Context, Item } from './contracts'

export function Art({
  ctx,
  item,
  kind = 'Primary',
  className,
}: {
  ctx: Context
  item: Item
  kind?: 'Primary' | 'Backdrop' | 'Thumb'
  className?: string
}) {
  const images = getImageApi(ctx.session.api)
  const wide = kind !== 'Primary'
  const back = images.getItemBackdropImageUrls(item, { maxWidth: kind === 'Backdrop' ? 1600 : 560 })[0]
  const primary = images.getItemImageUrl(item, 'Primary', { maxWidth: wide ? 720 : 360 })
  const thumb = item.ImageTags?.Thumb && images.getItemImageUrl(item, 'Thumb', { maxWidth: 640 })
  const sources = [
    ...new Set(
      (kind === 'Backdrop'
        ? [back, thumb, primary]
        : kind === 'Thumb'
          ? [thumb, item.Type === 'Episode' ? primary : back, back, primary]
          : [primary, back]
      ).filter(Boolean),
    ),
  ]
  const [failed, setFailed] = useState<string[]>([])
  const src = sources.find((s) => s && !failed.includes(s))
  return src ? (
    <img
      alt=""
      className={className}
      loading={kind === 'Backdrop' ? 'eager' : 'lazy'}
      src={src}
      onError={() => setFailed((old) => [...old, src])}
    />
  ) : (
    <span className={'placeholder ' + (className ?? '')}>
      <Film />
    </span>
  )
}
export function episode(item: Item) {
  return item.Type === 'Episode'
    ? 'S' + (item.ParentIndexNumber ?? '–') + ' · E' + (item.IndexNumber ?? '–')
    : ''
}
export function Progress({ item }: { item: Item }) {
  const pct = item.RunTimeTicks ? ((item.UserData?.PlaybackPositionTicks ?? 0) / item.RunTimeTicks) * 100 : 0
  return pct > 0 ? (
    <span className="watch-progress">
      <i style={{ width: Math.min(pct, 100) + '%' }} />
    </span>
  ) : null
}
export function Card({ ctx, item, wide = false }: { ctx: Context; item: Item; wide?: boolean }) {
  return (
    <button
      className={'media-card' + (wide ? ' wide' : '')}
      onClick={() =>
        ctx.go({
          page: item.Type === 'CollectionFolder' ? 'library' : 'detail',
          id: item.Id,
          title: item.Name ?? '',
        })
      }
      title={item.Name ?? ''}
    >
      <span className="cover">
        <Art ctx={ctx} item={item} kind={wide ? 'Thumb' : 'Primary'} />
        {item.UserData?.Played && (
          <span className="watched" title={ctx.t('Watched', 'Gesehen')}>
            <Check size={16} />
          </span>
        )}
        {item.UserData?.IsFavorite && <Heart className="liked" fill="currentColor" size={16} />}
        <Progress item={item} />
      </span>
      <strong>{(wide && item.SeriesName) || item.Name}</strong>
      <small>
        {episode(item) ? episode(item) + ' · ' + item.Name : (item.ProductionYear ?? item.AlbumArtist ?? '')}
      </small>
    </button>
  )
}
export function Row({
  ctx,
  title,
  items,
  wide = false,
  all,
}: {
  ctx: Context
  title: string
  items: Item[]
  wide?: boolean
  all?: () => void
}) {
  const ref = useRef<HTMLDivElement>(null)
  if (!items.length) return null
  function slide(sign: number) {
    const node = ref.current!
    node.scrollBy({ left: sign * node.clientWidth * 0.85, behavior: 'smooth' })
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
        <button aria-label={ctx.t('Previous', 'Zurück')} onClick={() => slide(-1)}>
          <ChevronLeft />
        </button>
        <button aria-label={ctx.t('Next', 'Weiter')} onClick={() => slide(1)}>
          <ChevronRight />
        </button>
      </header>
      <div ref={ref} className="strip">
        {items.map((item, i) => (
          <Card key={item.Id + ':' + i} ctx={ctx} item={item} wide={wide} />
        ))}
      </div>
    </section>
  )
}
