import {
  useCallback,
  useEffect,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
  type CSSProperties,
  type MouseEvent,
  type ReactNode,
} from 'react'
import {
  ArrowLeft,
  ChevronRight,
  Ellipsis,
  ListVideo,
  LoaderCircle,
  LockKeyhole,
  Maximize,
  Minimize,
  Music2,
  Pause,
  PictureInPicture,
  Play as PlayIcon,
  RotateCcw,
  RotateCw,
  SkipBack,
  SkipForward,
  Volume2,
  VolumeX,
  X,
} from 'lucide-react'
import type {
  ChapterInfo,
  MediaSegmentDto,
  MediaSegmentType,
} from '@jellyfin/sdk/lib/generated-client/models'
import type { Context, Item, Play } from '../contracts'
import {
  bitrateChoicesMbps,
  queueAudioLanguage,
  seriesLanguage,
  chapterTarget,
  creditsStart,
  doubleClickMs,
  exitTarget,
  keyAction,
  VideoGesture,
  nextUpAtEnd,
  nextUpSkipButton,
  nextUpVisible,
  NextUpOffer,
} from '../generated/player.mjs'
import {
  activeSegment,
  scheduleSegments,
  CONTROLS_TIMEOUT,
  formatTime,
  nextMode,
  queueFor,
  seconds,
  segmentMode,
  trackName,
  tracksOf,
} from './model'
import { loadEpisodes, loadPlayerMetadata, loadSegments, type Stream } from './stream'
import { usePlayback } from './usePlayback'
import { usePlayerCommands } from './usePlayerCommands'
import { carry, chainOf, withAudio, withSubtitle, type TrackChain } from './carriedTracks'
import { Preview } from './Preview'
import { MediaInfo, ResolutionChoice } from './MediaInfo'
import { qualitySummary } from './quality'
import './player.css'
import { captionStage } from '../captionStyle'
import {
  indexMap,
  initialSearchLanguage,
  type DownloadedSubtitle,
  type SearchTarget,
} from '../subtitleSearch'
import { burnedName, burnedNote } from '../offlineSubtitles'
import { SubtitleSearchPanel } from './SubtitleSearchPanel'
import { useSubtitleSearch } from './useSubtitleSearch'

type Props = { ctx: Context; request: Play; close: () => void }
type Panel = 'audio' | 'subtitles' | 'subtitleSearch' | 'more' | 'quality' | 'chapters' | 'queue' | 'info'
type T = Context['t']
const MOUSE_DOUBLE_CLICK_MS = doubleClickMs()

function subtitleLine(item: Item, t: T): string {
  if (item.Type !== 'Episode') return String(item.ProductionYear ?? '')
  const season = item.ParentIndexNumber == null ? '' : `S${item.ParentIndexNumber}`
  const episode = item.IndexNumber == null ? '' : `${t('E', 'F')}${item.IndexNumber}`
  return [[season, episode].filter(Boolean).join(' · '), item.Name].filter(Boolean).join(' · ')
}

function skipLabel(type: MediaSegmentType | undefined, t: T): string {
  switch (type) {
    case 'Intro':
      return t('Skip intro', 'Intro überspringen')
    case 'Outro':
      return t('Skip credits', 'Abspann überspringen')
    case 'Recap':
      return t('Skip recap', 'Rückblick überspringen')
    case 'Preview':
      return t('Skip preview', 'Vorschau überspringen')
    case 'Commercial':
      return t('Skip commercial', 'Werbung überspringen')
    default:
      return t('Skip segment', 'Abschnitt überspringen')
  }
}

function button(
  label: string,
  action: (event: MouseEvent<HTMLButtonElement>) => void,
  icon: ReactNode,
  extra?: string,
  disabled = false,
) {
  return (
    <button
      type="button"
      className={`player-icon${extra ? ` ${extra}` : ''}`}
      title={label}
      aria-label={label}
      onClick={action}
      disabled={disabled}
    >
      {icon}
    </button>
  )
}

function PlayerTimeline({
  duration,
  ready,
  request,
  chapterRows,
  trickplay,
  offline,
  item,
  session,
  sourceId,
  t,
  getPosition,
  subscribePosition,
  onInteract,
  onSeek,
  onScrubbingChange,
}: {
  duration: number
  ready: boolean
  request: Play
  chapterRows: ChapterInfo[]
  trickplay?: Item['Trickplay']
  offline?: boolean
  item: Item
  session: Context['session']
  sourceId?: string | null
  t: T
  getPosition: () => number
  subscribePosition: (listener: (position: number) => void) => () => void
  onInteract: () => void
  onSeek: (target: number) => void
  onScrubbingChange: (active: boolean) => void
}) {
  const [position, setPosition] = useState(getPosition)
  const [seekPreview, setSeekPreview] = useState<number>()
  const seekPending = useRef(false)
  const [activeRequest, setActiveRequest] = useState(request)
  if (activeRequest !== request) {
    setActiveRequest(request)
    setSeekPreview(undefined)
    setPosition(getPosition())
  }
  useLayoutEffect(() => {
    return () => {
      seekPending.current = false
    }
  }, [request])
  // Stay subscribed while hidden: keyboard focus keeps the controls on screen (player.css),
  // and only this small component renders per tick.
  useEffect(() => {
    setPosition(getPosition())
    return subscribePosition(setPosition)
  }, [getPosition, subscribePosition, request, ready, duration])

  const seekPosition = Math.min(duration, seekPreview ?? position)
  const seekDisabled = !ready || !(duration > 0)
  const seekStyle = {
    '--player-position': `${duration ? (100 * seekPosition) / duration : 0}%`,
  } as CSSProperties

  function updatePreview(value: number | undefined) {
    seekPending.current = value !== undefined
    setSeekPreview(value)
    onScrubbingChange(value !== undefined)
  }

  // Release, key up and blur can all end one drag; only the first one seeks.
  function commitSeek(target: number) {
    if (!seekPending.current) return
    updatePreview(undefined)
    onSeek(target)
  }

  return (
    <div className="player-timeline" style={seekStyle}>
      <span className="player-time">{formatTime(seekPosition)}</span>
      <div className="player-seek">
        {!offline && item.Id && (
          <Preview
            key={item.Id}
            session={session}
            item={item}
            manifest={trickplay}
            source={sourceId}
            position={seekPreview}
          />
        )}
        <input
          aria-label={t('Playback position', 'Wiedergabeposition')}
          type="range"
          min={0}
          max={duration || 1}
          step={0.1}
          value={seekPosition}
          disabled={seekDisabled}
          aria-valuetext={formatTime(seekPosition)}
          onPointerDown={(event) => event.currentTarget.setPointerCapture(event.pointerId)}
          onChange={(event) => {
            onInteract()
            updatePreview(Number(event.target.value))
          }}
          onPointerUp={(event) => commitSeek(Number(event.currentTarget.value))}
          onPointerCancel={() => updatePreview(undefined)}
          onKeyUp={(event) => commitSeek(Number(event.currentTarget.value))}
          onBlur={(event) => commitSeek(Number(event.currentTarget.value))}
        />
        <div className="player-chapter-marks" aria-hidden="true">
          {duration > 0 &&
            chapterRows.map((chapter, i) => {
              const percent = (seconds(chapter.StartPositionTicks) / duration) * 100
              return percent > 0 && percent < 100 ? (
                <span key={i} style={{ insetInlineStart: `${percent}%` }} />
              ) : null
            })}
        </div>
      </div>
      <span className="player-time">−{formatTime(duration - seekPosition)}</span>
    </div>
  )
}

export function Player({ ctx, request, close }: Props) {
  const { item, offline } = request
  const { t, settings, session } = ctx
  const playback = usePlayback(ctx, request)
  const { video, duration, ready, paused, ended, failed, loading, buffering, muted } = playback
  const title = item.SeriesName || item.Name || t('Player', 'Player')
  const description = subtitleLine(item, t)
  const root = useRef<HTMLDivElement>(null)
  const surface = useRef<HTMLDivElement>(null)
  const surfacePointer = useRef('')
  const surfaceClickTimeout = useRef<number | undefined>(undefined)
  const panelElement = useRef<HTMLElement>(null)
  const panelOpener = useRef<HTMLElement | null>(null)
  const [surfaceGesture] = useState(() => new VideoGesture())
  const mouseDown = useRef<number | null>(null)
  const [zoom, setZoom] = useState(false)
  const [shown, setShown] = useState(true)
  const [panel, setPanel] = useState<Panel>()
  const [full, setFull] = useState(false)
  const [pictureInPicture, setPictureInPicture] = useState(false)
  const [scrubbing, setScrubbing] = useState(false)
  const onScrubbingChange = useCallback(
    (value: boolean) => setScrubbing((prev) => (prev === value ? prev : value)),
    [],
  )
  const interactionTimeout = useRef<number | undefined>(undefined)
  const [chapters, setChapters] = useState<ChapterInfo[]>(item.Chapters ?? [])
  const [trickplay, setTrickplay] = useState(item.Trickplay)
  const [segments, setSegments] = useState<MediaSegmentDto[]>([])
  const [activeIndex, setActiveIndex] = useState(-1)
  const [nextVisible, setNextVisible] = useState(false)
  const [episodes, setEpisodes] = useState<Item[]>([])
  const hasEpisodeLookup = !offline && !request.queue && item.Type === 'Episode' && !!item.Id
  const [queueReady, setQueueReady] = useState(!hasEpisodeLookup)
  const [countdown, setCountdown] = useState<number>()
  const [stillWatching, setStillWatching] = useState(false)
  // When the next title is offered and its countdown: the same rules as Android and the PC.
  const card = useMemo(() => new NextUpOffer(), [request])
  const [dismissedCredits, setDismissedCredits] = useState(false)
  const [expiredSegment, setExpiredSegment] = useState<MediaSegmentDto>()
  const [notice, setNotice] = useState('')
  const noticeTimeout = useRef<number | undefined>(undefined)
  const lastTouch = useRef<{ side: 'left' | 'right'; at: number } | null>(null)
  const lastMouse = useRef({ x: -1, y: -1 })
  const uninterrupted = useRef(request.unattended ?? 1)
  const advanced = useRef(false)
  // Keep the fullscreen container and video element mounted between episodes.
  const [active, setActive] = useState(request)
  if (active !== request) {
    setActive(request)
    setDismissedCredits(false)
    setStillWatching(false)
    setCountdown(undefined)
    setExpiredSegment(undefined)
    setChapters(item.Chapters ?? [])
    setTrickplay(item.Trickplay)
    setEpisodes([])
    setSegments([])
    setQueueReady(!hasEpisodeLookup)
    setPanel(undefined)
    setScrubbing(false)
    setActiveIndex(-1)
    setNextVisible(false)
    setNotice('')
  }
  useLayoutEffect(() => {
    return () => {
      cancelSurfaceClick()
      lastTouch.current = null
      surfacePointer.current = ''
      surfaceGesture.reset()
    }
  }, [request])
  useEffect(() => {
    uninterrupted.current = request.unattended ?? 1
    advanced.current = false
    wake()
  }, [request])
  // Track choices made in the player for this series; a title from outside starts without any.
  const trackChain = useRef<TrackChain>(chainOf(request, session.key))
  useEffect(() => {
    trackChain.current = chainOf(request, session.key)
  }, [request, session.key])
  const { items: queue, index } = queueFor(request, episodes)
  const seriesId = item.Type === 'Episode' ? item.SeriesId || queue[index]?.SeriesId : undefined
  const next = queue[index + 1]
  const previous = queue[index - 1]
  const schedule = useMemo(() => scheduleSegments(segments), [segments])
  const credits = useMemo(
    () =>
      creditsStart(
        segments.map((s) => s.Type ?? ''),
        segments.map((s) => seconds(s.StartTicks)),
      ),
    [segments],
  )
  // Position-derived values are updated from the position subscription, so the player itself
  // re-renders only when one of them changes, not on every time update.
  const positionNow = useRef(0)
  const { skip: skipIntro, outro, recap, preview, commercial, nextWhen } = settings
  useEffect(() => {
    const update = (pos: number) => {
      positionNow.current = ready ? pos : 0
      const index =
        !ready || ended
          ? -1
          : activeSegment(schedule, { skip: skipIntro, outro, recap, preview, commercial }, pos)
      setActiveIndex((prev) => (prev === index ? prev : index))
      const visible = nextUpVisible(nextWhen, true, ended, ready ? pos : 0, credits)
      setNextVisible((prev) => (prev === visible ? prev : visible))
    }
    update(playback.getPosition())
    return playback.subscribePosition(update)
  }, [
    playback.subscribePosition,
    playback.getPosition,
    schedule,
    credits,
    skipIntro,
    outro,
    recap,
    preview,
    commercial,
    nextWhen,
    ready,
    ended,
  ])
  const segment = segments[activeIndex]
  const behavior = segmentMode(settings, segment?.Type)
  const controlsVisible =
    shown || paused || Boolean(panel) || scrubbing || loading || buffering || failed || ended || stillWatching
  const showNext = next && (ended || !dismissedCredits) && nextVisible
  const showSkip =
    segment &&
    behavior === 'ask' &&
    nextUpSkipButton(!!showNext) &&
    (controlsVisible || segment !== expiredSegment)

  function wake() {
    setShown(true)
    window.clearTimeout(interactionTimeout.current)
    interactionTimeout.current = window.setTimeout(() => setShown(false), CONTROLS_TIMEOUT)
  }

  function cancelSurfaceClick() {
    surfaceGesture.cancel()
    mouseDown.current = null
    window.clearTimeout(surfaceClickTimeout.current)
    surfaceClickTimeout.current = undefined
  }

  function interact() {
    cancelSurfaceClick()
    if (!ended) uninterrupted.current = 1
    wake()
  }

  function flash(message: string) {
    setNotice(message)
    window.clearTimeout(noticeTimeout.current)
    noticeTimeout.current = window.setTimeout(() => setNotice(''), 900)
  }

  useEffect(() => {
    const previousFocus = document.activeElement
    const element = root.current
    element?.focus({ preventScroll: true })
    wake()
    const onFullscreen = () => {
      cancelSurfaceClick()
      setFull(document.fullscreenElement === element)
    }
    const onEnterPiP = () => setPictureInPicture(true)
    const onLeavePiP = () => setPictureInPicture(false)
    const media = video.current
    document.addEventListener('fullscreenchange', onFullscreen)
    window.addEventListener('popstate', cancelSurfaceClick)
    media?.addEventListener('enterpictureinpicture', onEnterPiP)
    media?.addEventListener('leavepictureinpicture', onLeavePiP)
    return () => {
      window.clearTimeout(interactionTimeout.current)
      window.clearTimeout(noticeTimeout.current)
      document.removeEventListener('fullscreenchange', onFullscreen)
      window.removeEventListener('popstate', cancelSurfaceClick)
      media?.removeEventListener('enterpictureinpicture', onEnterPiP)
      media?.removeEventListener('leavepictureinpicture', onLeavePiP)
      if (document.fullscreenElement === element) void document.exitFullscreen().catch(() => {})
      if (document.pictureInPictureElement === media) void document.exitPictureInPicture().catch(() => {})
      if (
        previousFocus instanceof HTMLElement &&
        previousFocus.isConnected &&
        (document.activeElement === document.body || element?.contains(document.activeElement))
      ) {
        previousFocus.focus({ preventScroll: true })
      }
    }
  }, [video])

  useEffect(() => {
    const controller = new AbortController()
    const { signal } = controller
    if (!offline && item.Id) {
      const fields: ('Chapters' | 'Trickplay')[] = []
      if (!item.Chapters?.length) fields.push('Chapters')
      if (!item.Trickplay) fields.push('Trickplay')
      if (fields.length) {
        void loadPlayerMetadata(session, item.Id, fields, signal)
          .then((meta) => {
            if (signal.aborted) return
            if (fields.includes('Chapters')) setChapters(meta.chapters)
            if (fields.includes('Trickplay')) setTrickplay(meta.trickplay)
          })
          .catch(() => {})
      }
      void loadSegments(session, item.Id, signal)
        .then((value) => {
          if (!signal.aborted) setSegments(value)
        })
        .catch(() => {})
      if (hasEpisodeLookup) {
        void loadEpisodes(session, item, signal)
          .then((value) => {
            if (!signal.aborted) setEpisodes(value)
          })
          .catch(() => {})
          .finally(() => {
            if (!signal.aborted) setQueueReady(true)
          })
      }
    }
    return () => controller.abort()
  }, [session.key, item, offline, hasEpisodeLookup])

  function leave() {
    if (advanced.current) return
    cancelSurfaceClick()
    advanced.current = true
    playback.stop()
    close()
  }

  function jumpTo(index: number, automatic = false) {
    const item = queue[index]
    if (!item?.Id || advanced.current) return
    cancelSurfaceClick()
    advanced.current = true
    const play: Play = {
      item,
      queue,
      index,
      offline,
      limits: { bitrate: playback.bitrate, maxHeight: playback.maxHeight },
      ...(request.playlist ? { playlist: true, seconds: 0 } : {}),
    }
    if (!offline && seriesId && item.Type === 'Episode' && item.SeriesId === seriesId) {
      play.queueAudio =
        request.queueAudio ??
        queueAudioLanguage(
          audioTracks.map((track) => track.Language ?? null),
          playback.stream?.audio?.Language ?? null,
        ) ??
        undefined
    }
    if (automatic) play.unattended = uninterrupted.current + 1
    const tracks = carry(trackChain.current, request, item, session.key)
    if (tracks) play.tracks = tracks
    playback.stop()
    ctx.play(play)
  }

  const endAction = useRef({ leave, advance: () => jumpTo(index + 1, true) })
  endAction.current = { leave, advance: () => jumpTo(index + 1, true) }

  const offered = Boolean(showNext)
  useEffect(() => {
    setCountdown(undefined)
    setStillWatching(false)
    if (advanced.current) return
    // The end of the last title, or "Never" without autoplay, closes the player. "Never" with
    // autoplay keeps it open with its controls.
    if (ended && queueReady && nextUpAtEnd(settings.nextWhen, settings.autoplay, !!next?.Id) === 'leave') {
      endAction.current.leave()
      return
    }
    if (!next?.Id) return
    const nextType = next.Type
    function tick() {
      // Recomputed on each tick: a key press during the credits resets the "Still watching?" count.
      const episodeChain = item.Type === 'Episode' && nextType === 'Episode'
      const mode = nextMode(settings.autoplay, episodeChain ? settings.still : 0, uninterrupted.current)
      const remaining = card.update(
        settings.nextWhen,
        true,
        ended,
        positionNow.current,
        credits,
        mode,
        settings.delay,
        performance.now(),
        !video.current?.ended && (video.current?.paused ?? paused),
      )
      setStillWatching(card.asking)
      if (remaining === 0) endAction.current.advance()
      else setCountdown(remaining ?? undefined)
      return remaining !== null && remaining !== undefined && remaining > 0
    }
    if (!tick()) return
    const interval = window.setInterval(() => {
      if (!tick()) window.clearInterval(interval)
    }, 250)
    return () => window.clearInterval(interval)
  }, [
    offered,
    ended,
    paused,
    video,
    queueReady,
    item.Type,
    next?.Id,
    next?.Type,
    credits,
    settings.nextWhen,
    settings.autoplay,
    settings.still,
    settings.delay,
    card,
  ])

  const seekRef = useRef(playback.seek)
  seekRef.current = playback.seek
  useEffect(() => {
    if (!segment) {
      setExpiredSegment(undefined)
      return
    }
    if (behavior === 'auto' && schedule.claim(activeIndex)) {
      seekRef.current(seconds(segment.EndTicks))
    }
    if (behavior !== 'ask') return
    setExpiredSegment(undefined)
    const timeout = window.setTimeout(() => setExpiredSegment(segment), Math.max(0, settings.intro) * 1_000)
    return () => window.clearTimeout(timeout)
  }, [schedule, activeIndex, segment, behavior, settings.intro])

  /** `keyboard`: the opener was activated from the keyboard (a click with `detail` 0). */
  function openPanel(name: Panel, opener?: HTMLElement, keyboard = false) {
    if (panel === name) {
      closePanel(keyboard)
      return
    }
    // Only a keyboard user gets focus back on the opener. After a pointer, Space belongs to playback.
    if (opener) panelOpener.current = keyboard ? opener : null
    interact()
    setPanel(name)
  }

  function closePanel(keyboard = false) {
    const opener = panelOpener.current
    panelOpener.current = null
    setPanel(undefined)
    if (keyboard && opener?.isConnected) opener.focus({ preventScroll: true })
    else root.current?.focus({ preventScroll: true })
    wake()
  }

  /**
   * A mouse or touch press must not leave focus on a control, or Space, K, F and the arrows would
   * go to that button or slider. Tab still reaches every control for keyboard use, and the open
   * menu keeps its own focus (dropdowns, number fields).
   */
  function releasePointerFocus() {
    const element = root.current
    const focused = document.activeElement
    if (!element || !(focused instanceof HTMLElement) || focused === element || !element.contains(focused))
      return
    if (panelElement.current?.contains(focused)) return
    if (focused.matches('button, input[type="range"]')) element.focus({ preventScroll: true })
  }

  useEffect(() => {
    if (!panel) return
    panelElement.current?.focus({ preventScroll: true })
    if (panel === 'queue') {
      panelElement.current?.querySelector('[aria-pressed="true"]')?.scrollIntoView({ block: 'nearest' })
    }
  }, [panel])

  function adjustVolume(value: number) {
    const volume = Math.min(1, Math.max(0, value))
    if (muted && volume > 0) playback.setMuted(false)
    ctx.update({ volume })
  }

  function seekRelative(delta: number) {
    if (ready) {
      playback.seek((video.current?.currentTime ?? playback.getPosition()) + delta)
      flash(delta > 0 ? `+${delta} s` : `−${-delta} s`)
    }
  }

  function skip() {
    if (segment && behavior === 'ask' && !showNext) playback.seek(seconds(segment.EndTicks))
  }

  function togglePlayback() {
    interact()
    if (ended) uninterrupted.current = 1
    playback.toggle()
  }
  const latestTogglePlayback = useRef(togglePlayback)
  useLayoutEffect(() => {
    latestTogglePlayback.current = togglePlayback
  })

  async function toggleFullscreen() {
    try {
      if (document.fullscreenElement === root.current) {
        await document.exitFullscreen()
      } else if (root.current?.requestFullscreen) {
        await root.current.requestFullscreen()
      } else {
        const media = video.current as (HTMLVideoElement & { webkitEnterFullscreen?: () => void }) | null
        if (!media?.webkitEnterFullscreen) throw new Error('Fullscreen unavailable')
        media.webkitEnterFullscreen()
      }
    } catch {
      ctx.notify(t('Fullscreen is unavailable', 'Vollbild ist nicht verfügbar'))
    }
  }

  async function togglePictureInPicture() {
    try {
      if (document.pictureInPictureElement) await document.exitPictureInPicture()
      else await video.current?.requestPictureInPicture()
    } catch {
      ctx.notify(t('Picture in picture is unavailable', 'Bild-im-Bild ist nicht verfügbar'))
    }
  }

  function onSurface(event: MouseEvent) {
    const pointerDownType = surfacePointer.current
    surfacePointer.current = ''
    if (panel) {
      cancelSurfaceClick()
      lastTouch.current = null
      // The second click of a double-click that closed the menu does not toggle playback.
      surfaceGesture.handled(performance.now())
      closePanel()
      return
    }
    if (!ended) uninterrupted.current = 1
    if (event.detail === 0 || !event.nativeEvent.isTrusted) {
      cancelSurfaceClick()
      wake()
      return
    }

    const nativeEvent = event.nativeEvent as PointerEvent & {
      sourceCapabilities?: { firesTouchEvents?: boolean }
    }
    const touch =
      nativeEvent.sourceCapabilities?.firesTouchEvents ?? window.matchMedia('(pointer: coarse)').matches
    const pointerType = nativeEvent.pointerType || pointerDownType || (touch ? 'touch' : 'mouse')
    if (pointerType === 'mouse') {
      lastTouch.current = null
      const now = performance.now()
      const gesture = surfaceGesture
      const action = gesture.click(now, mouseDown.current ?? now, event.detail >= 2)
      mouseDown.current = null
      window.clearTimeout(surfaceClickTimeout.current)
      surfaceClickTimeout.current = undefined
      // Do not call interact() here: it would cancel the new click after an overdue single.
      if (gesture.previousDue && !advanced.current) {
        wake()
        playback.toggle()
      }
      if (action === 'fullscreen') {
        interact()
        void toggleFullscreen()
      } else if (action === 'wait') {
        const token = gesture.token
        surfaceClickTimeout.current = window.setTimeout(() => {
          surfaceClickTimeout.current = undefined
          if (!advanced.current && gesture.due(token)) latestTogglePlayback.current()
        }, MOUSE_DOUBLE_CLICK_MS)
      } else {
        wake()
      }
      return
    }
    cancelSurfaceClick()
    if (pointerType === 'touch') {
      const rect = event.currentTarget.getBoundingClientRect()
      const portion = (event.clientX - rect.left) / rect.width
      const side = portion < 0.4 ? 'left' : portion > 0.6 ? 'right' : null
      const now = performance.now()
      if (side && lastTouch.current?.side === side && now - lastTouch.current.at < 350) {
        seekRelative(side === 'right' ? settings.forward : -settings.back)
        lastTouch.current = null
        wake()
        return
      }
      lastTouch.current = side ? { side, at: now } : null
    }
    if (shown && !paused && !loading && !ended) {
      setShown(false)
    } else {
      wake()
    }
  }

  function onKey(event: KeyboardEvent) {
    if (event.defaultPrevented || event.ctrlKey || event.metaKey || event.altKey || !root.current) return
    cancelSurfaceClick()
    wake()
    const activePanel = panel ? panelElement.current : null
    if (event.key === 'Tab') {
      const area = activePanel ?? root.current
      const focusable = Array.from(
        area.querySelectorAll<HTMLElement>(
          'button:not([disabled]), input:not([disabled]), select:not([disabled])',
        ),
      ).filter((element) => element.getClientRects().length > 0)
      const first = focusable[0]
      const last = focusable.at(-1)
      if (!first) return
      if (
        !area.contains(document.activeElement) ||
        (event.shiftKey && (document.activeElement === first || document.activeElement === area)) ||
        (!event.shiftKey && document.activeElement === last)
      ) {
        event.preventDefault()
        const target = event.shiftKey ? last : first
        target?.focus()
      }
      return
    }
    if (event.isComposing) return
    const editing =
      event.target instanceof HTMLElement &&
      (event.target.isContentEditable || !!event.target.closest('input, select, textarea'))
    if (activePanel && event.key.startsWith('Arrow')) {
      // Editors keep native cursor and selection keys. On the other rows navigate the
      // visible choices without seeking or changing volume behind the menu.
      if (editing) return
      event.preventDefault()
      const rows = Array.from(
        activePanel.querySelectorAll<HTMLElement>('button:enabled, select:enabled, input:enabled'),
      ).filter((element) => element.getClientRects().length > 0)
      if (!rows.length) return
      const current = rows.findIndex((element) => element === document.activeElement)
      const step = event.key === 'ArrowDown' || event.key === 'ArrowRight' ? 1 : -1
      const start = step > 0 ? 0 : rows.length - 1
      const target = current < 0 ? start : (current + step + rows.length) % rows.length
      rows[target]?.focus()
      return
    }
    if (event.key === ' ' && event.target instanceof HTMLButtonElement) return
    if ((event.key === 'PageDown' || event.key === 'PageUp') && (panel || event.shiftKey)) return
    // Esc always dismisses the active layer. All other keys belong to a focused editor.
    const action = keyAction(event.key, settings.shortcuts, false, false, editing && event.key !== 'Escape')
    if (!action) return
    event.preventDefault()
    if (event.repeat && !keyAction(event.key, settings.shortcuts, true, false, false)) return
    interact()
    switch (action) {
      case 'exit': {
        const target = exitTarget(
          !!panel || (!!showNext && !ended),
          document.fullscreenElement === root.current,
        )
        if (target === 'panel') {
          if (panel) closePanel(true)
          else {
            card.dismiss()
            setDismissedCredits(true)
          }
        } else if (target === 'fullscreen') void toggleFullscreen()
        else leave()
        break
      }
      case 'toggle':
        togglePlayback()
        break
      case 'back':
        seekRelative(-settings.back)
        break
      case 'forward':
        seekRelative(settings.forward)
        break
      case 'louder':
        adjustVolume(settings.volume + 0.05)
        break
      case 'quieter':
        adjustVolume(settings.volume - 0.05)
        break
      case 'mute':
        playback.setMuted(!muted)
        break
      case 'fullscreen':
        void toggleFullscreen()
        break
      case 'skip':
        skip()
        break
      case 'nextChapter':
      case 'previousChapter': {
        const target = chapterTarget(
          chapterRows.map((chapter) => seconds(chapter.StartPositionTicks)),
          video.current?.currentTime ?? playback.getPosition(),
          action === 'nextChapter',
        )
        if (target != null) playback.seek(target)
        break
      }
      case 'next':
        jumpTo(index + 1)
        break
      case 'previous':
        jumpTo(index - 1)
        break
    }
  }

  usePlayerCommands(
    {
      play: () => {
        cancelSurfaceClick()
        playback.play()
      },
      pause: () => {
        cancelSurfaceClick()
        playback.pause()
      },
      toggle: togglePlayback,
      stop: leave,
      seek: (target) => {
        cancelSurfaceClick()
        playback.seek(target)
      },
      next: () => jumpTo(index + 1),
      previous: () => jumpTo(index - 1),
      key: onKey,
      back: settings.back,
      forward: settings.forward,
    },
    {
      title: item.Name || title,
      artist: item.SeriesName ?? item.Artists?.join(', ') ?? '',
      album: item.Album ?? '',
    },
    {
      paused,
      getPosition: playback.getPosition,
      positionEpoch: playback.positionEpoch,
      duration,
      speed: settings.speed,
      ready,
    },
  )

  const audioTracks = tracksOf(playback.stream?.source?.MediaStreams ?? [], 'Audio')
  const subtitleTracks = tracksOf(playback.stream?.source?.MediaStreams ?? [], 'Subtitle')
  const localAudio = playback.localTracks.audio.find((track) => track.enabled)
  const shortAudio = trackName(
    offline
      ? localAudio && { Language: localAudio.language, Title: localAudio.label }
      : audioTracks.find((track) => track.Index === playback.selectedAudio),
    settings.language,
    t('Default', 'Standard'),
  )
  const localSubtitle = playback.localTracks.subtitles.find((track) => track.mode === 'showing')
  // A converted download may carry a subtitle in its picture; only a note saved with it says so.
  const conversion = playback.stream?.conversion
  const burned = offline && conversion?.compact ? conversion.burned : undefined
  const shortSubtitles =
    burned && !localSubtitle
      ? `${burnedName(burned, settings.language, t)} · ${t('burned in', 'eingebrannt')}`
      : trackName(
          offline
            ? localSubtitle && { Language: localSubtitle.language, Title: localSubtitle.label }
            : subtitleTracks.find((track) => track.Index === playback.selectedSubtitle),
          settings.language,
          t('Off', 'Aus'),
        )
  // Subtitle search of the server's providers, for the version that streams now.
  const searchSource = playback.stream?.source?.Id ?? undefined
  const searchTarget: SearchTarget | undefined =
    !offline && item.MediaType !== 'Audio' && item.Id && searchSource
      ? { itemId: item.Id, sourceId: searchSource }
      : undefined
  const switchFrom = useRef<Stream | undefined>(undefined)
  const subtitleSearch = useSubtitleSearch(session, searchTarget, adoptSubtitle)
  /**
   * Switches to a subtitle the server just added, keeping position, pause, audio track, version
   * and quality. Indices of the current track list are moved to the server's new numbering.
   * False when the search was started for another title or version than the one playing now.
   */
  function adoptSubtitle(started: SearchTarget, result: DownloadedSubtitle): boolean {
    const stream = playback.stream
    if (
      offline ||
      advanced.current ||
      !stream ||
      started.itemId !== item.Id ||
      started.sourceId !== stream.source?.Id
    )
      return false
    const moved = indexMap(stream.source?.MediaStreams ?? [], result.streams)
    // A pending choice counts: selectedAudio already names it.
    const audio = playback.selectedAudio
    trackChain.current = withSubtitle(trackChain.current, result.track)
    switchFrom.current = stream
    playback.changeStream({
      audio: audio === undefined ? undefined : moved.get(audio),
      subtitle: result.track.Index,
    })
    return true
  }
  const searchPhase = subtitleSearch.ui.phase
  useEffect(() => {
    // The first stream after the switch tells whether the new subtitle plays.
    const stream = playback.stream
    const added = subtitleSearch.ui.added
    if (searchPhase !== 'switching' || !added || !stream || stream === switchFrom.current) return
    const offered = (stream.source?.MediaStreams ?? []).some(
      (track) => track.Type === 'Subtitle' && track.Index === added.Index,
    )
    subtitleSearch.controller.settle(
      !offered ? 'missing' : stream.subtitle?.Index === added.Index ? 'on' : 'off',
      !stream.externalSubtitle,
    )
  }, [playback.stream, searchPhase])
  const chapterRows = chapters.filter(
    (chapter) =>
      chapter.StartPositionTicks !== undefined &&
      Number.isFinite(chapter.StartPositionTicks) &&
      chapter.StartPositionTicks >= 0,
  )
  const labelByPanel = {
    audio: t('Audio tracks', 'Tonspuren'),
    subtitles: t('Subtitles', 'Untertitel'),
    subtitleSearch: t('Find subtitles', 'Untertitel suchen'),
    more: t('Playback options', 'Wiedergabeoptionen'),
    quality: t('Quality', 'Qualität'),
    info: t('Media info', 'Medieninfo'),
    chapters: t('Chapters', 'Kapitel'),
    queue: t('Queue', 'Warteschlange'),
  }
  const trackLabel = (label: string, name: string) => `${label} · ${name}`
  const isAudio = item.MediaType === 'Audio'
  const playLabel = paused ? t('Play', 'Wiedergabe') : t('Pause', 'Pause')
  const volumeLabel = muted ? t('Unmute', 'Ton einschalten') : t('Mute', 'Stummschalten')
  const seekDisabled = !ready || !(duration > 0)
  const canPiP = !isAudio && document.pictureInPictureEnabled && ready
  const canFullscreen =
    document.fullscreenEnabled ||
    typeof (video.current as (HTMLVideoElement & { webkitEnterFullscreen?: () => void }) | null)
      ?.webkitEnterFullscreen === 'function'
  const caption = captionStage(settings)
  const stageStyle = {
    '--player-ratio': playback.aspectRatio,
    ...caption.style,
  } as CSSProperties

  function option(label: ReactNode, onSelect: () => void, selected?: boolean, key?: string | number) {
    return (
      <button
        type="button"
        key={key}
        className="player-option"
        aria-pressed={selected}
        onClick={(event) => {
          interact()
          onSelect()
          closePanel(event.detail === 0)
        }}
      >
        {label}
      </button>
    )
  }

  function changeQuality(bitrate: number) {
    playback.changeStream({ bitrate })
  }

  function changeResolution(maxHeight: number) {
    interact()
    if (maxHeight !== playback.maxHeight) playback.changeStream({ maxHeight })
  }

  function panelContent() {
    switch (panel) {
      case 'audio':
        return offline ? (
          playback.localTracks.audio.length ? (
            playback.localTracks.audio.map((track, i) =>
              option(
                track.label || track.language || `${t('Track', 'Spur')} ${i + 1}`,
                () => playback.changeLocalTrack('audio', i),
                track.enabled,
                i,
              ),
            )
          ) : (
            <p>
              {t('The browser plays the default audio track.', 'Der Browser spielt die Standardtonspur.')}
            </p>
          )
        ) : audioTracks.length ? (
          audioTracks.map((track) =>
            option(
              track.DisplayTitle || track.Title || trackName(track, settings.language, String(track.Index)),
              () => {
                const language = seriesLanguage(track.Language ?? null)
                if (seriesId && language) {
                  ctx.update({ seriesAudio: { ...settings.seriesAudio, [seriesId]: language } })
                }
                trackChain.current = withAudio(trackChain.current, track)
                if (playback.selectedAudio !== track.Index) playback.changeStream({ audio: track.Index })
              },
              playback.selectedAudio === track.Index,
              track.Index,
            ),
          )
        ) : (
          <p>{t('No audio tracks available', 'Keine Tonspuren verfügbar')}</p>
        )
      case 'subtitles':
        return (
          <>
            {burned && (
              <p className="player-burned-note" role="note">
                {burnedNote(burned, settings.language, t)}
              </p>
            )}
            {!(burned && !playback.localTracks.subtitles.length) &&
              option(
                t('Off', 'Aus'),
                () => {
                  if (offline) playback.changeLocalTrack('subtitles', -1)
                  else {
                    trackChain.current = withSubtitle(trackChain.current, undefined)
                    if (playback.selectedSubtitle !== -1) playback.changeStream({ subtitle: -1 })
                  }
                },
                offline ? !localSubtitle : playback.selectedSubtitle === -1,
              )}
            {offline
              ? playback.localTracks.subtitles.map((track, i) =>
                  option(
                    track.label || track.language || `${t('Track', 'Spur')} ${i + 1}`,
                    () => playback.changeLocalTrack('subtitles', i),
                    track.mode === 'showing',
                    i,
                  ),
                )
              : subtitleTracks.map((track) =>
                  option(
                    track.DisplayTitle ||
                      track.Title ||
                      trackName(track, settings.language, String(track.Index)),
                    () => {
                      trackChain.current = withSubtitle(trackChain.current, track)
                      if (playback.selectedSubtitle !== track.Index)
                        playback.changeStream({ subtitle: track.Index })
                    },
                    playback.selectedSubtitle === track.Index,
                    track.Index,
                  ),
                )}
            {playback.subtitleFailed && (
              <p role="status">
                {t('Subtitle track could not be loaded.', 'Die Untertitelspur konnte nicht geladen werden.')}
              </p>
            )}
            {searchTarget && (
              <button className="player-option" type="button" onClick={() => openPanel('subtitleSearch')}>
                {labelByPanel.subtitleSearch}
                <ChevronRight aria-hidden="true" size={16} />
              </button>
            )}
          </>
        )
      case 'subtitleSearch':
        return searchTarget ? (
          <SubtitleSearchPanel
            ctx={ctx}
            controller={subtitleSearch.controller}
            ui={subtitleSearch.ui}
            initialLanguage={initialSearchLanguage(settings)}
            interact={interact}
          />
        ) : (
          <p role="status">{t('Waiting for the stream…', 'Warte auf den Stream …')}</p>
        )
      case 'quality': {
        const rates = Array.from(
          new Set([
            0,
            ...bitrateChoicesMbps().map((mbps) => mbps * 1_000_000),
            ...(playback.bitrate > 0 ? [playback.bitrate] : []),
          ]),
        ).sort((a, b) => a - b)
        return (
          <>
            <ResolutionChoice ctx={ctx} value={playback.maxHeight} onChange={changeResolution} />
            {rates.map((rate) =>
              option(
                rate
                  ? `${new Intl.NumberFormat(settings.language, { maximumFractionDigits: 2 }).format(
                      rate / 1_000_000,
                    )} Mbit/s`
                  : t('Automatic', 'Automatisch'),
                () => {
                  if (rate !== playback.bitrate) changeQuality(rate)
                },
                rate === playback.bitrate,
                rate,
              ),
            )}
          </>
        )
      }
      case 'info':
        return (
          <MediaInfo
            ctx={ctx}
            video={video}
            info={{
              offline: !!offline,
              method: offline ? undefined : playback.stream?.method,
              source: playback.stream?.source ?? (offline ? item.MediaSources?.[0] : undefined),
              versions: item.MediaSources?.length ?? 0,
              audio: playback.stream?.audio,
              subtitle: playback.stream?.subtitle,
              externalSubtitle: playback.stream?.externalSubtitle,
              bitrate: playback.bitrate,
              maxHeight: playback.maxHeight,
              mobile: playback.mobile,
              fallback: playback.fallback,
              burnedSubtitle: burned && burnedName(burned, settings.language, t),
            }}
          />
        )
      case 'chapters':
        return chapterRows.map((chapter, i) =>
          option(
            <>
              <span>{chapter.Name || `${t('Chapter', 'Kapitel')} ${i + 1}`}</span>
              <span className="player-option-meta">{formatTime(seconds(chapter.StartPositionTicks))}</span>
            </>,
            () => playback.seek(seconds(chapter.StartPositionTicks)),
            undefined,
            i,
          ),
        )
      case 'queue':
        return queue.map((entry, i) =>
          option(
            <>
              <span>{entry.Name || t('Untitled', 'Ohne Titel')}</span>
              {i === index && <span className="player-option-meta">{t('Now playing', 'Läuft gerade')}</span>}
            </>,
            () => {
              if (i !== index) jumpTo(i)
            },
            i === index,
            i,
          ),
        )
      case 'more':
        return (
          <>
            {!offline && !ended && (
              <button className="player-option" type="button" onClick={() => openPanel('quality')}>
                {labelByPanel.quality}
                <span className="player-option-meta">
                  {qualitySummary(playback.bitrate, playback.maxHeight, t, settings.language)}
                  <ChevronRight aria-hidden="true" size={16} />
                </span>
              </button>
            )}
            {chapterRows.length > 0 && (
              <button className="player-option" type="button" onClick={() => openPanel('chapters')}>
                {labelByPanel.chapters}
                <ChevronRight aria-hidden="true" size={16} />
              </button>
            )}
            {(offline || playback.stream) && (
              <button className="player-option" type="button" onClick={() => openPanel('info')}>
                {labelByPanel.info}
                <ChevronRight aria-hidden="true" size={16} />
              </button>
            )}
            {!isAudio && (
              <button
                type="button"
                className="player-option"
                aria-pressed={zoom}
                onClick={() => setZoom(!zoom)}
              >
                {t('Fill screen', 'Bildschirm ausfüllen')}
              </button>
            )}
            {playback.stream?.externalSubtitle && (
              <label className="player-speed">
                {t('Subtitle delay (s)', 'Untertitelversatz (s)')}
                <input
                  type="number"
                  step={0.1}
                  min={-60}
                  max={60}
                  value={playback.delay}
                  onChange={(event) => playback.setDelay(Number(event.target.value))}
                />
              </label>
            )}
            <label className="player-speed">
              {t('Playback speed', 'Wiedergabetempo')}
              <select
                value={settings.speed}
                onChange={(event) => {
                  interact()
                  ctx.update({ speed: Number(event.target.value) })
                }}
              >
                {Array.from(new Set([0.5, 0.75, 1, 1.25, 1.5, 1.75, 2, settings.speed]))
                  .sort((a, b) => a - b)
                  .map((rate) => (
                    <option value={rate} key={rate}>
                      {rate}×
                    </option>
                  ))}
              </select>
            </label>
            <label className="player-speed player-compact-volume">
              {t('Volume', 'Lautstärke')}
              <input
                type="range"
                min={0}
                max={1}
                step={0.01}
                value={muted ? 0 : settings.volume}
                onChange={(event) => {
                  interact()
                  adjustVolume(Number(event.target.value))
                }}
              />
            </label>
            {canPiP && (
              <button
                className="player-option player-compact-pip"
                type="button"
                onClick={() => {
                  closePanel()
                  void togglePictureInPicture()
                }}
              >
                {pictureInPicture
                  ? t('Exit picture in picture', 'Bild-im-Bild beenden')
                  : t('Picture in picture', 'Bild-im-Bild')}
                <PictureInPicture aria-hidden="true" size={18} />
              </button>
            )}
          </>
        )
    }
  }

  return (
    <div
      ref={root}
      tabIndex={-1}
      role="dialog"
      aria-modal="true"
      aria-label={title}
      className="player"
      data-controls={controlsVisible}
      data-audio={isAudio}
      {...caption.attributes}
      style={stageStyle}
      onFocus={wake}
      onPointerDownCapture={(event) => {
        const hitSurface = event.target === surface.current
        surfacePointer.current = hitSurface ? event.pointerType : ''
        if (!hitSurface || event.pointerType !== 'mouse' || event.button !== 0) cancelSurfaceClick()
      }}
      onClickCapture={(event) => {
        if (event.target !== surface.current) cancelSurfaceClick()
      }}
      onPointerUp={releasePointerFocus}
      onClick={(event) => {
        if (event.detail > 0) releasePointerFocus()
      }}
      onPointerMove={(event) => {
        if (
          event.pointerType === 'mouse' &&
          (event.clientX !== lastMouse.current.x || event.clientY !== lastMouse.current.y)
        ) {
          lastMouse.current = { x: event.clientX, y: event.clientY }
          wake()
        }
      }}
    >
      <div className="player-frame">
        <header className="player-header player-overlay">
          {button(t('Back', 'Zurück'), leave, <ArrowLeft />)}
          <div className="player-title">
            <strong>{title}</strong>
            {description && <span>{description}</span>}
          </div>
        </header>

        <div className="player-stage">
          <video
            style={{ objectFit: zoom ? 'cover' : 'contain' }}
            ref={video}
            className="player-video"
            playsInline
            disableRemotePlayback
            preload="auto"
            aria-label={title}
          />
          {isAudio && (
            <div className="player-audio-art" aria-hidden="true">
              <Music2 strokeWidth={1.3} />
            </div>
          )}
          <div
            className="player-touch"
            aria-hidden="true"
            ref={surface}
            onMouseDown={(event) => {
              // A second press inside the window keeps the first click pending until its release,
              // even on a long press. The shared window decides, not the system's click count.
              if (event.button === 0) {
                mouseDown.current = performance.now()
                window.clearTimeout(surfaceClickTimeout.current)
              }
            }}
            onPointerCancel={cancelSurfaceClick}
            onClick={onSurface}
          />
          {notice && (
            <span className="player-notice" role="status">
              {notice}
            </span>
          )}
          {failed && (
            <div className="player-error" role="alert">
              <strong>{t('Playback failed', 'Wiedergabe fehlgeschlagen')}</strong>
              <button type="button" className="player-primary" onClick={playback.play}>
                {t('Retry', 'Erneut versuchen')}
              </button>
            </div>
          )}
        </div>

        <div className="player-banners">
          {showSkip && (
            <button
              type="button"
              className="player-skip"
              onClick={() => {
                interact()
                skip()
              }}
            >
              {skipLabel(segment.Type, t)}
              <SkipForward aria-hidden="true" size={17} />
              <span
                key={segment.Id ?? segment.StartTicks}
                style={{ animationDuration: `${Math.max(0, settings.intro)}s` }}
              />
            </button>
          )}
          {showNext && (
            <div className="player-next" aria-live={ended ? 'polite' : 'off'}>
              <div className="player-next-text">
                <strong>
                  {stillWatching
                    ? t('Still watching?', 'Schaust du noch?')
                    : next.Type === 'Episode'
                      ? t('Next episode', 'Nächste Folge')
                      : t('Next in queue', 'Als Nächstes')}
                </strong>
                <span>{next.Type === 'Episode' ? subtitleLine(next, t) : next.Name}</span>
                {countdown !== undefined && (
                  <span>
                    {t('Starts in', 'Startet in')} {countdown} s
                  </span>
                )}
              </div>
              <div className="player-next-actions">
                <button type="button" className="player-primary" onClick={() => jumpTo(index + 1)}>
                  {stillWatching ? t('Keep watching', 'Weiterschauen') : t('Play now', 'Jetzt abspielen')}
                </button>
                {countdown !== undefined &&
                  button(
                    t('Cancel countdown', 'Countdown abbrechen'),
                    () => {
                      card.cancel()
                      setCountdown(undefined)
                    },
                    <X />,
                  )}
                {stillWatching && (
                  <button type="button" className="player-label" onClick={leave}>
                    {t('Stop', 'Beenden')}
                  </button>
                )}
              </div>
            </div>
          )}
        </div>

        <footer className="player-controls player-overlay">
          <PlayerTimeline
            duration={duration}
            ready={ready}
            request={request}
            chapterRows={chapterRows}
            trickplay={trickplay}
            offline={offline}
            item={item}
            session={session}
            sourceId={playback.stream?.source?.Id}
            t={t}
            getPosition={playback.getPosition}
            subscribePosition={playback.subscribePosition}
            onInteract={interact}
            onSeek={playback.seek}
            onScrubbingChange={onScrubbingChange}
          />
          <div className="player-control-row">
            <div className="player-transport">
              {previous &&
                button(
                  t('Previous in queue', 'Zurück in der Warteschlange'),
                  () => jumpTo(index - 1),
                  <SkipBack />,
                )}
              {button(
                t(`Back ${settings.back} seconds`, `${settings.back} Sekunden zurück`),
                () => {
                  interact()
                  seekRelative(-settings.back)
                },
                <span className="player-skip-icon">
                  <RotateCcw />
                  {settings.back}
                </span>,
                undefined,
                seekDisabled,
              )}
              {button(
                playLabel,
                togglePlayback,
                loading || buffering ? (
                  <LoaderCircle className="player-spinner" />
                ) : paused ? (
                  <PlayIcon fill="currentColor" />
                ) : (
                  <Pause fill="currentColor" />
                ),
                'player-play',
                loading,
              )}
              {button(
                t(`Forward ${settings.forward} seconds`, `${settings.forward} Sekunden vor`),
                () => {
                  interact()
                  seekRelative(settings.forward)
                },
                <span className="player-skip-icon">
                  <RotateCw />
                  {settings.forward}
                </span>,
                undefined,
                seekDisabled,
              )}
              {next &&
                button(
                  t('Next in queue', 'Weiter in der Warteschlange'),
                  () => jumpTo(index + 1),
                  <SkipForward />,
                )}
            </div>
            <div className="player-volume">
              {button(
                volumeLabel,
                () => {
                  interact()
                  playback.setMuted(!muted)
                },
                muted || settings.volume <= 0 ? <VolumeX /> : <Volume2 />,
              )}
              <input
                type="range"
                min={0}
                max={1}
                step={0.01}
                value={muted ? 0 : settings.volume}
                aria-label={t('Volume', 'Lautstärke')}
                onChange={(event) => {
                  interact()
                  adjustVolume(Number(event.target.value))
                }}
              />
            </div>
            <div className="player-options">
              <button
                type="button"
                className="player-label"
                aria-expanded={panel === 'audio'}
                aria-label={trackLabel(labelByPanel.audio, shortAudio)}
                title={trackLabel(labelByPanel.audio, shortAudio)}
                disabled={ended || failed || (!ready && (offline || !playback.stream))}
                onClick={(event) => openPanel('audio', event.currentTarget, event.detail === 0)}
              >
                <span>{t('Audio', 'Audio')}</span>
                <span>{shortAudio}</span>
              </button>
              <button
                type="button"
                className="player-label"
                aria-expanded={panel === 'subtitles' || panel === 'subtitleSearch'}
                aria-label={trackLabel(labelByPanel.subtitles, shortSubtitles)}
                title={trackLabel(labelByPanel.subtitles, shortSubtitles)}
                disabled={ended || failed || (!ready && (offline || !playback.stream))}
                onClick={(event) => openPanel('subtitles', event.currentTarget, event.detail === 0)}
              >
                <span>{t('Subtitles', 'Untertitel')}</span>
                <span>
                  {burned && <LockKeyhole aria-hidden="true" size={12} />}
                  {burned && !localSubtitle ? burnedName(burned, settings.language, t) : shortSubtitles}
                </span>
              </button>
              {queue.length > 1 && (
                <button
                  type="button"
                  className="player-icon"
                  aria-label={labelByPanel.queue}
                  title={labelByPanel.queue}
                  aria-expanded={panel === 'queue'}
                  onClick={(event) => openPanel('queue', event.currentTarget, event.detail === 0)}
                >
                  <ListVideo aria-hidden="true" />
                </button>
              )}
              <button
                type="button"
                className="player-icon"
                aria-label={labelByPanel.more}
                title={labelByPanel.more}
                aria-expanded={
                  panel === 'more' || panel === 'chapters' || panel === 'quality' || panel === 'info'
                }
                onClick={(event) => openPanel('more', event.currentTarget, event.detail === 0)}
              >
                <Ellipsis aria-hidden="true" />
              </button>
              {canPiP &&
                button(
                  pictureInPicture
                    ? t('Exit picture in picture', 'Bild-im-Bild beenden')
                    : t('Picture in picture', 'Bild-im-Bild'),
                  () => void togglePictureInPicture(),
                  <PictureInPicture />,
                  'player-pip',
                )}
              {canFullscreen &&
                button(
                  full ? t('Exit fullscreen', 'Vollbild beenden') : t('Fullscreen', 'Vollbild'),
                  () => void toggleFullscreen(),
                  full ? <Minimize /> : <Maximize />,
                )}
            </div>
          </div>
        </footer>

        {panel && (
          <section className="player-panel" ref={panelElement} tabIndex={-1} aria-label={labelByPanel[panel]}>
            <div className="player-panel-heading">
              {(panel === 'quality' || panel === 'chapters' || panel === 'info') &&
                button(t('Back to options', 'Zurück zu den Optionen'), () => setPanel('more'), <ArrowLeft />)}
              {panel === 'subtitleSearch' &&
                button(
                  t('Back to subtitles', 'Zurück zu den Untertiteln'),
                  () => setPanel('subtitles'),
                  <ArrowLeft />,
                )}
              <strong>{labelByPanel[panel]}</strong>
              {button(
                t('Close options', 'Optionen schließen'),
                (event) => closePanel(event.detail === 0),
                <X />,
              )}
            </div>
            <div className="player-panel-content">{panelContent()}</div>
          </section>
        )}
      </div>
    </div>
  )
}
