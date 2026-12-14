import {
  useCallback,
  useEffect,
  useLayoutEffect,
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
  activeSegment,
  CONTROLS_TIMEOUT,
  formatTime,
  NEXT_COUNTDOWN,
  nextMode,
  queueFor,
  seconds,
  SEEK_STEP,
  trackLanguage,
  trackName,
  tracksOf,
} from './model'
import { loadEpisodes, loadPlayerMetadata, loadSegments } from './stream'
import { usePlayback } from './usePlayback'
import { usePlayerCommands } from './usePlayerCommands'
import { Preview } from './Preview'
import './player.css'

type Props = { ctx: Context; request: Play; close: () => void }
type Panel = 'audio' | 'subtitles' | 'more' | 'quality' | 'chapters' | 'queue'
type T = Context['t']
const MOUSE_DOUBLE_CLICK_MS = 500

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

function button(label: string, action: () => void, icon: ReactNode, extra?: string, disabled = false) {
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
  const [activeRequest, setActiveRequest] = useState(request)
  if (activeRequest !== request) {
    setActiveRequest(request)
    setSeekPreview(undefined)
    setPosition(getPosition())
  }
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
    setSeekPreview(value)
    onScrubbingChange(value !== undefined)
  }

  function commitSeek(target: number) {
    if (seekPreview === undefined) return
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
  const [segment, setSegment] = useState<MediaSegmentDto>()
  const [nearEnd, setNearEnd] = useState(false)
  const [pastZero, setPastZero] = useState(false)
  const [episodes, setEpisodes] = useState<Item[]>([])
  const hasEpisodeLookup = !offline && !request.queue && item.Type === 'Episode' && !!item.Id
  const [queueReady, setQueueReady] = useState(!hasEpisodeLookup)
  const [countdown, setCountdown] = useState<number>()
  const [stillWatching, setStillWatching] = useState(false)
  const [autoCancelled, setAutoCancelled] = useState(false)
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
    setAutoCancelled(false)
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
    setSegment(undefined)
    setNearEnd(false)
    setPastZero(false)
    setNotice('')
  }
  useLayoutEffect(() => {
    return () => {
      cancelSurfaceClick()
      lastTouch.current = null
      surfacePointer.current = ''
    }
  }, [request])
  useEffect(() => {
    uninterrupted.current = request.unattended ?? 1
    advanced.current = false
    wake()
  }, [request])
  const { items: queue, index } = queueFor(request, episodes)
  const seriesId = item.Type === 'Episode' ? item.SeriesId || queue[index]?.SeriesId : undefined
  const next = queue[index + 1]
  const previous = queue[index - 1]
  useEffect(() => {
    const update = (pos: number) => {
      const nextSegment =
        settings.skip === 'off' || !ready || ended ? undefined : activeSegment(segments, pos)
      setSegment((prev) => (prev === nextSegment ? prev : nextSegment))
      const isNearEnd = ready && duration > 0 && duration - pos < 30
      setNearEnd((prev) => (prev === isNearEnd ? prev : isNearEnd))
      const isPastZero = pos > 0
      setPastZero((prev) => (prev === isPastZero ? prev : isPastZero))
    }
    update(playback.getPosition())
    return playback.subscribePosition(update)
  }, [playback.subscribePosition, playback.getPosition, settings.skip, ready, ended, segments, duration])
  const controlsVisible =
    shown || paused || Boolean(panel) || scrubbing || loading || buffering || failed || ended || stillWatching
  const showSkip = segment && settings.skip === 'ask' && (controlsVisible || segment !== expiredSegment)
  const showNext = next && (ended || segment?.Type === 'Outro' || (nearEnd && (controlsVisible || pastZero)))

  function wake() {
    setShown(true)
    window.clearTimeout(interactionTimeout.current)
    interactionTimeout.current = window.setTimeout(() => setShown(false), CONTROLS_TIMEOUT)
  }

  function cancelSurfaceClick() {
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
    const play: Play = { item, queue, index, offline }
    if (!offline && seriesId && item.Type === 'Episode' && item.SeriesId === seriesId) {
      // A single-language episode may be a gap in the dub, even at the start of the queue.
      const languages = new Set(audioTracks.map(trackLanguage).filter(Boolean))
      play.queueAudio =
        request.queueAudio ?? (languages.size > 1 ? trackLanguage(playback.stream?.audio) : undefined)
    }
    if (automatic) play.unattended = uninterrupted.current + 1
    playback.stop()
    ctx.play(play)
  }

  const endAction = useRef({ leave, advance: () => jumpTo(index + 1, true) })
  endAction.current = { leave, advance: () => jumpTo(index + 1, true) }

  useEffect(() => {
    if (!ended) setAutoCancelled(false)
  }, [ended])

  useEffect(() => {
    setCountdown(undefined)
    setStillWatching(false)
    if (!ended || !queueReady || advanced.current) return
    if (!next?.Id) {
      endAction.current.leave()
      return
    }
    const episodeChain = item.Type === 'Episode' && next.Type === 'Episode'
    const mode = nextMode(settings.autoplay, episodeChain ? settings.still : 0, uninterrupted.current)
    if (mode === 'ask') {
      setStillWatching(true)
      return
    }
    if (mode !== 'auto' || autoCancelled) return
    setCountdown(NEXT_COUNTDOWN)
    const deadline = Date.now() + NEXT_COUNTDOWN * 1_000
    const interval = window.setInterval(() => {
      const remaining = Math.ceil((deadline - Date.now()) / 1_000)
      if (remaining > 0) setCountdown(remaining)
      else {
        window.clearInterval(interval)
        endAction.current.advance()
      }
    }, 250)
    return () => window.clearInterval(interval)
  }, [ended, queueReady, item.Type, next?.Id, next?.Type, settings.autoplay, settings.still, autoCancelled])

  const seekRef = useRef(playback.seek)
  seekRef.current = playback.seek
  const lastAutoSegment = useRef<MediaSegmentDto | undefined>(undefined)
  useEffect(() => {
    if (!segment) {
      lastAutoSegment.current = undefined
      setExpiredSegment(undefined)
      return
    }
    if (settings.skip === 'auto' && lastAutoSegment.current !== segment) {
      lastAutoSegment.current = segment
      seekRef.current(seconds(segment.EndTicks))
    }
    if (settings.skip !== 'ask') return
    const timeout = window.setTimeout(() => setExpiredSegment(segment), Math.max(0, settings.intro) * 1_000)
    return () => window.clearTimeout(timeout)
  }, [segment, settings.skip, settings.intro])

  function openPanel(name: Panel, opener?: HTMLElement) {
    if (panel === name) {
      closePanel()
      return
    }
    if (opener) panelOpener.current = opener
    interact()
    setPanel(name)
  }

  function closePanel() {
    setPanel(undefined)
    panelOpener.current?.focus({ preventScroll: true })
    panelOpener.current = null
    wake()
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
      flash(delta > 0 ? `+${SEEK_STEP} s` : `−${SEEK_STEP} s`)
    }
  }

  function skip() {
    if (segment) playback.seek(seconds(segment.EndTicks))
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
    const mouseClickPending = surfaceClickTimeout.current !== undefined
    cancelSurfaceClick()

    if (pointerType === 'mouse') {
      lastTouch.current = null
      if (event.detail === 2 && mouseClickPending) {
        interact()
        void toggleFullscreen()
      } else if (event.detail === 1) {
        // A second mouse click can still turn this gesture into a fullscreen toggle.
        surfaceClickTimeout.current = window.setTimeout(() => {
          surfaceClickTimeout.current = undefined
          if (!advanced.current) latestTogglePlayback.current()
        }, MOUSE_DOUBLE_CLICK_MS)
      }
      return
    }
    if (pointerType === 'touch') {
      const rect = event.currentTarget.getBoundingClientRect()
      const portion = (event.clientX - rect.left) / rect.width
      const side = portion < 0.4 ? 'left' : portion > 0.6 ? 'right' : null
      const now = performance.now()
      if (side && lastTouch.current?.side === side && now - lastTouch.current.at < 350) {
        seekRelative(side === 'right' ? SEEK_STEP : -SEEK_STEP)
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
    if (event.key === 'Tab') {
      const focusable = Array.from(
        root.current.querySelectorAll<HTMLElement>(
          'button:not([disabled]), input:not([disabled]), select:not([disabled])',
        ),
      ).filter((element) => element.getClientRects().length > 0)
      const first = focusable[0]
      const last = focusable.at(-1)
      if (!first) return
      if (
        !root.current.contains(document.activeElement) ||
        (event.shiftKey && (document.activeElement === first || document.activeElement === root.current)) ||
        (!event.shiftKey && document.activeElement === last)
      ) {
        event.preventDefault()
        const target = event.shiftKey ? last : first
        target?.focus()
      }
      return
    }
    if (event.key === 'Escape') {
      event.preventDefault()
      if (panel) closePanel()
      else if (document.fullscreenElement === root.current) void toggleFullscreen()
      else leave()
      return
    }
    if (
      event.target instanceof HTMLElement &&
      event.target.closest('input, select, textarea, [contenteditable="true"]')
    )
      return
    if (event.key === ' ' && event.target instanceof HTMLButtonElement) return
    const actions: Record<string, () => void> = {
      ' ': togglePlayback,
      k: togglePlayback,
      ArrowLeft: () => seekRelative(-SEEK_STEP),
      ArrowRight: () => seekRelative(SEEK_STEP),
      ArrowUp: () => adjustVolume(settings.volume + 0.05),
      ArrowDown: () => adjustVolume(settings.volume - 0.05),
      m: () => playback.setMuted(!muted),
      f: () => void toggleFullscreen(),
      s: skip,
      n: () => jumpTo(index + 1),
      p: () => jumpTo(index - 1),
    }
    const action = actions[event.key] ?? actions[event.key.toLowerCase()]
    if (!action) return
    event.preventDefault()
    if (event.repeat && !event.key.startsWith('Arrow')) return
    interact()
    action()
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
      : playback.stream?.audio,
    settings.language,
    t('Audio', 'Audio'),
  )
  const localSubtitle = playback.localTracks.subtitles.find((track) => track.mode === 'showing')
  const shortSubtitles = trackName(
    offline
      ? localSubtitle && { Language: localSubtitle.language, Title: localSubtitle.label }
      : playback.stream?.subtitle,
    settings.language,
    t('Off', 'Aus'),
  )
  const chapterRows = chapters.filter(
    (chapter) =>
      chapter.StartPositionTicks !== undefined &&
      Number.isFinite(chapter.StartPositionTicks) &&
      chapter.StartPositionTicks >= 0,
  )
  const labelByPanel = {
    audio: t('Audio tracks', 'Tonspuren'),
    subtitles: t('Subtitles', 'Untertitel'),
    more: t('Playback options', 'Wiedergabeoptionen'),
    quality: t('Quality', 'Qualität'),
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
  const captionColor =
    settings.captionColor && CSS.supports('color', settings.captionColor) ? settings.captionColor : '#fff'
  const stageStyle = {
    '--player-ratio': playback.aspectRatio,
    '--player-caption-size': `${Math.min(250, Math.max(50, settings.captionSize || 100))}%`,
    '--player-caption-color': captionColor,
  } as CSSProperties

  function option(label: ReactNode, onSelect: () => void, selected?: boolean, key?: string | number) {
    return (
      <button
        type="button"
        key={key}
        className="player-option"
        aria-pressed={selected}
        onClick={() => {
          interact()
          onSelect()
          closePanel()
        }}
      >
        {label}
      </button>
    )
  }

  function changeQuality(bitrate: number) {
    playback.changeStream({ bitrate })
    ctx.update(playback.mobile ? { mobileQuality: bitrate } : { quality: bitrate })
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
                const language = trackLanguage(track)
                if (seriesId && language) {
                  ctx.update({ seriesAudio: { ...settings.seriesAudio, [seriesId]: language } })
                }
                if (playback.stream?.audio?.Index !== track.Index)
                  playback.changeStream({ audio: track.Index })
              },
              playback.stream?.audio?.Index === track.Index,
              track.Index,
            ),
          )
        ) : (
          <p>{t('No audio tracks available', 'Keine Tonspuren verfügbar')}</p>
        )
      case 'subtitles':
        return (
          <>
            {option(
              t('Off', 'Aus'),
              () => {
                if (offline) playback.changeLocalTrack('subtitles', -1)
                else if (playback.stream?.subtitle) playback.changeStream({ subtitle: -1 })
              },
              offline ? !localSubtitle : !playback.stream?.subtitle,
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
                      if (playback.stream?.subtitle?.Index !== track.Index)
                        playback.changeStream({ subtitle: track.Index })
                    },
                    playback.stream?.subtitle?.Index === track.Index,
                    track.Index,
                  ),
                )}
            {playback.subtitleFailed && (
              <p role="status">
                {t('Subtitle track could not be loaded.', 'Die Untertitelspur konnte nicht geladen werden.')}
              </p>
            )}
          </>
        )
      case 'quality': {
        const rates = Array.from(
          new Set([
            0,
            1_000_000,
            2_000_000,
            4_000_000,
            8_000_000,
            12_000_000,
            20_000_000,
            40_000_000,
            80_000_000,
            ...(playback.bitrate > 0 ? [playback.bitrate] : []),
          ]),
        ).sort((a, b) => a - b)
        return rates.map((rate) =>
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
        )
      }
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
                <ChevronRight aria-hidden="true" size={16} />
              </button>
            )}
            {chapterRows.length > 0 && (
              <button className="player-option" type="button" onClick={() => openPanel('chapters')}>
                {labelByPanel.chapters}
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
            {!offline && playback.stream && (
              <p className="player-stream-mode">
                {playback.stream.method === 'DirectPlay'
                  ? t('Direct play', 'Direktwiedergabe')
                  : playback.stream.method === 'DirectStream'
                    ? t('Direct stream', 'Direktstream')
                    : t('Transcoding', 'Transcodierung')}{' '}
                · {playback.stream.source?.Container} · {video.current?.videoWidth} ×{' '}
                {video.current?.videoHeight}
              </p>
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
              // Keep the first click pending until the second button release, even on a long press.
              if (event.detail === 2 && event.button === 0) window.clearTimeout(surfaceClickTimeout.current)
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
                      setAutoCancelled(true)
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
                t('Back 10 seconds', '10 Sekunden zurück'),
                () => {
                  interact()
                  seekRelative(-SEEK_STEP)
                },
                <span className="player-skip-icon">
                  <RotateCcw />
                  10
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
                t('Forward 10 seconds', '10 Sekunden vor'),
                () => {
                  interact()
                  seekRelative(SEEK_STEP)
                },
                <span className="player-skip-icon">
                  <RotateCw />
                  10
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
                title={labelByPanel.audio}
                disabled={!ready || ended}
                onClick={(event) => openPanel('audio', event.currentTarget)}
              >
                <span>{t('Audio', 'Audio')}</span>
                {shortAudio}
              </button>
              <button
                type="button"
                className="player-label"
                aria-expanded={panel === 'subtitles'}
                aria-label={trackLabel(labelByPanel.subtitles, shortSubtitles)}
                title={labelByPanel.subtitles}
                disabled={!ready || ended}
                onClick={(event) => openPanel('subtitles', event.currentTarget)}
              >
                <span>{t('Subtitles', 'Untertitel')}</span>
                {shortSubtitles}
              </button>
              {queue.length > 1 && (
                <button
                  type="button"
                  className="player-icon"
                  aria-label={labelByPanel.queue}
                  title={labelByPanel.queue}
                  aria-expanded={panel === 'queue'}
                  onClick={(event) => openPanel('queue', event.currentTarget)}
                >
                  <ListVideo aria-hidden="true" />
                </button>
              )}
              <button
                type="button"
                className="player-icon"
                aria-label={labelByPanel.more}
                title={labelByPanel.more}
                aria-expanded={panel === 'more' || panel === 'chapters' || panel === 'quality'}
                onClick={(event) => openPanel('more', event.currentTarget)}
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
              {(panel === 'quality' || panel === 'chapters') &&
                button(t('Back to options', 'Zurück zu den Optionen'), () => setPanel('more'), <ArrowLeft />)}
              <strong>{labelByPanel[panel]}</strong>
              {button(t('Close options', 'Optionen schließen'), closePanel, <X />)}
            </div>
            <div className="player-panel-content">{panelContent()}</div>
          </section>
        )}
      </div>
    </div>
  )
}
