import { versionId } from './mediaVersion'
import { getLibraryApi } from '@jellyfin/sdk/lib/utils/api/library-api'
import { getSubtitleApi } from '@jellyfin/sdk/lib/utils/api/subtitle-api'
import { getUserApi } from '@jellyfin/sdk/lib/utils/api/user-api'
import type { MediaStream, RemoteSubtitleInfo, UserDto } from '@jellyfin/sdk/lib/generated-client/models'
import {
  languageCodes,
  sameMediaSource,
  subtitleSearchCode,
  SubtitleStream,
  SubtitleRefresh,
  SubtitleRank,
  subtitleOrder,
} from './generated/player.mjs'
import type { Session, Settings } from './contracts'

// Search and download of subtitles through the server's subtitle providers, shared by the detail
// page and the online player. The same rules as the PC (shared RemoteSubtitles.kt and the
// desktop SubtitleSearch.kt): nothing is searched or downloaded by itself, only on the viewer's
// click, and a late answer never lands on another title, version, language or account.

const timeout = 20_000

/** One subtitle a provider offers for the title, as the search lists it. */
export type RemoteSubtitle = {
  /** Provider-specific id the server downloads by; never empty. */
  id: string
  name?: string
  provider?: string
  /** ISO 639-2 code as the provider reports it, e.g. "ger". */
  language?: string
  format?: string
  /** The provider matched the file's hash: made for exactly this file. */
  hashMatch: boolean
  forced: boolean
  hearingImpaired: boolean
  /** Machine or AI translated according to the provider. */
  machineTranslated: boolean
  rating?: number
  downloads?: number
}

const text = (value?: string | null) => value?.trim() || undefined

/** undefined when the provider sent no id: such a result cannot be downloaded. */
export function toRemoteSubtitle(info: RemoteSubtitleInfo): RemoteSubtitle | undefined {
  const id = text(info.Id)
  if (!id) return undefined
  return {
    id,
    name: text(info.Name),
    provider: text(info.ProviderName),
    language: text(info.ThreeLetterISOLanguageName),
    format: text(info.Format),
    hashMatch: info.IsHashMatch === true,
    forced: info.Forced === true,
    hearingImpaired: info.HearingImpaired === true,
    machineTranslated: info.MachineTranslated === true || info.AiTranslated === true,
    rating: info.CommunityRating ?? undefined,
    downloads: info.DownloadCount ?? undefined,
  }
}

/** Best matches first, as on Android and the PC: file hash, then rating, then downloads. */
export function bestFirst(results: RemoteSubtitle[]): RemoteSubtitle[] {
  const scores = results.map((r) => new SubtitleRank(r.hashMatch, r.rating ?? null, r.downloads ?? null))
  return subtitleOrder(scores).map((index) => results[index])
}

/** Search codes with their names in the UI language, sorted by name. */
export function searchLanguages(locale: string): { code: string; name: string }[] {
  const names = new Intl.DisplayNames(locale, { type: 'language' })
  const seen = new Set<string>()
  return languageCodes()
    .map((code) => ({ code: subtitleSearchCode(code), name: names.of(code) ?? code }))
    .filter((entry): entry is { code: string; name: string } => {
      if (!entry.code || seen.has(entry.code)) return false
      seen.add(entry.code)
      return true
    })
    .sort((a, b) => a.name.localeCompare(b.name, locale))
}

/**
 * The language a search starts with: ChiliFin's subtitle language of this account, else the
 * Jellyfin profile's, else the UI language. Never empty.
 */
export function initialSearchLanguage(
  settings: Pick<Settings, 'subtitle' | 'profileLanguages' | 'language'>,
): string {
  return (
    subtitleSearchCode(settings.subtitle ?? '') ??
    subtitleSearchCode(settings.profileLanguages?.subtitle ?? '') ??
    subtitleSearchCode(settings.language.split('-')[0]) ??
    'eng'
  )
}

/** Administrators and accounts with subtitle management may download subtitles. */
export function mayManageSubtitles(user?: UserDto | null): boolean {
  const policy = user?.Policy
  return policy?.IsAdministrator === true || policy?.EnableSubtitleManagement === true
}

/** What the search works on: the title and the version the player shows. */
export type SearchTarget = { itemId: string; sourceId?: string }

export const sameTarget = (a?: SearchTarget, b?: SearchTarget) =>
  a?.itemId === b?.itemId && a?.sourceId === b?.sourceId

export type StreamTrack = MediaStream & { Index: number }

const isTrack = (s: MediaStream): s is StreamTrack =>
  (s.Type === 'Audio' || s.Type === 'Subtitle') && Number.isInteger(s.Index) && (s.Index ?? -1) >= 0

function streams(rows: MediaStream[]) {
  return rows
    .filter(isTrack)
    .map(
      (s) =>
        new SubtitleStream(
          s.Index,
          s.Type === 'Subtitle',
          !!s.IsExternal,
          s.Path ?? null,
          s.Language ?? null,
          s.Codec ?? null,
          s.Title ?? null,
          !!s.IsForced,
          !!s.IsHearingImpaired,
        ),
    )
}

/** Keep all selected tracks mapped to the same file after the server refresh. */
export function indexMap(from: MediaStream[], to: MediaStream[]): Map<number, number> {
  const update = new SubtitleRefresh(streams(from), streams(to), null)
  const map = new Map<number, number>()
  for (const track of from.filter(isTrack)) {
    const next = update.newIndex(track.Index)
    if (next != null) map.set(track.Index, next)
  }
  return map
}

export function addedSubtitle(
  before: MediaStream[],
  after: MediaStream[],
  language?: string,
): StreamTrack | undefined {
  const update = new SubtitleRefresh(streams(before), streams(after), language ?? null)
  return after.find(
    (s): s is StreamTrack => isTrack(s) && s.Type === 'Subtitle' && s.Index === update.addedIndex,
  )
}

/** The result of a download: the version's streams as the server lists them now, and the new one. */
export type DownloadedSubtitle = { streams: MediaStream[]; track: StreamTrack }

/** The server saved the subtitle, but the title did not list it in time. */
export class SubtitleNotVisible extends Error {
  constructor() {
    super('the server has not listed the new subtitle yet')
  }
}

export interface RemoteSubtitleSource {
  /** Whether this account may download subtitles. */
  canManage(signal: AbortSignal): Promise<boolean>
  /** Subtitles for the version `target` names, in `language` (any form of a code), best first. */
  search(target: SearchTarget, language: string, signal: AbortSignal): Promise<RemoteSubtitle[]>
  /**
   * Has the server download `subtitle` for the version and waits until the title lists it.
   * Throws SubtitleNotVisible when it does not show up in time.
   */
  download(target: SearchTarget, subtitle: RemoteSubtitle, signal: AbortSignal): Promise<DownloadedSubtitle>
}

function pause(ms: number, signal: AbortSignal) {
  return new Promise<void>((resolve, reject) => {
    if (signal.aborted) return reject(signal.reason)
    const timer = setTimeout(done, ms)
    function done() {
      signal.removeEventListener('abort', stop)
      resolve()
    }
    function stop() {
      clearTimeout(timer)
      reject(signal.reason)
    }
    signal.addEventListener('abort', stop, { once: true })
  })
}

/** RemoteSubtitleSource over the Jellyfin SDK for the session `current()` returns. */
export function remoteSubtitleSource(
  current: () => Session,
  { pollMs = 1_500, attempts = 12 }: { pollMs?: number; attempts?: number } = {},
): RemoteSubtitleSource {
  async function streams(target: SearchTarget, signal: AbortSignal) {
    const session = current()
    const { data } = await getLibraryApi(session.api).getItem(
      { itemId: target.itemId, userId: session.userId },
      { signal, timeout },
    )
    const sources = data.MediaSources ?? []
    const source = target.sourceId
      ? sources.find((s) => sameMediaSource(s.Id ?? null, target.sourceId ?? null))
      : sources[0]
    return source?.MediaStreams ?? undefined
  }
  return {
    async canManage(signal) {
      const { data } = await getUserApi(current().api).getCurrentUser({ signal, timeout })
      return mayManageSubtitles(data)
    },
    async search(target, language, signal) {
      const code = subtitleSearchCode(language)
      if (!code) throw new Error('not a language code')
      const { data } = await getSubtitleApi(current().api).searchRemoteSubtitles(
        { itemId: versionId(target), language: code },
        { signal, timeout },
      )
      return bestFirst((data ?? []).map(toRemoteSubtitle).filter((r): r is RemoteSubtitle => r !== undefined))
    },
    async download(target, subtitle, signal) {
      // Without the streams from before, an existing subtitle could be taken for the new one.
      const before = await streams(target, signal)
      if (!before) throw new Error('the played version is unavailable')
      signal.throwIfAborted()
      // Not cancelled once sent: the server saves the file either way, and an abort here would
      // report a failure for a download that worked.
      await getSubtitleApi(current().api).downloadRemoteSubtitles(
        { itemId: versionId(target), subtitleId: subtitle.id },
        { timeout },
      )
      // The server saves the file and refreshes the item in the background.
      for (let attempt = 0; attempt < attempts; attempt++) {
        await pause(pollMs, signal)
        const after = await streams(target, signal).catch((error) => {
          if (signal.aborted) throw error
          return undefined
        })
        const track = after && addedSubtitle(before, after, subtitle.language)
        if (after && track) return { streams: after, track }
      }
      throw new SubtitleNotVisible()
    },
  }
}

export type Permission = 'unknown' | 'checking' | 'allowed' | 'denied' | 'failed'
export type Phase =
  /** Nothing searched yet for this language. */
  | 'idle'
  | 'searching'
  /** Results (maybe none) are listed; one can be chosen and downloaded. */
  | 'results'
  /** The server downloads the chosen subtitle and the player waits until the title lists it. */
  | 'downloading'
  /** The player reloads with the new subtitle. */
  | 'switching'
  /** The subtitle was added; `switched` says whether it plays now. */
  | 'done'
export type Problem = 'permission' | 'search' | 'download' | 'notVisible' | 'titleChanged'

export type SearchUi = {
  permission: Permission
  /** Search code (ISO 639-2 bibliographic). */
  language: string
  phase: Phase
  results: RemoteSubtitle[]
  selectedId?: string
  problem?: Problem
  /** The added subtitle (phases switching and done). */
  added?: StreamTrack
  /** After the reload: 'on' plays it, 'off' it is listed but not on, 'missing' not offered yet. */
  switched?: 'on' | 'off' | 'missing'
  /** The server burns the added subtitle into the picture (no separate text track). */
  burned?: boolean
}

const initial: SearchUi = { permission: 'unknown', language: 'eng', phase: 'idle', results: [] }

export const canSearch = (ui: SearchUi) =>
  ui.permission === 'allowed' && ui.phase !== 'searching' && ui.phase !== 'downloading'

export const canDownload = (ui: SearchUi) =>
  ui.permission === 'allowed' &&
  ui.phase === 'results' &&
  ui.selectedId !== undefined &&
  ui.results.some((r) => r.id === ui.selectedId)

/**
 * Search and download for the title on screen, one per player page and account. Without a
 * source (downloads) nothing is ever sent, not even the permission check. A finished download
 * goes to `adopt` with the target it started from; `adopt` switches the player and returns
 * false when that target is no longer on screen. Closing the menu stops a search, not a
 * download the viewer started; another title or version, or `dispose`, stops both.
 */
export class SubtitleSearchController {
  private state: SearchUi = initial
  private listeners = new Set<() => void>()
  private target?: SearchTarget
  private permissionJob?: AbortController
  private searchJob?: AbortController
  private downloadJob?: AbortController
  private disposed = false
  private languageSet = false

  constructor(
    private readonly source: RemoteSubtitleSource | undefined,
    private readonly adopt: (started: SearchTarget, result: DownloadedSubtitle) => boolean,
  ) {}

  get ui(): SearchUi {
    return this.state
  }

  subscribe = (listener: () => void) => {
    this.listeners.add(listener)
    return () => this.listeners.delete(listener)
  }

  private set(change: Partial<SearchUi> | ((ui: SearchUi) => SearchUi)) {
    if (this.disposed) return
    this.state = typeof change === 'function' ? change(this.state) : { ...this.state, ...change }
    for (const listener of this.listeners) listener()
  }

  /** Whether the search can be offered: a server stream of a signed-in account. */
  get available() {
    return this.source !== undefined && this.target !== undefined && !this.disposed
  }

  /**
   * The player's current title and version. Another title or version stops search and download
   * and forgets the results; the same one (a reload for quality or tracks) keeps them.
   */
  follow(target?: SearchTarget) {
    const old = this.target
    this.target = target && { ...target }
    if (sameTarget(old, target) || (old === undefined && target !== undefined)) return
    this.searchJob?.abort()
    this.downloadJob?.abort()
    this.set((ui) => ({ ...initial, permission: ui.permission, language: ui.language }))
  }

  /** Asks the server once whether this account may download subtitles; again after a failure. */
  checkPermission() {
    const source = this.source
    const { permission } = this.state
    if (!source || this.disposed || (permission !== 'unknown' && permission !== 'failed')) return
    const job = new AbortController()
    this.permissionJob = job
    this.set((ui) => ({
      ...ui,
      permission: 'checking',
      problem: ui.problem === 'permission' ? undefined : ui.problem,
    }))
    source.canManage(job.signal).then(
      (allowed) => {
        if (this.permissionJob === job) this.set({ permission: allowed ? 'allowed' : 'denied' })
      },
      () => {
        if (this.permissionJob !== job) return
        if (job.signal.aborted) this.set({ permission: 'unknown' })
        else this.set({ permission: 'failed', problem: 'permission' })
      },
    )
  }

  /**
   * Opens the search. `initialLanguage` (any form of a code) is the language of the first
   * opening on this player page; afterwards the viewer's last choice stays.
   */
  open(initialLanguage: string) {
    if (!this.available) return
    const language = this.languageSet ? undefined : subtitleSearchCode(initialLanguage)
    this.languageSet = true
    this.set((ui) => {
      const base: SearchUi =
        ui.phase === 'done'
          ? {
              ...ui,
              phase: 'idle',
              results: [],
              selectedId: undefined,
              added: undefined,
              switched: undefined,
              burned: undefined,
              problem: undefined,
            }
          : ui
      return { ...base, language: language ?? base.language }
    })
    this.checkPermission()
  }

  /** The search is no longer visible: a running search stops, a started download goes on. */
  close() {
    this.searchJob?.abort()
    this.searchJob = undefined
    if (this.state.phase === 'searching') this.set({ phase: 'idle' })
  }

  setLanguage(code: string) {
    const language = subtitleSearchCode(code)
    if (!language) return
    this.languageSet = true
    const { phase } = this.state
    if (phase === 'downloading' || phase === 'switching' || language === this.state.language) return
    this.searchJob?.abort()
    this.set({ language, phase: 'idle', results: [], selectedId: undefined, problem: undefined })
  }

  /** Searches in the chosen language; replaces a search still running. */
  search() {
    const source = this.source
    const target = this.target
    if (!source || !target || this.disposed || !canSearch(this.state)) return
    this.searchJob?.abort()
    const job = new AbortController()
    this.searchJob = job
    const { language } = this.state
    this.set({
      phase: 'searching',
      results: [],
      selectedId: undefined,
      problem: undefined,
      added: undefined,
      switched: undefined,
      burned: undefined,
    })
    source.search(target, language, job.signal).then(
      (results) => {
        if (this.current(job, target, language)) this.set({ phase: 'results', results })
      },
      () => {
        if (this.current(job, target, language)) this.set({ phase: 'idle', problem: 'search' })
      },
    )
  }

  /** A newer title, language or search did not replace this one. */
  private current(job: AbortController, target: SearchTarget, language: string) {
    return (
      !job.signal.aborted &&
      this.searchJob === job &&
      sameTarget(this.target, target) &&
      this.state.language === language
    )
  }

  /** Chooses a result; choosing it again keeps it chosen. */
  select(id: string) {
    if (this.state.phase !== 'results' || !this.state.results.some((r) => r.id === id)) return
    this.set({ selectedId: id, problem: undefined })
  }

  /** Downloads the chosen result and switches it on; only on the viewer's click. */
  download() {
    const source = this.source
    const target = this.target
    if (!source || !target || this.disposed || !canDownload(this.state)) return
    const chosen = this.state.results.find((r) => r.id === this.state.selectedId)!
    this.searchJob?.abort()
    const job = new AbortController()
    this.downloadJob = job
    this.set({ phase: 'downloading', problem: undefined })
    source.download(target, chosen, job.signal).then(
      (done) => {
        if (job.signal.aborted || this.downloadJob !== job || this.disposed) return
        const adopted = sameTarget(this.target, target) && this.adopt(target, done)
        this.set(
          adopted
            ? { phase: 'switching', added: done.track, results: [], selectedId: undefined }
            : { phase: 'results', problem: 'titleChanged' },
        )
      },
      (error) => {
        if (job.signal.aborted || this.downloadJob !== job) return
        this.set({
          phase: 'results',
          problem: error instanceof SubtitleNotVisible ? 'notVisible' : 'download',
        })
      },
    )
  }

  /** The player reloaded after `adopt`: whether the new subtitle plays now. */
  settle(switched: 'on' | 'off' | 'missing', burned = false) {
    if (this.state.phase !== 'switching') return
    this.set({ phase: 'done', switched, burned: switched === 'on' && burned })
  }

  /** Stops everything: the player closes or the account changes. Late answers are dropped. */
  dispose() {
    this.permissionJob?.abort()
    this.searchJob?.abort()
    this.downloadJob?.abort()
    this.permissionJob = this.searchJob = this.downloadJob = undefined
    this.target = undefined
    this.languageSet = false
    this.set(initial)
    this.disposed = true
  }

  /** Makes a disposed controller usable again, as a fresh one (a remounted player). */
  activate() {
    this.disposed = false
  }
}
