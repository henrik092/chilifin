import { useEffect, useState } from 'react'
import { getLibraryApi } from '@jellyfin/sdk/lib/utils/api/library-api'
import { getShowApi } from '@jellyfin/sdk/lib/utils/api/show-api'
import { getUserDataApi } from '@jellyfin/sdk/lib/utils/api/user-data-api'
import { getPlaylistApi } from '@jellyfin/sdk/lib/utils/api/playlist-api'
import { ArrowUp, ArrowDown, Check, Heart, ListPlus, Play, RotateCcw, Shuffle } from 'lucide-react'
import type { Context, Item } from '../contracts'
import { SubtitleSearch } from './SubtitleSearch'
import { Art, Row, episode, Progress } from '../ui'
import { DownloadButton, SeasonDownloadButton } from '../downloads'
import { CastButton } from '../remote'
import { resumeSeconds } from '../progress'
import { playlistAccess } from './playlist'
import { moveDestination, uniquePlaylistIds, usesVideoThumbnail } from '../generated/player.mjs'
import { formatTime, seconds } from '../player/model'
import { StartChoice } from './StartChoice'
import { playChoice, validIn, versionOf, type StartSelection } from './startChoice'

function PlaylistButton({ ctx, item }: { ctx: Context; item: Item }) {
  const {
    t,
    session: { api, userId },
  } = ctx
  const [lists, set] = useState<Item[]>()
  const [name, edit] = useState('')
  const client = getPlaylistApi(api)
  const error = () => ctx.notify(t('Playlist action failed', 'Playlist-Aktion fehlgeschlagen'))
  async function add(playlistId?: string) {
    try {
      const ids = [item.Id!]
      if (playlistId) await client.addItemToPlaylist({ playlistId, userId, ids })
      else
        await client.createPlaylist({
          createPlaylistDto: {
            Name: name.trim(),
            UserId: userId,
            Ids: ids,
            IsPublic: false,
            MediaType: item.MediaType,
          },
        })
      set(undefined)
      edit('')
      ctx.notify(t('Added to playlist', 'Zur Playlist hinzugefügt'))
    } catch {
      error()
    }
  }
  return (
    <>
      <button
        onClick={() =>
          lists
            ? set(undefined)
            : void getLibraryApi(api)
                .getItems({ userId, recursive: true, includeItemTypes: ['Playlist'] })
                .then((r) => set(r.data.Items ?? []))
                .catch(error)
        }
      >
        <ListPlus />
        {t('Playlist', 'Playlist')}
      </button>
      {lists && (
        <div className="actions">
          {lists.map((l) => (
            <button key={l.Id} onClick={() => void add(l.Id)}>
              {l.Name}
            </button>
          ))}
          <input
            placeholder={t('New playlist', 'Neue Playlist')}
            value={name}
            onChange={(e) => edit(e.target.value)}
          />
          <button disabled={!name.trim()} onClick={() => void add()}>
            {t('Create', 'Erstellen')}
          </button>
        </div>
      )}
    </>
  )
}

function Marks({ ctx, item }: { ctx: Context; item: Item }) {
  const {
    t,
    session: { api, userId },
  } = ctx
  const [busy, wait] = useState(false)
  const fav = item.UserData?.IsFavorite,
    played = item.UserData?.Played
  async function mark(favorite: boolean) {
    if (
      !favorite &&
      item.IsFolder &&
      !confirm(t('Change watched status for all titles?', 'Gesehen-Status für alle Titel ändern?'))
    )
      return
    wait(true)
    try {
      const apiClient = getUserDataApi(api)
      const params = { itemId: item.Id!, userId }
      if (favorite) {
        if (fav) await apiClient.unmarkFavoriteItem(params)
        else await apiClient.markFavoriteItem(params)
      } else if (played) await apiClient.markUnplayedItem(params)
      else await apiClient.markPlayedItem(params)
      ctx.refresh()
    } catch {
      ctx.notify(t('Change failed', 'Änderung fehlgeschlagen'))
    } finally {
      wait(false)
    }
  }
  return (
    <>
      <button disabled={busy} aria-pressed={!!fav} onClick={() => void mark(true)}>
        <Heart fill={fav ? 'currentColor' : 'none'} />
        {t('Favorite', 'Favorit')}
      </button>
      {item.Type !== 'Person' && (
        <button disabled={busy} aria-pressed={!!played} onClick={() => void mark(false)}>
          <Check />
          {played ? t('Watched', 'Gesehen') : t('Mark watched', 'Als gesehen markieren')}
        </button>
      )}
    </>
  )
}

export function Detail({ ctx }: { ctx: Context }) {
  const {
    session: { api, userId },
    route,
    t,
  } = ctx
  const itemId = route.id!
  const [item, setItem] = useState<Item>()
  const [error, fail] = useState(false)
  const [extras, bonus] = useState<Item[]>([])
  const [similar, recommend] = useState<Item[]>([])
  const [trailers, offer] = useState<Item[]>([])
  const [seasons, tabs] = useState<Item[]>([])
  const [seasonId, choose] = useState<string>()
  const [queue, fill] = useState<Item[]>([])
  const [next, setNext] = useState<Item>()
  // Kept per account and title, so neither a choice nor a late answer reaches another one.
  const [picked, pick] = useState<{
    key: string
    selection: StartSelection
    version: ReturnType<typeof versionOf>
  }>()
  const [order, sort] = useState('original')
  const [filter, filterBy] = useState('')
  const library = getLibraryApi(api)
  const show = getShowApi(api)
  const seriesId = item?.Type === 'Series' ? item.Id : item?.SeriesId
  const playlist = item?.Type === 'Playlist'
  const [editable, allow] = useState(false)
  const [changing, change] = useState(false)
  useEffect(() => {
    if (!playlist) return
    const controller = new AbortController()
    void playlistAccess(ctx.session, itemId, controller.signal)
      .then((result) => {
        if (!controller.signal.aborted) allow(result === 'owner' || result === 'editor')
      })
      .catch(() => {})
    return () => controller.abort()
  }, [ctx.session, itemId, playlist, ctx.revision])
  const collection =
    !!item &&
    (playlist ||
      ['BoxSet', 'MusicAlbum', 'MusicArtist', 'Person', 'Folder', 'PhotoAlbum', 'Genre', 'Studio'].includes(
        item.Type ?? '',
      ))
  useEffect(() => {
    const controller = new AbortController()
    const opts = { signal: controller.signal }
    const args = { itemId, userId }
    fail(false)
    void library
      .getItem(args, opts)
      .then(({ data }) => {
        if (controller.signal.aborted) return
        setItem(data)
        if (data.Type === 'Series' || data.SeriesId) {
          const seriesId = data.SeriesId || itemId
          void Promise.all([
            show.getSeasons({ seriesId, userId, isMissing: false }, opts),
            show.getNextUp({ seriesId, userId, enableResumable: true, limit: 1 }, opts).catch(() => null),
          ])
            .then(([all, nextUp]) => {
              if (controller.signal.aborted) return
              const rows = all.data.Items ?? []
              const first = nextUp?.data.Items?.[0]
              setNext(first)
              tabs(rows)
              choose(
                (old) =>
                  old ??
                  (data.Type === 'Season'
                    ? itemId
                    : (data.SeasonId ??
                      first?.SeasonId ??
                      rows.find((r) => r.IndexNumber !== 0)?.Id ??
                      rows[0]?.Id)),
              )
            })
            .catch(() => {
              if (!controller.signal.aborted) fail(true)
            })
        }
        if (data.SpecialFeatureCount)
          void library
            .getSpecialFeatures(args, opts)
            .then((r) => bonus(r.data))
            .catch(() => {})
        if (data.Type === 'Movie' || data.Type === 'Series') {
          void library
            .getSimilarItems({ ...args, limit: 18 }, opts)
            .then((r) => recommend(r.data.Items ?? []))
            .catch(() => {})
          void library
            .getLocalTrailers(args, opts)
            .then((r) => offer(r.data))
            .catch(() => {})
        }
      })
      .catch(() => {
        if (!controller.signal.aborted) fail(true)
      })
    return () => controller.abort()
  }, [api, userId, itemId, ctx.revision])
  useEffect(() => {
    if (!item) return
    const controller = new AbortController()
    const opts = { signal: controller.signal }
    async function load() {
      if (seriesId && seasonId)
        return show.getEpisodes({ seriesId, seasonId, userId, isMissing: false }, opts)
      if (playlist) return getPlaylistApi(api).getPlaylistItems({ playlistId: itemId, userId }, opts)
      if (collection)
        return library.getItems(
          {
            userId,
            sortBy: ['ParentIndexNumber', 'IndexNumber', 'SortName'],
            ...(item?.Type === 'Person'
              ? { personIds: [itemId], recursive: true }
              : item?.Type === 'MusicArtist'
                ? { artistIds: [itemId], recursive: true }
                : item?.Type === 'Genre'
                  ? { genreIds: [itemId], recursive: true }
                  : item?.Type === 'Studio'
                    ? { studioIds: [itemId], recursive: true }
                    : { parentId: itemId }),
          },
          opts,
        )
    }
    void load()
      .then((r) => {
        if (!controller.signal.aborted) fill(r?.data.Items ?? [])
      })
      .catch(() => {
        if (!controller.signal.aborted) fail(true)
      })
    return () => controller.abort()
  }, [item, seriesId, seasonId, collection, playlist, userId, api, itemId])
  if (error)
    return (
      <button onClick={ctx.refresh}>
        {t('Loading failed. Retry', 'Laden fehlgeschlagen. Erneut versuchen')}
      </button>
    )
  if (!item) return <p role="status">{t('Loading…', 'Laden…')}</p>
  const playable = (i: Item) => !i.IsFolder && ['Audio', 'Video'].includes(i.MediaType ?? '')
  const rows = queue.filter(
    (i) => !filter || i.Name?.toLocaleLowerCase().includes(filter.toLocaleLowerCase()),
  )
  if (order === 'title') rows.sort((a, b) => (a.Name ?? '').localeCompare(b.Name ?? ''))
  if (order === 'reverse') rows.reverse()
  const tracks = rows.filter(playable)
  const target = playable(item)
    ? item
    : item.Type === 'Series'
      ? (next ?? tracks[0])
      : item.Type === 'Season'
        ? (tracks.find((i) => i.UserData?.PlaybackPositionTicks || !i.UserData?.Played) ?? tracks[0])
        : playlist || item.Type === 'MusicAlbum'
          ? tracks[0]
          : undefined
  const position = target && !playlist ? resumeSeconds(ctx.session, target) : 0
  const choiceKey = `${ctx.session.key}/${itemId}`
  const selection: StartSelection =
    picked?.key === choiceKey && item.Id === itemId ? validIn(picked.selection, item, picked.version) : {}
  const sourceId = selection.sourceId ?? item.MediaSources?.[0]?.Id ?? undefined
  const versionKey = JSON.stringify([choiceKey, sourceId])
  const start = (entry: Item, index?: number, seconds?: number) => {
    ctx.play({
      item: entry,
      seconds,
      // The choice belongs to this title only; queue entries and next titles stay automatic.
      ...(entry === item ? playChoice(selection) : {}),
      ...(collection && index !== undefined ? { queue: tracks, index } : {}),
      ...(playlist || item.Type === 'BoxSet' ? { playlist: true, seconds: seconds ?? 0 } : {}),
    })
  }
  const plainFolder =
    (item.Type === 'Folder' || item.Type === 'PhotoAlbum') &&
    !item.ImageTags?.Primary &&
    !item.ImageTags?.Thumb &&
    !item.BackdropImageTags?.length &&
    !item.ParentBackdropImageTags?.length
  const video = usesVideoThumbnail(item.Type ?? null)
  const meta = [
    episode(item, t),
    item.ProductionYear,
    item.OfficialRating,
    item.RunTimeTicks &&
      (video ? formatTime(seconds(item.RunTimeTicks)) : Math.round(item.RunTimeTicks / 6e8) + ' min'),
    item.CommunityRating && '★ ' + item.CommunityRating.toFixed(1),
  ].filter(Boolean)
  const unique = new Set(
    playlist && editable ? uniquePlaylistIds(queue.map((i) => i.PlaylistItemId ?? null)) : [],
  )
  const destination = (i: number, delta: number) =>
    moveDestination(i, delta, queue.length, order === 'original', filter)
  async function changeEntry(index: number, delta?: number) {
    const id = rows[index]?.PlaylistItemId
    if (!id || !unique.has(id.toLowerCase()) || changing) return
    const target = delta === undefined ? null : destination(index, delta)
    if (delta !== undefined && target == null) return
    if (delta === undefined && !confirm(t('Remove from this playlist?', 'Aus dieser Playlist entfernen?')))
      return
    change(true)
    try {
      const client = getPlaylistApi(api)
      if (target == null) await client.removeItemFromPlaylist({ playlistId: itemId, entryIds: [id] })
      else await client.moveItem({ playlistId: itemId, itemId: id, newIndex: target })
      const copy = [...queue]
      copy.splice(queue.indexOf(rows[index]), 1)
      if (target != null) copy.splice(target, 0, rows[index])
      fill((current) => (current === queue ? copy : current))
    } catch {
      ctx.notify(t('Could not update playlist', 'Playlist konnte nicht geändert werden'))
    } finally {
      change(false)
      ctx.refresh()
    }
  }
  return (
    <section className="detail">
      <div className={plainFolder ? undefined : video ? 'summary video' : 'summary'}>
        {!plainFolder && (
          <>
            <Art ctx={ctx} item={item} kind="Backdrop" className="backdrop" />
            <Art ctx={ctx} item={item} className={item.Type === 'Episode' ? 'poster still' : 'poster'} />
          </>
        )}
        <div>
          {item.SeriesId && (
            <button onClick={() => ctx.go({ page: 'detail', id: item.SeriesId! })}>{item.SeriesName}</button>
          )}
          <h1>{item.Name}</h1>
          <p>{meta.join(' · ')}</p>
          <div className="actions">
            {target && (
              <button className="primary" onClick={() => start(target, 0)}>
                <Play fill="currentColor" />
                {position
                  ? t('Resume', 'Fortsetzen') +
                    ' · ' +
                    (video ? formatTime(position) : Math.floor(position / 60) + ' min')
                  : t('Play', 'Abspielen')}{' '}
                {target !== item && episode(target, t)}
              </button>
            )}
            {target && position > 0 && (
              <button onClick={() => start(target, 0, 0)}>
                <RotateCcw />
                {t('From start', 'Von vorne')}
              </button>
            )}
            {tracks.length > 1 && (
              <button
                onClick={() => {
                  const q = [...tracks]
                  for (let i = q.length - 1; i > 0; i--) {
                    const j = Math.floor(Math.random() * (i + 1))
                    ;[q[i], q[j]] = [q[j], q[i]]
                  }
                  ctx.play({ item: q[0], queue: q, index: 0, playlist: true, seconds: 0 })
                }}
              >
                <Shuffle />
                {t('Shuffle', 'Zufällig')}
              </button>
            )}
          </div>
          {playable(item) && (
            <StartChoice
              ctx={ctx}
              item={item}
              selection={selection}
              change={(next) => pick({ key: choiceKey, selection: next, version: versionOf(item, next) })}
            />
          )}
        </div>
      </div>
      <div className="actions">
        <Marks ctx={ctx} item={item} />
        {playable(item) && (
          <>
            <DownloadButton key={versionKey} ctx={ctx} item={item} sourceId={sourceId} />
            <CastButton ctx={ctx} item={item} />
            <PlaylistButton ctx={ctx} item={item} />
          </>
        )}
        {trailers.map((trailer) => (
          <button key={trailer.Id} onClick={() => ctx.play({ item: trailer })}>
            {t('Trailer', 'Trailer')}
          </button>
        ))}
      </div>
      <div className="chips">
        {[...(item.GenreItems ?? []), ...(item.Studios ?? [])]
          .filter((i) => i.Id)
          .map((i) => (
            <button key={i.Id} onClick={() => ctx.go({ page: 'detail', id: i.Id })}>
              {i.Name}
            </button>
          ))}
      </div>
      <p className="overview">{item.Overview}</p>
      {video && playable(item) && !!item.Chapters?.length && (
        <section className="video-chapters">
          <h2>{t('Chapters', 'Kapitel')}</h2>
          <div>
            {item.Chapters.map((chapter, i) => {
              const time = seconds(chapter.StartPositionTicks)
              const next = item.Chapters?.[i + 1]
              const current =
                position > 0 && position >= time && (!next || position < seconds(next.StartPositionTicks))
              return (
                <button
                  key={i}
                  aria-current={current || undefined}
                  onClick={() => start(item, undefined, time)}
                >
                  {chapter.ImageTag && (
                    <img
                      alt=""
                      loading="lazy"
                      src={api.getUri(`/Items/${itemId}/Images/Chapter/${i}`, {
                        maxWidth: 240,
                        tag: chapter.ImageTag,
                      })}
                      onError={(event) => {
                        event.currentTarget.hidden = true
                      }}
                    />
                  )}
                  <span>{formatTime(time)}</span>
                  <strong>{chapter.Name?.trim() || t('Chapter {0}', 'Kapitel {0}', i + 1)}</strong>
                </button>
              )
            })}
          </div>
        </section>
      )}
      {!!item.MediaSources?.length && (
        <details>
          <summary>{t('Media information', 'Medieninformationen')}</summary>
          {item.MediaSources.map((s) => (
            <div key={s.Id}>
              <h3>{s.Name}</h3>
              {s.MediaStreams?.map((m) => (
                <p key={m.Index}>
                  {m.DisplayTitle || m.Title || m.Language} · {m.Codec}{' '}
                  {m.Width && m.Width + ' × ' + m.Height}
                </p>
              ))}
            </div>
          ))}
        </details>
      )}
      {playable(item) && item.MediaType === 'Video' && (
        <>
          <SubtitleSearch key={versionKey} ctx={ctx} itemId={itemId} sourceId={sourceId} />
          {!video && !!item.Chapters?.length && (
            <details>
              <summary>{t('Chapters', 'Kapitel')}</summary>
              <div className="actions">
                {item.Chapters.map((chapter, i) => (
                  <button
                    key={i}
                    onClick={() => start(item, undefined, (chapter.StartPositionTicks ?? 0) / 1e7)}
                  >
                    {chapter.Name || i + 1}
                  </button>
                ))}
              </div>
            </details>
          )}
        </>
      )}
      {seasons.length > 0 && (
        <div className="chips">
          {seasons.map((s) => (
            <button
              key={s.Id}
              className={seasonId === s.Id ? 'primary' : ''}
              onClick={() => {
                if (s.Id !== seasonId) {
                  fill([])
                  choose(s.Id)
                }
              }}
            >
              {s.Name}
            </button>
          ))}
        </div>
      )}
      {seriesId && seasonId && seasons.some((s) => s.Id === seasonId) && (
        <SeasonDownloadButton
          ctx={ctx}
          seriesId={seriesId}
          seasonId={seasonId}
          title={
            (item.SeriesName ?? (item.Type === 'Series' ? item.Name : '')) +
            ' · ' +
            seasons.find((s) => s.Id === seasonId)!.Name
          }
        />
      )}
      {playlist && (
        <div className="actions">
          <input
            type="search"
            placeholder={t('Filter playlist', 'Playlist filtern')}
            value={filter}
            onChange={(e) => filterBy(e.target.value)}
          />
          <select value={order} onChange={(e) => sort(e.target.value)}>
            <option value="original">{t('Original', 'Original')}</option>
            <option value="title">{t('Title', 'Titel')}</option>
            <option value="reverse">{t('Reverse', 'Umgekehrt')}</option>
          </select>
        </div>
      )}
      {seriesId || playlist || item.Type === 'MusicAlbum' ? (
        <div className="episodes">
          {rows.map((entry, i) => (
            <div
              className={
                'chapter' + (playlist ? ' playlist-entry' : '') + (entry.Id === item.Id ? ' here' : '')
              }
              key={
                entry.PlaylistItemId && unique.has(entry.PlaylistItemId.toLowerCase())
                  ? entry.PlaylistItemId
                  : entry.Id + ':' + i
              }
            >
              <button className="entry" onClick={() => ctx.go({ page: 'detail', id: entry.Id })}>
                <span className="frame">
                  <Art ctx={ctx} item={entry} kind="Thumb" />
                  <Progress item={entry} />
                </span>
                <span>
                  {entry.IndexNumber != null && entry.IndexNumber + '. '}
                  {entry.Name}
                  <small>{entry.RunTimeTicks ? Math.ceil(entry.RunTimeTicks / 6e8) + ' min' : ''}</small>
                </span>
                {entry.UserData?.Played && <Check />}
              </button>
              {playable(entry) && (
                <button
                  aria-label={t('Play', 'Abspielen') + ' ' + entry.Name}
                  onClick={() => start(entry, rows.slice(0, i).filter(playable).length)}
                >
                  <Play />
                </button>
              )}
              {entry.PlaylistItemId && unique.has(entry.PlaylistItemId.toLowerCase()) && (
                <>
                  {order === 'original' && !filter && (
                    <>
                      <button
                        aria-disabled={changing || undefined}
                        disabled={destination(i, -1) == null}
                        aria-label={t('Move up', 'Nach oben') + ' · ' + entry.Name}
                        onClick={() => void changeEntry(i, -1)}
                      >
                        <ArrowUp size={18} />
                      </button>
                      <button
                        aria-disabled={changing || undefined}
                        disabled={destination(i, 1) == null}
                        aria-label={t('Move down', 'Nach unten') + ' · ' + entry.Name}
                        onClick={() => void changeEntry(i, 1)}
                      >
                        <ArrowDown size={18} />
                      </button>
                    </>
                  )}
                  <button disabled={changing} onClick={() => void changeEntry(i)}>
                    {t('Remove', 'Entfernen')}
                  </button>
                </>
              )}
            </div>
          ))}
        </div>
      ) : (
        <Row ctx={ctx} title={t('Titles', 'Titel')} items={rows} />
      )}
      <Row ctx={ctx} title={t('Extras', 'Extras')} items={extras} wide />
      <Row
        ctx={ctx}
        title={t('Cast and crew', 'Besetzung und Team')}
        items={(item.People ?? [])
          .filter((p) => p.Id)
          .map((p) => ({
            Id: p.Id,
            Name: p.Name,
            Type: 'Person',
            AlbumArtist: p.Role,
            ImageTags: p.PrimaryImageTag ? { Primary: p.PrimaryImageTag } : undefined,
          }))}
      />
      <Row ctx={ctx} title={t('Similar titles', 'Ähnliche Titel')} items={similar} />
    </section>
  )
}
