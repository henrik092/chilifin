import { useEffect, useState } from 'react'
import { Download, Play, Trash2, X } from 'lucide-react'
import { getShowApi } from '@jellyfin/sdk/lib/utils/api/show-api'
import type { Context, Item, Session } from './contracts'
import { selectAudio, selectSubtitle, tracksOf, trackName } from './player/model'
import { download, hasDownload, list, remove, type Download as Stored } from './storage'
import { conversionLine, readConversion } from './offlineSubtitles'
import { reconcile, resumeSeconds, pending } from './progress'
import {
  episodeSelection,
  missingEpisodes,
  runSeason,
  seasonLanguages,
  seasonSize,
  type SeasonResult,
  type SeasonTracks,
} from './seasonDownloads'
import { versionLabel } from './generated/player.mjs'
import './downloads.css'
const jobs = new Map<string, { owner: string; item: Item; controller: AbortController; bytes: number }>()
const signal = () => window.dispatchEvent(new Event('chili-files'))
const size = (n: number) => (n / 1048576).toFixed(1) + ' MB'
// Byte counts change many times per second. They stay on the job and only redraw the page,
// at most four times a second; the stored list is read again only when a job starts or ends.
let drawing: ReturnType<typeof setTimeout> | undefined
export function bytesChanged() {
  drawing ??= setTimeout(() => {
    drawing = undefined
    window.dispatchEvent(new Event('chili-download-bytes'))
  }, 250)
}
// Reads the stored list on every change. A late answer never replaces a newer one.
export function watchFiles(s: Session, show: (rows: Stored[]) => void, fail: () => void) {
  let latest = 0
  function load() {
    const request = ++latest
    void list(s).then(
      (rows) => {
        if (request === latest) show(rows)
      },
      () => {
        if (request === latest) fail()
      },
    )
  }
  load()
  window.addEventListener('chili-files', load)
  return () => {
    latest = -1
    window.removeEventListener('chili-files', load)
  }
}
function useFiles(ctx: Context) {
  const [rows, set] = useState<Stored[]>([])
  const [error, fail] = useState(false)
  useEffect(() => watchFiles(ctx.session, set, () => fail(true)), [ctx.session])
  return { rows, error }
}
type Selection = Parameters<typeof download>[3]
// Resolves true once saved and false when cancelled or already running. Failures reject.
// `outer` cancels the job as well (a season run passes its own signal).
export async function saveOffline(
  session: Session,
  item: Item,
  compact: boolean,
  selection: Selection,
  outer?: AbortSignal,
) {
  const id = session.key + item.Id
  if (jobs.has(id) || outer?.aborted) return false
  const job = { controller: new AbortController(), owner: session.key, item, bytes: 0 }
  const stop = () => job.controller.abort()
  outer?.addEventListener('abort', stop)
  jobs.set(id, job)
  signal()
  try {
    void navigator.storage.persist?.().catch(() => {})
    await download(session, item, compact, selection, job.controller.signal, (n) => {
      job.bytes = n
      bytesChanged()
    })
    return true
  } catch (error) {
    if (job.controller.signal.aborted) return false
    throw error
  } finally {
    outer?.removeEventListener('abort', stop)
    jobs.delete(id)
    signal()
  }
}
export function abortDownloads(owner: string) {
  if (season?.owner === owner) season.controller.abort()
  for (const job of jobs.values()) if (job.owner === owner) job.controller.abort()
}

// At most one season runs at a time, and its episodes load one after another.
type SeasonRun = {
  owner: string
  seasonId: string
  title: string
  total: number
  index: number
  current?: Item
  controller: AbortController
}
let season: SeasonRun | undefined
const seasonChanged = () => window.dispatchEvent(new Event('chili-season'))
export const runningSeason = () => season
/**
 * Starts saving the given episodes for the account of `session`. Resolves undefined when another
 * season is still running. Every episode is checked against the stored list right before it
 * starts, so finished files are kept and a new run only loads what is missing.
 */
export async function saveSeason(
  session: Session,
  info: { seasonId: string; title: string },
  episodes: Item[],
  compact: boolean,
  pick: (episode: Item) => Selection,
): Promise<SeasonResult | undefined> {
  if (season || !session.canDownload) return undefined
  const run: SeasonRun = {
    owner: session.key,
    ...info,
    total: episodes.length,
    index: 0,
    controller: new AbortController(),
  }
  season = run
  seasonChanged()
  try {
    return await runSeason(episodes, {
      signal: run.controller.signal,
      isStored: (e) => hasDownload(session, e),
      save: (e) =>
        saveOffline(
          session,
          { ...e, Container: e.Container ?? e.MediaSources?.[0]?.Container },
          compact,
          pick(e),
          run.controller.signal,
        ),
      step: (e, index) => {
        run.current = e
        run.index = index
        seasonChanged()
      },
    })
  } finally {
    if (season === run) season = undefined
    seasonChanged()
  }
}
function useSeason() {
  const [, redraw] = useState(0)
  useEffect(() => {
    const update = () => redraw((n) => n + 1)
    window.addEventListener('chili-season', update)
    window.addEventListener('chili-download-bytes', update)
    return () => {
      window.removeEventListener('chili-season', update)
      window.removeEventListener('chili-download-bytes', update)
    }
  }, [])
  return season
}
function SeasonProgress({ ctx, run }: { ctx: Context; run: SeasonRun }) {
  const { t } = ctx
  const job = run.current && jobs.get(ctx.session.key + run.current.Id)
  return (
    <div className="setting season-progress" role="status">
      <div>
        <strong>{run.title}</strong>
        <small>
          {t('Episode', 'Folge')} {run.index + 1} / {run.total}
          {run.current?.Name && ' · ' + run.current.Name}
          {job && ' · ' + size(job.bytes)}
        </small>
        <progress max={run.total} value={run.index} />
      </div>
      <button onClick={() => run.controller.abort()}>
        <X />
        {t('Cancel', 'Abbrechen')}
      </button>
    </div>
  )
}
type Plan = { episodes: Item[]; free?: number }
/** "Download season" next to the season tabs. Loads the episode list only when opened. */
export function SeasonDownloadButton({
  ctx,
  seriesId,
  seasonId,
  title,
}: {
  ctx: Context
  seriesId: string
  seasonId: string
  title: string
}) {
  const { t, session } = ctx
  const run = useSeason()
  const [open, setOpen] = useState(false)
  const [plan, setPlan] = useState<Plan>()
  const [failed, fail] = useState(false)
  const [tracks, setTracks] = useState<SeasonTracks>({ audio: '', subtitle: '' })
  useEffect(() => {
    setPlan(undefined)
    fail(false)
    if (!open) return
    const controller = new AbortController()
    void (async () => {
      const [{ data }, rows] = await Promise.all([
        getShowApi(session.api).getEpisodes(
          {
            seriesId,
            seasonId,
            userId: session.userId,
            isMissing: false,
            fields: ['MediaSources', 'CanDownload'],
          },
          { signal: controller.signal },
        ),
        list(session),
      ])
      const stored = new Set(rows.map((r) => r.item.Id!))
      const episodes = missingEpisodes(data.Items ?? [], stored, (id) => jobs.has(session.key + id))
      const estimate = await navigator.storage.estimate?.().catch(() => undefined)
      const free = estimate?.quota != null ? estimate.quota - (estimate.usage ?? 0) : undefined
      if (!controller.signal.aborted) setPlan({ episodes, free })
    })().catch(() => {
      if (!controller.signal.aborted) fail(true)
    })
    return () => controller.abort()
  }, [open, session, seriesId, seasonId])
  useEffect(() => setOpen(false), [session.key, seasonId])
  if (!session.canDownload || !navigator.storage) return null
  if (run?.owner === session.key && run.seasonId === seasonId) return <SeasonProgress ctx={ctx} run={run} />
  // One season at a time: no second list request while another one runs.
  if (run)
    return (
      <div className="actions">
        <button onClick={() => ctx.go({ page: 'downloads' })}>
          <Download />
          {t('Season download running', 'Staffel-Download läuft')}
        </button>
      </div>
    )
  if (!open)
    return (
      <div className="actions">
        <button onClick={() => setOpen(true)}>
          <Download />
          {t('Download season', 'Staffel herunterladen')}
        </button>
      </div>
    )
  const close = (
    <button aria-label={t('Close', 'Schließen')} onClick={() => setOpen(false)}>
      <X />
    </button>
  )
  if (failed)
    return (
      <div className="actions download-choices">
        <span role="alert">{t('Episodes could not be loaded.', 'Folgen konnten nicht geladen werden.')}</span>
        {close}
      </div>
    )
  if (!plan)
    return (
      <div className="actions download-choices">
        <span role="status">{t('Loading…', 'Laden…')}</span>
        {close}
      </div>
    )
  const { episodes, free } = plan
  if (!episodes.length)
    return (
      <div className="actions download-choices">
        <span>
          {t(
            'All episodes of this season are saved or downloading.',
            'Alle Folgen dieser Staffel sind gespeichert oder werden geladen.',
          )}
        </span>
        <button onClick={() => ctx.go({ page: 'downloads' })}>Downloads</button>
        {close}
      </div>
    )
  const original = seasonSize(episodes, false)
  const smaller = seasonSize(episodes, true)
  const allowed = episodes.every((e) => e.CanDownload !== false)
  const audio = seasonLanguages(episodes, 'Audio')
  const subtitles = seasonLanguages(episodes, 'Subtitle')
  const name = (track: (typeof audio)[number]) =>
    trackName(track, ctx.settings.language, track.Language ?? '')
  async function start(compact: boolean) {
    setOpen(false)
    const settings = ctx.settings
    const result = await saveSeason(session, { seasonId, title }, episodes, compact, (e) =>
      episodeSelection(e, tracks, settings),
    )
    if (!result) return ctx.notify(t('Another season is downloading.', 'Eine andere Staffel wird geladen.'))
    if (result.outcome === 'cancelled')
      ctx.notify(
        t(
          'Season download cancelled. Saved episodes stay.',
          'Staffel-Download abgebrochen. Gespeicherte Folgen bleiben.',
        ),
      )
    else if (result.failed)
      ctx.notify(
        t(
          `${result.saved} saved, ${result.failed} failed. Check space and permissions.`,
          `${result.saved} gespeichert, ${result.failed} fehlgeschlagen. Speicherplatz und Rechte prüfen.`,
        ),
      )
    else ctx.notify(t('Saved offline', 'Offline gespeichert') + ': ' + result.saved)
  }
  const tight = (bytes: number) => free != null && bytes > free
  return (
    <div className="actions download-choices">
      <strong>
        {episodes.length === 1
          ? t('1 episode not saved yet', '1 Folge noch nicht gespeichert')
          : t(
              `${episodes.length} episodes not saved yet`,
              `${episodes.length} Folgen noch nicht gespeichert`,
            )}
      </strong>
      <button disabled={!allowed} onClick={() => void start(false)}>
        Original{original > 0 && ' · ' + size(original)}
      </button>
      {audio.length > 1 && (
        <label>
          {t('MP4 audio', 'MP4-Ton')}{' '}
          <select value={tracks.audio} onChange={(e) => setTracks({ ...tracks, audio: e.target.value })}>
            <option value="">{t('As in settings', 'Wie in den Einstellungen')}</option>
            {audio.map((a) => (
              <option key={a.Language!} value={a.Language!}>
                {name(a)}
              </option>
            ))}
          </select>
        </label>
      )}
      {subtitles.length > 0 && (
        <label>
          {t('Burn into MP4', 'In MP4 einbrennen')}{' '}
          <select
            value={tracks.subtitle}
            onChange={(e) => setTracks({ ...tracks, subtitle: e.target.value })}
          >
            <option value="">{t('As in settings', 'Wie in den Einstellungen')}</option>
            <option value="off">{t('Off', 'Aus')}</option>
            {subtitles.map((a) => (
              <option key={a.Language!} value={a.Language!}>
                {name(a)}
              </option>
            ))}
          </select>
        </label>
      )}
      <button onClick={() => void start(true)}>
        {t('Smaller', 'Kleiner')} · MP4 720p{smaller > 0 && ' · ≈ ' + size(smaller)}
      </button>
      {close}
      <small>
        {!allowed &&
          t(
            'The server does not allow the original file for every episode. ',
            'Der Server erlaubt nicht bei jeder Folge die Originaldatei. ',
          )}
        {(tight(original) || tight(smaller)) &&
          t(
            'The browser may not have enough space for all episodes. ',
            'Der Browser hat womöglich nicht genug Platz für alle Folgen. ',
          )}
        {subtitles.length > 0 &&
          t(
            'A burned-in subtitle is part of the MP4 and cannot be turned off later. ',
            'Ein eingebrannter Untertitel gehört fest zum MP4 und lässt sich später nicht ausschalten. ',
          )}
        {t(
          'Episodes load one after another. Keep the tab open; you can cancel at any time.',
          'Die Folgen laden nacheinander. Lass den Tab geöffnet, Abbrechen geht jederzeit.',
        )}
      </small>
    </div>
  )
}
if (typeof window !== 'undefined') {
  window.addEventListener('chili-abort-downloads', (e) => {
    const owner = (e as CustomEvent<string>).detail
    if (owner) abortDownloads(owner)
  })
}
export function DownloadButton({ ctx, item, sourceId }: { ctx: Context; item: Item; sourceId?: string }) {
  const { t, session } = ctx
  const [choose, set] = useState(false)
  const { rows, error } = useFiles(ctx)
  const source = item.MediaSources?.find((s) => s.Id === sourceId) ?? item.MediaSources?.[0]
  const streams = source?.MediaStreams ?? item.MediaStreams ?? []
  const audio = tracksOf(streams, 'Audio')
  const subtitles = tracksOf(streams, 'Subtitle')
  const [sound, setSound] = useState<number>()
  const [sub, setSub] = useState<number>()
  const preferred = selectAudio(
    audio,
    ctx.settings.audio,
    source?.DefaultAudioStreamIndex,
    ctx.settings.profileLanguages?.audio,
  )
  const audioStreamIndex = sound ?? preferred?.Index
  const subtitleStreamIndex =
    sub ??
    selectSubtitle(
      subtitles,
      ctx.settings,
      audio.find((a) => a.Index === audioStreamIndex),
      source?.DefaultSubtitleStreamIndex,
      audio.find((track) => track.Index === source?.DefaultAudioStreamIndex),
    )?.Index ??
    -1
  const id = session.key + item.Id
  if (!session.canDownload || error || !navigator.storage) return null
  const present = rows.find((r) => r.item.Id === item.Id)
  const version = versionLabel(source?.Name ?? null, (item.MediaSources?.length ?? 0) > 1)
  if (jobs.has(id) || present)
    return (
      <button onClick={() => ctx.go({ page: 'downloads' })}>
        <Download />
        Downloads{present?.version && ' · ' + present.version}
      </button>
    )
  async function start(compact: boolean) {
    set(false)
    try {
      const selection = { mediaSourceId: source?.Id ?? undefined, audioStreamIndex, subtitleStreamIndex }
      if (await saveOffline(session, item, compact, selection))
        ctx.notify(t('Saved offline', 'Offline gespeichert'))
    } catch {
      ctx.notify(
        t(
          'Download failed. Check space and permissions.',
          'Download fehlgeschlagen. Speicherplatz und Rechte prüfen.',
        ),
      )
    }
  }
  return choose ? (
    <div className="actions download-choices">
      {version && (
        <span>
          {t('Version', 'Version')} · {version}
        </span>
      )}
      <button onClick={() => void start(false)}>Original</button>
      {item.MediaType !== 'Audio' && (
        <>
          {audio.length > 0 && (
            <label>
              {t('MP4 audio', 'MP4-Ton')}{' '}
              <select value={audioStreamIndex} onChange={(e) => setSound(Number(e.target.value))}>
                {audio.map((a) => (
                  <option key={a.Index} value={a.Index}>
                    {a.DisplayTitle || trackName(a, ctx.settings.language, String(a.Index))}
                  </option>
                ))}
              </select>
            </label>
          )}
          {subtitles.length > 0 && (
            <label>
              {t('Burn into MP4', 'In MP4 einbrennen')}{' '}
              <select value={subtitleStreamIndex} onChange={(e) => setSub(Number(e.target.value))}>
                <option value="-1">{t('Off', 'Aus')}</option>
                {subtitles.map((a) => (
                  <option key={a.Index} value={a.Index}>
                    {a.DisplayTitle || trackName(a, ctx.settings.language, String(a.Index))}
                  </option>
                ))}
              </select>
            </label>
          )}
          <button onClick={() => void start(true)}>{t('Smaller', 'Kleiner')} · MP4 720p</button>
        </>
      )}
      <button aria-label={t('Cancel', 'Abbrechen')} onClick={() => set(false)}>
        <X />
      </button>
      <small>
        {item.MediaType !== 'Audio' &&
          subtitles.length > 0 &&
          t(
            'A burned-in subtitle is part of the MP4 and cannot be turned off later. ',
            'Ein eingebrannter Untertitel gehört fest zum MP4 und lässt sich später nicht ausschalten. ',
          )}
        {t(
          'Original requires browser-compatible codecs. Keep the tab open.',
          'Das Original benötigt passende Browser-Codecs. Lass den Tab geöffnet.',
        )}
      </small>
    </div>
  ) : (
    <button onClick={() => set(true)}>
      <Download />
      Download
    </button>
  )
}
export function Downloads({ ctx }: { ctx: Context }) {
  const { rows, error } = useFiles(ctx)
  const { session, t } = ctx
  const [version, redraw] = useState(0)
  const ids = rows.map((r) => r.item.Id!).join(',')
  useEffect(() => {
    const update = () => redraw((n) => n + 1)
    window.addEventListener('chili-progress', update)
    window.addEventListener('chili-download-bytes', update)
    if (ids && navigator.onLine) void reconcile(session, ids.split(','))
    return () => {
      window.removeEventListener('chili-progress', update)
      window.removeEventListener('chili-download-bytes', update)
    }
  }, [session, ids])
  const run = useSeason()
  const active = [...jobs.values()].filter((j) => j.owner === session.key)
  return (
    <section>
      <h1>Downloads</h1>
      <p className="muted">
        {t('Saved on this device for', 'Auf diesem Gerät gespeichert für')} {session.name} ·{' '}
        {size(rows.reduce((n, r) => n + r.size, 0))}
      </p>
      {error && <p role="alert">{t('Browser storage unavailable', 'Browserspeicher nicht verfügbar')}</p>}
      {run?.owner === session.key && <SeasonProgress ctx={ctx} run={run} />}
      {active.map((j) => (
        <div className="setting" key={j.item.Id}>
          {j.item.Name} · {size(j.bytes)}
          <button onClick={() => j.controller.abort()}>{t('Cancel', 'Abbrechen')}</button>
        </div>
      ))}
      {!rows.length && !active.length && (
        <p>
          {t(
            'Choose Download on a movie or episode page.',
            'Wähle Download bei einem Film oder einer Folge.',
          )}
        </p>
      )}
      {rows.map(({ item, size: bytes, conversion: savedAs, version }) => {
        const seconds = resumeSeconds(session, item, true)
        const conversion = conversionLine(readConversion(savedAs), ctx.settings.language, t)
        const queue = item.SeriesId
          ? rows
              .map((r) => r.item)
              .filter((i) => i.SeriesId === item.SeriesId)
              .sort(
                (a, b) =>
                  (a.ParentIndexNumber ?? 0) - (b.ParentIndexNumber ?? 0) ||
                  (a.IndexNumber ?? 0) - (b.IndexNumber ?? 0),
              )
          : undefined
        return (
          <div key={item.Id} className="setting">
            <div>
              <strong>
                {item.SeriesName && item.SeriesName + ' · '}
                {item.Name}
                {version && ' · ' + version}
              </strong>
              <small>
                {size(bytes)} · {Math.floor(seconds / 60)} min
              </small>
              {conversion && <small>{conversion}</small>}
            </div>
            <div className="actions">
              <button className="primary" onClick={() => ctx.play({ item, offline: true, seconds, queue })}>
                <Play />
                {seconds ? t('Resume', 'Fortsetzen') : t('Play', 'Abspielen')}
              </button>
              <button
                aria-label={t('Remove download', 'Download entfernen')}
                onClick={() => {
                  if (confirm(t('Delete this download?', 'Diesen Download löschen?')))
                    void remove(session, item)
                      .then(() => signal())
                      .catch(() => ctx.notify(t('Could not delete', 'Löschen fehlgeschlagen')))
                }}
              >
                <Trash2 />
              </button>
            </div>
          </div>
        )
      })}
      <p aria-live="polite" data-revision={version}>
        {t('Pending playback updates', 'Ausstehende Wiedergabestände')} · {pending(session).length}
      </p>
      <button
        onClick={() =>
          void reconcile(
            session,
            rows.map((r) => r.item.Id!),
          )
        }
      >
        {t('Sync now', 'Jetzt abgleichen')}
      </button>
    </section>
  )
}
