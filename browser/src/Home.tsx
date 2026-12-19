import { useEffect, useState } from 'react'
import { getLibraryApi } from '@jellyfin/sdk/lib/utils/api/library-api'
import { nextUp, removeFromHome } from './HomeActions'
import { getUserViewApi } from '@jellyfin/sdk/lib/utils/api/user-view-api'
import {
  ArrowDown,
  ArrowUp,
  Eye,
  EyeOff,
  GalleryHorizontal,
  Info,
  List,
  Play,
  SlidersHorizontal,
  X,
} from 'lucide-react'
import type { Context, Item } from './contracts'
import { Card, Art, Row, episode, Progress } from './ui'
import { read } from './session'
import { homeRowOrder, moveHomeRow, toggleHiddenRow } from './generated/player.mjs'

const rowIds = (input: unknown): string[] =>
  Array.isArray(input) ? input.filter((id) => typeof id === 'string') : []

function HomeTile({
  ctx,
  item,
  row,
  list = false,
}: {
  ctx: Context
  item: Item
  row: string
  list?: boolean
}) {
  const [busy, wait] = useState(false)
  const { t } = ctx
  const next = row === 'next'
  const label = next
    ? t('Remove series from Next up', 'Serie aus „Als Nächstes“ entfernen')
    : t('Remove from Continue watching', 'Aus „Weiterschauen“ entfernen')
  const title = [item.SeriesName, episode(item, t), item.Name].filter(Boolean).join(' · ')
  async function remove() {
    const warning =
      !next || (item.UserData?.PlaybackPositionTicks ?? 0) > 0
        ? '\n' + t('This resets the playback position.', 'Die Wiedergabeposition wird zurückgesetzt.')
        : ''
    if (busy || !confirm(label + '?\n' + title + warning)) return
    wait(true)
    try {
      await removeFromHome(ctx.session, item, next)
    } catch {
      ctx.notify(t('Could not confirm removal', 'Entfernen konnte nicht bestätigt werden'))
    } finally {
      wait(false)
      ctx.refresh()
    }
  }
  return (
    <div className="media-tile wide">
      <Card ctx={ctx} item={item} kind="Thumb" list={list} />
      {item.Id && (!next || (!item.UserData?.Played && item.Type === 'Episode' && item.SeriesId)) && (
        <button
          className="card-remove"
          disabled={busy}
          title={label}
          aria-label={label + ' · ' + title}
          onClick={() => void remove()}
        >
          <X size={17} />
        </button>
      )}
    </div>
  )
}

type Shelf = { id: string; items: Item[]; title: string; wide?: boolean }
export function Home({ ctx }: { ctx: Context }) {
  const {
    t,
    session: { api, userId, key },
    settings,
    route,
  } = ctx
  const [rows, set] = useState<Shelf[]>([])
  const [libraries, views] = useState<Item[]>([])
  const [error, fail] = useState(false)
  const [loading, busy] = useState(true)
  const [edit, customize] = useState(false)
  const [order, reorder] = useState<string[]>(() => read('order.' + key, []))
  const parentId = route.id
  const layoutKey = 'homeList.' + key
  const [list, setList] = useState(() => read<boolean>(layoutKey, false) === true)
  function changeLayout(value: boolean) {
    setList(value)
    localStorage.setItem(layoutKey, JSON.stringify(value))
  }
  useEffect(() => {
    const controller = new AbortController()
    const opts = { signal: controller.signal }
    const library = getLibraryApi(api)
    const common = { userId, parentId, limit: 18, fields: ['Overview' as const] }
    busy(true)
    fail(false)
    async function load() {
      const resumeTask: Promise<Shelf> = library
        .getResumeItems({ ...common, mediaTypes: ['Video', 'Audio'] }, opts)
        .then((r) => ({
          id: 'resume',
          title: t('Continue watching', 'Weiterschauen'),
          items: r.data.Items ?? [],
          wide: true,
        }))
      const nextTask: Promise<Shelf> = nextUp(ctx.session, common, opts).then(({ items }) => ({
        id: 'next',
        title: t('Next up', 'Als Nächstes'),
        items,
        wide: true,
      }))
      // Prevent unhandled rejections if getUserViews rejects before Promise.allSettled runs.
      void resumeTask.catch(() => {})
      void nextTask.catch(() => {})
      const result = await getUserViewApi(api).getUserViews({ userId }, opts)
      const all = result.data.Items ?? []
      if (controller.signal.aborted) return
      views(all)
      const tasks: Promise<Shelf>[] = [
        resumeTask,
        nextTask,
        ...all
          .filter((l) => !parentId || l.Id === parentId)
          .map((l) =>
            library.getLatestMedia({ ...common, parentId: l.Id, groupItems: true }, opts).then((r) => ({
              id: l.Id!,
              title: t('Recently added in {0}', 'Neu in {0}', l.Name ?? ''),
              items: r.data,
            })),
          ),
      ]
      const results = await Promise.allSettled(tasks)
      if (controller.signal.aborted) return
      set(results.flatMap((r) => (r.status === 'fulfilled' ? [r.value] : [])))
      fail(results.some((r) => r.status === 'rejected'))
    }
    void load()
      .catch(() => {
        if (!controller.signal.aborted) fail(true)
      })
      .finally(() => {
        if (!controller.signal.aborted) busy(false)
      })
    return () => controller.abort()
  }, [api, userId, parentId, settings.language, ctx.revision])
  const byId = new Map(rows.filter((r) => !!r.id).map((r) => [r.id, r]))
  const ids = homeRowOrder([...byId.keys()], rowIds(order))
  const sorted = ids.map((id) => byId.get(id)!)
  const hidden = rowIds(settings.hidden)
  const visible = sorted.filter((row) => row.items.length && !hidden.includes(row.id))
  const feature =
    visible.find((row) => row.id === 'resume') ?? visible.find((row) => row.id === 'next') ?? visible[0]
  const hero = feature?.items[0]
  function move(i: number, d: number) {
    const moved = moveHomeRow(ids, ids[i], d)
    reorder(moved)
    localStorage.setItem('order.' + key, JSON.stringify(moved))
  }
  return (
    <>
      <div className="home-tools">
        <div className="chips">
          <button className={!parentId ? 'primary' : ''} onClick={() => ctx.go({ page: 'home' })}>
            {t('All', 'Alle')}
          </button>
          {libraries.map((lib) => (
            <button
              key={lib.Id}
              className={lib.Id === parentId ? 'primary' : ''}
              onClick={() => ctx.go({ page: 'home', id: lib.Id })}
            >
              {lib.Name}
            </button>
          ))}
        </div>
        <div className="home-layout" role="group" aria-label={t('Home layout', 'Startansicht')}>
          <button aria-pressed={!list} title={t('Rows', 'Reihen')} onClick={() => changeLayout(false)}>
            <GalleryHorizontal size={18} />
          </button>
          <button aria-pressed={list} title={t('List', 'Liste')} onClick={() => changeLayout(true)}>
            <List size={18} />
          </button>
        </div>
        <button
          aria-pressed={edit}
          aria-label={t('Customize home', 'Startseite anpassen')}
          onClick={() => customize(!edit)}
        >
          <SlidersHorizontal size={18} />
        </button>
      </div>
      {edit &&
        sorted.map((r, i) => (
          <div key={r.id} className="setting">
            {r.title}
            <div className="actions">
              <button
                aria-label={t('Move up', 'Nach oben')}
                disabled={!i || !!parentId}
                onClick={() => move(i, -1)}
              >
                <ArrowUp />
              </button>
              <button
                aria-label={t('Move down', 'Nach unten')}
                disabled={i === sorted.length - 1 || !!parentId}
                onClick={() => move(i, 1)}
              >
                <ArrowDown />
              </button>
              <button
                aria-label={t('Show or hide', 'Ein- oder ausblenden')}
                onClick={() =>
                  ctx.update({
                    hidden: toggleHiddenRow(hidden, r.id),
                  })
                }
              >
                {hidden.includes(r.id) ? <EyeOff /> : <Eye />}
              </button>
            </div>
          </div>
        ))}
      {error && (
        <div className="actions">
          <p role="alert">{t('Some rows could not load.', 'Einige Reihen konnten nicht geladen werden.')}</p>
          <button onClick={ctx.refresh}>{t('Retry', 'Erneut versuchen')}</button>
          <button onClick={() => ctx.go({ page: 'downloads' })}>{t('Downloads', 'Downloads')}</button>
        </div>
      )}
      {loading && !rows.length ? (
        <div className="skeleton" role="status">
          {t('Loading…', 'Laden…')}
        </div>
      ) : hero ? (
        <article className="feature">
          <Art key={hero.Id} ctx={ctx} item={hero} kind="Backdrop" />
          <div className="hero-body">
            <small>{feature.title}</small>
            <h1>{hero.SeriesName || hero.Name}</h1>
            <div>
              {[
                episode(hero, t),
                hero.SeriesName && hero.Name,
                hero.ProductionYear,
                hero.RunTimeTicks &&
                  Math.ceil((hero.RunTimeTicks - (hero.UserData?.PlaybackPositionTicks ?? 0)) / 6e8) + ' min',
              ]
                .filter(Boolean)
                .join(' · ')}
            </div>
            <p>{hero.Overview}</p>
            <div className="actions">
              {['Movie', 'Episode', 'Audio', 'Video', 'MusicVideo'].includes(hero.Type ?? '') && (
                <button className="primary" onClick={() => ctx.play({ item: hero })}>
                  <Play fill="currentColor" />
                  {hero.UserData?.PlaybackPositionTicks ? t('Resume', 'Fortsetzen') : t('Play', 'Abspielen')}
                </button>
              )}
              <button onClick={() => ctx.go({ page: 'detail', id: hero.Id })}>
                <Info />
                {t('Details', 'Details')}
              </button>
            </div>
          </div>
          <Progress item={hero} />
        </article>
      ) : !parentId && libraries.length > 0 ? (
        <section>
          <h2>{t('Libraries', 'Bibliotheken')}</h2>
          <div className="grid landscape">
            {libraries.map((lib) => (
              <Card key={lib.Id} ctx={ctx} item={lib} kind="Library" />
            ))}
          </div>
        </section>
      ) : (
        !error && <p>{t('No titles to show.', 'Keine Titel vorhanden.')}</p>
      )}
      {parentId && (
        <button
          className="open-library"
          onClick={() =>
            ctx.go({
              page: 'library',
              id: parentId,
              title: libraries.find((l) => l.Id === parentId)?.Name ?? '',
            })
          }
        >
          {t('Open library', 'Bibliothek öffnen')}
        </button>
      )}
      {visible.map((row) => (
        <Row
          key={row.id}
          ctx={ctx}
          {...row}
          list={list}
          render={
            row.id === 'resume' || row.id === 'next'
              ? (item) => <HomeTile ctx={ctx} item={item} row={row.id} list={list} key={item.Id} />
              : undefined
          }
          all={() => ctx.go({ page: 'shelf', title: row.title, id: row.id, parentId })}
        />
      ))}
    </>
  )
}

export function ShelfPage({ ctx }: { ctx: Context }) {
  const {
    route,
    session: { api, userId },
    t,
  } = ctx
  const [received, count] = useState(0)
  const wide = route.id === 'resume' || route.id === 'next'
  const [items, set] = useState<Item[]>([])
  const [limit, more] = useState(60)
  const [error, fail] = useState(false)
  const [loading, busy] = useState(true)
  useEffect(() => {
    const abort = new AbortController()
    const opts = { signal: abort.signal }
    const common = { userId, parentId: route.parentId, limit }
    const library = getLibraryApi(api)
    busy(true)
    fail(false)
    async function fetchItems() {
      if (route.id === 'resume')
        return (await library.getResumeItems({ ...common, mediaTypes: ['Video', 'Audio'] }, opts)).data.Items
      if (route.id === 'next') {
        const page = await nextUp(ctx.session, common, opts)
        if (!abort.signal.aborted) count(page.count)
        return page.items
      }
      return (await library.getLatestMedia({ ...common, parentId: route.id, groupItems: true }, opts)).data
    }
    void fetchItems()
      .then((data) => {
        if (!abort.signal.aborted) set(data ?? [])
      })
      .catch(() => {
        if (!abort.signal.aborted) fail(true)
      })
      .finally(() => {
        if (!abort.signal.aborted) busy(false)
      })
    return () => abort.abort()
  }, [api, userId, route, limit, ctx.revision])
  return (
    <section>
      <h1>{route.title}</h1>
      <div className={wide ? 'grid landscape' : 'grid'}>
        {items.map((item) =>
          wide ? (
            <HomeTile ctx={ctx} item={item} key={item.Id} row={route.id!} />
          ) : (
            <Card ctx={ctx} item={item} key={item.Id} />
          ),
        )}
      </div>
      {loading ? (
        <p>{t('Loading…', 'Laden…')}</p>
      ) : error ? (
        <button onClick={ctx.refresh}>{t('Retry', 'Erneut versuchen')}</button>
      ) : (
        (route.id === 'next' ? received : items.length) >= limit && (
          <button onClick={() => more(limit + 60)}>{t('More', 'Mehr')}</button>
        )
      )}
    </section>
  )
}
