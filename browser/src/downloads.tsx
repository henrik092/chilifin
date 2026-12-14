import { useEffect, useState } from 'react'
import { Download, Play, Trash2, X } from 'lucide-react'
import type { Context, Item, Session } from './contracts'
import { selectAudio, selectSubtitle, tracksOf, trackName } from './player/model'
import { download, list, remove, type Download as Stored } from './storage'
import { reconcile, resumeSeconds, pending } from './progress'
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
export async function saveOffline(session: Session, item: Item, compact: boolean, selection: Selection) {
  const id = session.key + item.Id
  if (jobs.has(id)) return false
  const job = { controller: new AbortController(), owner: session.key, item, bytes: 0 }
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
    jobs.delete(id)
    signal()
  }
}
export function abortDownloads(owner: string) {
  for (const job of jobs.values()) if (job.owner === owner) job.controller.abort()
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
  const preferred = selectAudio(audio, ctx.settings.audio, source?.DefaultAudioStreamIndex)
  const audioStreamIndex = sound ?? preferred?.Index
  const subtitleStreamIndex =
    sub ??
    selectSubtitle(
      subtitles,
      ctx.settings,
      audio.find((a) => a.Index === audioStreamIndex),
      source?.DefaultSubtitleStreamIndex,
    )?.Index ??
    -1
  const id = session.key + item.Id
  if (!session.canDownload || error || !navigator.storage) return null
  if (jobs.has(id) || rows.some((r) => r.item.Id === item.Id))
    return (
      <button onClick={() => ctx.go({ page: 'downloads' })}>
        <Download />
        Downloads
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
  const active = [...jobs.values()].filter((j) => j.owner === session.key)
  return (
    <section>
      <h1>Downloads</h1>
      <p className="muted">
        {t('Saved on this device for', 'Auf diesem Gerät gespeichert für')} {session.name} ·{' '}
        {size(rows.reduce((n, r) => n + r.size, 0))}
      </p>
      {error && <p role="alert">{t('Browser storage unavailable', 'Browserspeicher nicht verfügbar')}</p>}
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
      {rows.map(({ item, size: bytes }) => {
        const seconds = resumeSeconds(session, item, true)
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
              </strong>
              <small>
                {size(bytes)} · {Math.floor(seconds / 60)} min
              </small>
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
                      .then(signal)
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
