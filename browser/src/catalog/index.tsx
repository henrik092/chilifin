import { useEffect, useMemo, useState } from 'react'
import { getUserViewApi } from '@jellyfin/sdk/lib/utils/api/user-view-api'
import { getLibraryApi } from '@jellyfin/sdk/lib/utils/api/library-api'
import { getGenreApi } from '@jellyfin/sdk/lib/utils/api/genre-api'
import { getStudioApi } from '@jellyfin/sdk/lib/utils/api/studio-api'
import { getFilterApi } from '@jellyfin/sdk/lib/utils/api/filter-api'
import type { QueryFilters } from '@jellyfin/sdk/lib/generated-client/models'
import { ArrowDown, ArrowUp, SlidersHorizontal, X } from 'lucide-react'
import { usesVideoThumbnail } from '../generated/player.mjs'
import type { Context, Item } from '../contracts'
import { Card } from '../ui'
import { read } from '../session'
import { Detail } from './Detail'
import {
  clean,
  descendingByDefault,
  empty,
  fields,
  itemsQuery,
  kinds as offeredKinds,
  letters,
  prune,
  qualities,
  ratings,
  sorts,
  type Filter,
} from './libraryFilter'
import './catalog.css'

export function Catalog({ ctx }: { ctx: Context }) {
  return ctx.route.page === 'detail' ? <Detail ctx={ctx} /> : <Browse ctx={ctx} />
}
const pageSize = 60
function Browse({ ctx }: { ctx: Context }) {
  const {
    t,
    route: { page, id, title, query },
    session: { api, userId, key },
  } = ctx
  const historyPage = page === 'history',
    search = page === 'search',
    library = page === 'library'
  const [section, changeSection] = useState('titles')
  const savedKey = 'filters.' + key + '.' + id
  const recentKey = 'recent.' + key
  // Raw stored value; a changed account or library key reads its own entry (no stale filter).
  const [stored, set] = useState(() => ({
    key: savedKey,
    value: library ? read<unknown>(savedKey, empty) : empty,
  }))
  const [term, type] = useState(query ?? history.state?.term ?? '')
  const [recent, remember] = useState<string[]>(() => read(recentKey, []))
  const [expanded, toggle] = useState(false)
  const [options, fill] = useState<QueryFilters>()
  const [items, show] = useState<Item[]>([])
  const [error, fail] = useState(false)
  const [loading, busy] = useState(true)
  const [pages, more] = useState(history.state?.pages ?? 1)
  const [total, count] = useState(0)
  // undefined while the library item loads, null when that failed.
  const [collection, parent] = useState<Item | null>()
  const text = term.trim()
  // Sorts, types and filters follow the shared LibraryRules (player-core), like the PC app.
  const scope = library
    ? ctx.route.homeVideoFolder
      ? 'homevideos'
      : (collection?.CollectionType ?? '')
    : page === 'favorites'
      ? 'favorites'
      : search
        ? 'search'
        : ''
  const raw: unknown =
    stored.key === savedKey ? stored.value : library ? read<unknown>(savedKey, empty) : empty
  const typedYear =
    raw && typeof raw === 'object' && typeof (raw as Filter).year === 'string' ? (raw as Filter).year : ''
  // A stable object per content, so loading the filter lists alone never reloads the grid.
  const filterKey = JSON.stringify(prune(clean(raw, scope), library ? options : undefined))
  const filters = useMemo(() => JSON.parse(filterKey) as Filter, [filterKey])
  const offered = new Set<string>(fields(scope, filters.kind))
  // Titles wait for the library type: until then the rules of a plain folder would apply.
  const waiting = library && !!id && collection === undefined
  function change(update: Partial<Filter>) {
    // Keep a partly typed year in storage and in the field; the query ignores it until complete.
    const value = { ...filters, year: typedYear, ...update }
    set({ key: savedKey, value })
    more(1)
    if (library) localStorage.setItem(savedKey, JSON.stringify(value))
  }
  function store(values: string[]) {
    remember(values)
    localStorage.setItem(recentKey, JSON.stringify(values))
  }
  function storeSearch() {
    if (search && text) store([text, ...recent.filter((q) => q !== text)].slice(0, 12))
  }
  useEffect(() => {
    history.replaceState({ ...history.state, term, pages }, '')
  }, [term, pages])
  useEffect(() => {
    if (!library || !id) return
    const abort = new AbortController()
    void getLibraryApi(api)
      .getItem({ itemId: id, userId }, { signal: abort.signal })
      .then((r) => {
        if (!abort.signal.aborted) parent(r.data)
      })
      .catch(() => {
        if (!abort.signal.aborted) parent(null)
      })
    return () => abort.abort()
  }, [id, userId, api, library])
  useEffect(() => {
    if (!library || !id || !expanded || options) return
    const abort = new AbortController()
    void getFilterApi(api)
      .getQueryFilters({ parentId: id, userId, recursive: true }, { signal: abort.signal })
      .then((r) => {
        if (!abort.signal.aborted) fill(r.data)
      })
      .catch(() => {})
    return () => abort.abort()
  }, [id, userId, api, library, expanded, options])
  useEffect(() => {
    if (waiting) return
    const controller = new AbortController()
    const opts = { signal: controller.signal }
    busy(true)
    fail(false)
    const limit = pageSize * pages
    async function load() {
      if (search && !text) {
        show([])
        count(0)
        return
      }
      const result =
        page === 'libraries'
          ? await getUserViewApi(api).getUserViews({ userId }, opts)
          : section === 'genres'
            ? await getGenreApi(api).getGenres(
                { parentId: id, userId, limit, searchTerm: text || undefined },
                opts,
              )
            : section === 'studios'
              ? await getStudioApi(api).getStudios(
                  { parentId: id, userId, limit, searchTerm: text || undefined },
                  opts,
                )
              : await getLibraryApi(api).getItems(
                  {
                    userId,
                    parentId: library ? id : undefined,
                    limit,
                    enableUserData: true,
                    fields: library ? ['PrimaryImageAspectRatio'] : undefined,
                    isMissing: false,
                    ...(text && { searchTerm: text }),
                    ...(historyPage
                      ? {
                          recursive: true,
                          sortBy: ['DatePlayed'],
                          sortOrder: ['Descending'],
                          includeItemTypes: ['Movie', 'Episode', 'Video', 'Audio', 'MusicVideo'],
                        }
                      : itemsQuery(filters, scope, !!text)),
                  },
                  opts,
                )
      if (controller.signal.aborted) return
      const found = result.data.Items ?? []
      const rows = historyPage ? found.filter((item) => item.UserData?.LastPlayedDate) : found
      show(rows)
      count(rows.length < found.length ? rows.length : (result.data.TotalRecordCount ?? rows.length))
    }
    const timer = setTimeout(
      () =>
        void load()
          .catch(() => {
            if (!controller.signal.aborted) fail(true)
          })
          .finally(() => {
            if (!controller.signal.aborted) busy(false)
          }),
      search ? 280 : 0,
    )
    return () => {
      clearTimeout(timer)
      controller.abort()
    }
  }, [
    scope,
    waiting,
    api,
    userId,
    section,
    filters,
    text,
    pages,
    ctx.revision,
    id,
    page,
    search,
    library,
    historyPage,
  ])
  const heading =
    title ||
    collection?.Name ||
    (search
      ? t('Search', 'Suche')
      : historyPage
        ? t('History', 'Verlauf')
        : page === 'favorites'
          ? t('Favorites', 'Favoriten')
          : t('Libraries', 'Bibliotheken'))
  const sortNames = {
    SortName: t('Name', 'Titel'),
    DateCreated: t('Date added', 'Hinzugefügt'),
    CommunityRating: t('Rating', 'Bewertung'),
    PremiereDate: t('Release', 'Premiere'),
    Runtime: t('Runtime', 'Laufzeit'),
    DatePlayed: t('Last played', 'Zuletzt gespielt'),
    PlayCount: t('Plays', 'Wiedergaben'),
    DateLastContentAdded: t('Last episode added', 'Neueste Folge'),
  } as Record<string, string>
  const kinds = {
    Movie: t('Movies', 'Filme'),
    Series: t('Series', 'Serien'),
    Episode: t('Episodes', 'Folgen'),
    BoxSet: t('Collections', 'Sammlungen'),
    MusicAlbum: t('Albums', 'Alben'),
    Audio: t('Tracks', 'Musiktitel'),
    Video: t('Videos', 'Videos'),
    MusicVideo: t('Music videos', 'Musikvideos'),
    Playlist: t('Playlists', 'Playlists'),
    Person: t('People', 'Personen'),
  } as Record<string, string>
  const select = (k: keyof Filter, label: string, values: Record<string, string>) =>
    offered.has(k) && (
      <select aria-label={label} value={String(filters[k])} onChange={(e) => change({ [k]: e.target.value })}>
        <option value="">{label}</option>
        {Object.entries(values).map(([v, name]) => (
          <option key={v} value={v}>
            {name}
          </option>
        ))}
      </select>
    )
  // Use a stable sample so loading another page never changes the column count.
  const landscape =
    library &&
    items
      .slice(0, 24)
      .every(
        (item) =>
          item.Type !== 'Episode' &&
          (item.PrimaryImageAspectRatio != null
            ? item.PrimaryImageAspectRatio >= 1.2
            : item.Type === 'Folder' ||
              item.Type === 'CollectionFolder' ||
              usesVideoThumbnail(item.Type ?? null)),
      )
  const homeVideos = scope === 'homevideos' && section === 'titles'
  const cardArt = page === 'libraries' ? 'Library' : homeVideos || landscape ? 'Landscape' : 'Poster'
  const dateFormat = historyPage
    ? new Intl.DateTimeFormat(ctx.settings.language, { dateStyle: 'long' })
    : undefined
  const groups = new Map<string, Item[]>()
  for (const item of items) {
    const group = dateFormat ? dateFormat.format(new Date(item.UserData!.LastPlayedDate!)) : ''
    if (!groups.has(group)) groups.set(group, [])
    groups.get(group)!.push(item)
  }
  return (
    <section className="catalog">
      <h1>{heading}</h1>
      {(search || library) && (
        <form
          className="actions"
          onSubmit={(e) => {
            e.preventDefault()
            storeSearch()
          }}
        >
          <input
            autoFocus={search}
            type="search"
            aria-label={t('Search titles', 'Titel suchen')}
            placeholder={t('Search titles', 'Titel suchen')}
            value={term}
            onChange={(e) => {
              type(e.target.value)
              more(1)
            }}
          />
          <button type="submit">{t('Search', 'Suchen')}</button>
        </form>
      )}
      {search && !text && recent.length > 0 && (
        <div className="chips">
          {recent.map((q) => (
            <button key={q} onClick={() => type(q)}>
              {q}
            </button>
          ))}
          <button aria-label={t('Clear searches', 'Suchverlauf löschen')} onClick={() => store([])}>
            <X />
          </button>
        </div>
      )}
      {library && (
        <div className="chips">
          {Object.entries({
            titles: t('Titles', 'Titel'),
            genres: t('Genres', 'Genres'),
            studios: t('Studios', 'Studios'),
          }).map(([v, n]) => (
            <button
              className={section === v ? 'primary' : ''}
              key={v}
              onClick={() => {
                changeSection(v)
                more(1)
              }}
            >
              {n}
            </button>
          ))}
        </div>
      )}
      {section === 'titles' && (library || page === 'favorites' || (search && !!text)) && (
        <div className="filters actions">
          <select
            aria-label={t('Sort by', 'Sortierung')}
            value={filters.sort}
            onChange={(e) =>
              change({ sort: e.target.value as Filter['sort'], desc: descendingByDefault(e.target.value) })
            }
          >
            {sorts(scope, filters.kind).map((v) => (
              <option key={v} value={v}>
                {sortNames[v] ?? v}
              </option>
            ))}
          </select>
          <button
            aria-label={t('Reverse order', 'Reihenfolge umkehren')}
            onClick={() => change({ desc: !filters.desc })}
          >
            {filters.desc ? <ArrowDown /> : <ArrowUp />}
          </button>
          <button aria-expanded={expanded} onClick={() => toggle(!expanded)}>
            <SlidersHorizontal />
            {t('Filter', 'Filter')}
          </button>
          {expanded && (
            <>
              <div className="actions">
                {select(
                  'kind',
                  t('All types', 'Alle Typen'),
                  Object.fromEntries(offeredKinds(scope).map((k) => [k, kinds[k] ?? k])),
                )}
                {select(
                  'letter',
                  t('Initial', 'Anfangsbuchstabe'),
                  Object.fromEntries(letters().map((c) => [c, c])),
                )}
                {select('watched', t('Watched state', 'Gesehen-Status'), {
                  yes: t('Watched', 'Gesehen'),
                  no: t('Unwatched', 'Ungesehen'),
                })}
                {offered.has('favorite') && (
                  <label className="actions">
                    <input
                      type="checkbox"
                      checked={filters.favorite}
                      onChange={(e) => change({ favorite: e.target.checked })}
                    />
                    {t('Favorites only', 'Nur Favoriten')}
                  </label>
                )}
                {!!options?.Genres?.length &&
                  select(
                    'genre',
                    t('Genre', 'Genre'),
                    Object.fromEntries(options.Genres.map((x) => [x.Id, x.Name])),
                  )}
                {!!options?.Tags?.length &&
                  select('tag', t('Tag', 'Tag'), Object.fromEntries(options.Tags.map((x) => [x, x])))}
                {!!options?.AudioLanguages?.length &&
                  select(
                    'audio',
                    t('Audio', 'Audio'),
                    Object.fromEntries(options.AudioLanguages.map((x) => [x.Value, x.Name])),
                  )}
                {!!options?.SubtitleLanguages?.length &&
                  select(
                    'subtitle',
                    t('Subtitles', 'Untertitel'),
                    Object.fromEntries(options.SubtitleLanguages.map((x) => [x.Value, x.Name])),
                  )}
                {select(
                  'quality',
                  t('Resolution', 'Auflösung'),
                  Object.fromEntries(qualities().map((q) => [q, q.toUpperCase()])),
                )}
                {select(
                  'rating',
                  t('Minimum rating', 'Mindestwertung'),
                  Object.fromEntries(ratings().map((r) => [r, `${r}+`])),
                )}
                {offered.has('year') && (
                  <input
                    aria-label={t('Year', 'Jahr')}
                    type="number"
                    placeholder={t('Year', 'Jahr')}
                    min="1800"
                    max="2100"
                    value={typedYear}
                    onChange={(e) => change({ year: e.target.value })}
                  />
                )}
                <button onClick={() => change(empty)}>{t('Reset', 'Zurücksetzen')}</button>
              </div>
            </>
          )}
        </div>
      )}
      {error ? (
        <button onClick={ctx.refresh}>
          {t('Loading failed. Retry', 'Laden fehlgeschlagen. Erneut versuchen')}
        </button>
      ) : (
        <>
          {!loading && !items.length && (!search || text) && <p>{t('No results', 'Keine Treffer')}</p>}
          {[...groups].map(([group, rows]) => (
            <div key={group}>
              {group && <h2>{group}</h2>}
              <div className={cardArt === 'Poster' ? 'grid' : 'grid landscape'} onClickCapture={storeSearch}>
                {rows.map((item) => (
                  <Card ctx={ctx} key={item.Id} item={item} kind={cardArt} homeVideos={homeVideos} />
                ))}
              </div>
            </div>
          ))}
          {loading ? (
            <p role="status">{t('Loading…', 'Laden…')}</p>
          ) : (
            items.length < total && (
              <button className="more" onClick={() => more(pages + 1)}>
                {t('Show more', 'Mehr anzeigen')} · {items.length} / {total}
              </button>
            )
          )}
        </>
      )}
    </section>
  )
}
