import { useCallback, useEffect, useRef, useState } from 'react'
import type Hls from 'hls.js'
import type { Context, Play } from '../contracts'
import { reporter } from '../progress'
import { offlineSubtitleChoice, type OfflineText } from '../offlineText'
import { clampPosition, isMobileConnection, seconds } from './model'
import { useResumeRewind } from './useResumeRewind'
import { maxHeightOf } from './quality'
import {
  hlsRequest,
  nativeMediaUrl,
  resolveStream,
  subtitleBlob,
  type Stream,
  type StreamConfig,
} from './stream'

export type NativeAudioTrack = { id?: string; label?: string; language?: string; enabled: boolean }
type NativeVideo = HTMLVideoElement & { audioTracks?: EventTarget & ArrayLike<NativeAudioTrack> }
type LocalTracks = { audio: NativeAudioTrack[]; subtitles: TextTrack[] }

const emptyTracks: LocalTracks = { audio: [], subtitles: [] }
const loadTimeout = 60_000
const progressInterval = 10_000

export function usePlayback(ctx: Context, request: Play) {
  const video = useRef<HTMLVideoElement>(null)
  const { session, settings } = ctx
  const settingsRef = useRef(settings)
  settingsRef.current = settings
  const [mobile] = useState(isMobileConnection)
  const [config, setConfig] = useState<StreamConfig>(() => ({
    bitrate: request.limits?.bitrate ?? ((mobile ? settings.mobileQuality : settings.quality) || 0),
    maxHeight: request.limits?.maxHeight ?? maxHeightOf(settings),
    sourceId: request.sourceId,
    audio: request.audio,
    subtitle: request.subtitle,
  }))
  const [generation, setGeneration] = useState(0)
  // Keep the last track list available while the replacement source is negotiated.
  const [resolved, setResolved] = useState<{ config: StreamConfig; stream: Stream }>()
  const stream = resolved?.stream
  const [localTracks, setLocalTracks] = useState(emptyTracks)
  const positionRef = useRef(clampPosition(request.seconds ?? 0, 0))
  const positionListeners = useRef(new Set<(position: number) => void>())
  const [positionEpoch, setPositionEpoch] = useState(0)
  const getPosition = useCallback(() => positionRef.current, [])
  const subscribePosition = useCallback((listener: (position: number) => void) => {
    positionListeners.current.add(listener)
    return () => {
      positionListeners.current.delete(listener)
    }
  }, [])
  const publishPosition = useCallback((value: number, syncMediaSession = false) => {
    positionRef.current = value
    for (const listener of positionListeners.current) listener(value)
    if (syncMediaSession) setPositionEpoch((n) => n + 1)
  }, [])
  const [duration, setDuration] = useState(() => seconds(request.item.RunTimeTicks))
  const [aspectRatio, setAspectRatio] = useState(16 / 9)
  const [paused, setPaused] = useState(true)
  const [loading, setLoading] = useState(true)
  const [ready, setReady] = useState(false)
  const [buffering, setBuffering] = useState(false)
  const [ended, setEnded] = useState(false)
  const [failed, setFailed] = useState(false)
  const [subtitleFailed, setSubtitleFailed] = useState(false)
  const [delay, setDelay] = useState(0)
  const offset = useRef(0)
  const applyOffset = useRef<() => void>(() => {})
  useEffect(() => {
    offset.current = delay
    applyOffset.current()
  }, [delay])
  const [muted, setMuted] = useState(false)
  const resume = useRef({ seconds: positionRef.current, playing: true })
  const viewerPause = useResumeRewind(settings, request)
  const [active, setActive] = useState(request)
  if (active !== request) {
    setActive(request)
    setDelay(0)
    setConfig({
      bitrate: request.limits?.bitrate ?? (mobile ? settings.mobileQuality : settings.quality),
      maxHeight: request.limits?.maxHeight ?? maxHeightOf(settings),
      sourceId: request.sourceId,
      audio: request.audio,
      subtitle: request.subtitle,
    })
    positionRef.current = request.seconds ?? 0
    setResolved(undefined)
    setEnded(false)
    setReady(false)
    setLoading(true)
  }
  useEffect(() => {
    resume.current = { seconds: request.seconds ?? 0, playing: true }
  }, [request])
  const stopRef = useRef<(ended?: boolean) => void>(() => {})
  // The viewer's pick among local subtitles for this request, kept across reloads of the same
  // title (replay, retry): a saved track index, -1 for off, undefined for a track of the file.
  const localChoice = useRef<{ request: Play; index?: number }>(undefined)
  const savedIndex = useRef(new Map<TextTrack, number>())
  const sessionRef = useRef(session)
  sessionRef.current = session

  useEffect(() => {
    const element = video.current
    if (!element) return
    const media = element
    const [item, offline] = [request.item, request.offline]
    const session = sessionRef.current
    const controller = new AbortController()
    const { signal } = controller
    const start = { ...resume.current }
    let currentStream: Stream | undefined
    let hls: Hls | undefined
    let offlineBlob: string | undefined
    let captionBlob: string | undefined
    let trackElement: HTMLTrackElement | undefined
    let savedTracks: { element: HTMLTrackElement; url: string }[] = []
    let savedChoice: { show?: number; exclusive: boolean } | undefined
    let savedText: OfflineText | undefined
    let report: ReturnType<typeof reporter> | undefined
    let started = false
    let resumeApplied = false
    let hasMediaError = false
    let stopped = false
    let lastValid = start.seconds

    setLoading(true)
    setReady(false)
    setBuffering(false)
    setFailed(false)
    setSubtitleFailed(false)
    setEnded(false)
    setPaused(true)
    setLocalTracks(emptyTracks)
    publishPosition(start.seconds, true)
    savedIndex.current = new Map()
    if (localChoice.current?.request !== request) localChoice.current = undefined
    const remembered = localChoice.current

    function stop(complete = false) {
      if (stopped) return
      stopped = true
      report?.stop(media.error || hasMediaError ? lastValid : media.currentTime, complete)
      report = undefined
    }
    stopRef.current = stop

    function fail() {
      if (signal.aborted || hasMediaError) return
      hasMediaError = true
      controller.abort()
      window.clearTimeout(deadline)
      stop()
      const negotiated = currentStream
      const position = started ? lastValid : start.seconds
      const playing = started && !media.ended ? !media.paused || resume.current.playing : start.playing
      resume.current = { seconds: position, playing }
      media.pause()
      hls?.destroy()
      hls = undefined
      media.removeAttribute('src')
      media.load()
      if (!offline && !config.forceTranscode) {
        setConfig({
          ...config,
          forceTranscode: true,
          sourceId: negotiated?.source?.Id ?? config.sourceId,
          audio: negotiated?.audio?.Index ?? config.audio,
          subtitle: negotiated ? (negotiated.subtitle?.Index ?? -1) : config.subtitle,
        })
      } else {
        setLoading(false)
        setReady(false)
        setBuffering(false)
        setFailed(true)
      }
    }

    const deadline = window.setTimeout(fail, loadTimeout)
    function syncDuration() {
      const known = seconds(currentStream?.source?.RunTimeTicks ?? item.RunTimeTicks)
      const actual = media.duration
      setDuration(Number.isFinite(actual) && actual > 0 ? actual : known)
      if (media.videoWidth && media.videoHeight) setAspectRatio(media.videoWidth / media.videoHeight)
    }

    function syncLocalTracks() {
      if (!offline) return
      // Browsers can enable another track while parsing the file or a later <track>.
      // Reconcile just the automatic selection. A manual selection takes precedence.
      if (savedChoice?.exclusive && localChoice.current === remembered) {
        for (const track of Array.from(media.textTracks)) {
          if (track.kind !== 'subtitles' && track.kind !== 'captions') continue
          const show = savedChoice.show !== undefined && savedIndex.current.get(track) === savedChoice.show
          const mode = show ? 'showing' : 'disabled'
          if (track.mode !== mode) track.mode = mode
        }
      }
      setLocalTracks({
        audio: Array.from((media as NativeVideo).audioTracks ?? []),
        subtitles: Array.from(media.textTracks).filter(
          (track) => track.kind === 'subtitles' || track.kind === 'captions',
        ),
      })
    }

    function applyResume() {
      syncDuration()
      syncLocalTracks()
      if (resumeApplied) return
      resumeApplied = true
      const target = clampPosition(start.seconds, media.duration)
      if (target > 0 && Math.abs(media.currentTime - target) > 0.1) media.currentTime = target
    }

    function onCanPlay() {
      if (signal.aborted || stopped || hasMediaError || !currentStream) return
      applyResume()
      if (media.seeking) return
      if (started) {
        setBuffering(false)
        return
      }
      started = true
      window.clearTimeout(deadline)
      setReady(true)
      setLoading(false)
      setBuffering(false)
      publishPosition(media.currentTime, true)
      const { playSessionId, source, method, audio, subtitle } = currentStream
      report = reporter(session, request)
      report.start(
        {
          playSessionId,
          mediaSourceId: source?.Id ?? undefined,
          method,
          audio: audio?.Index,
          subtitle: subtitle?.Index ?? -1,
        },
        media.currentTime,
      )
      if (resume.current.playing) {
        void media.play().catch(() => {
          if (!signal.aborted && !hasMediaError) {
            setPaused(true)
            report?.progress(media.currentTime, true)
          }
        })
      } else {
        report.progress(media.currentTime, true)
      }
    }

    function onTime() {
      if (started && !stopped && !media.error && !media.seeking) {
        lastValid = media.currentTime
        publishPosition(lastValid, false)
      }
    }
    function onPlaying() {
      resume.current.playing = true
      setPaused(false)
      setBuffering(false)
      publishPosition(media.currentTime, true)
      report?.progress(media.currentTime, false)
    }
    function onPause() {
      positionRef.current = media.currentTime
      setPaused(true)
      if (media.error || hasMediaError || !started || media.ended) return
      resume.current.playing = false
      report?.progress(media.currentTime, true)
    }
    function onSeeked() {
      if (!started && media.readyState >= HTMLMediaElement.HAVE_FUTURE_DATA) onCanPlay()
      if (!started || media.error) return
      lastValid = media.currentTime
      publishPosition(media.currentTime, true)
      setBuffering(false)
      report?.progress(media.currentTime, media.paused)
    }
    function onEnded() {
      if (!started || stopped) return
      setEnded(true)
      setPaused(true)
      setBuffering(false)
      stop(true)
    }
    function onWaiting() {
      if (!media.paused) setBuffering(true)
    }
    function onPageHide(event: PageTransitionEvent) {
      if (!event.persisted) stop(media.ended)
    }

    const listeners = {
      loadedmetadata: applyResume,
      durationchange: syncDuration,
      resize: syncDuration,
      canplay: onCanPlay,
      timeupdate: onTime,
      playing: onPlaying,
      pause: onPause,
      seeking: onWaiting,
      waiting: onWaiting,
      seeked: onSeeked,
      ended: onEnded,
      error: fail,
    }
    for (const [event, listener] of Object.entries(listeners)) media.addEventListener(event, listener)
    media.textTracks.addEventListener('addtrack', syncLocalTracks)
    media.textTracks.addEventListener('removetrack', syncLocalTracks)
    if (offline) media.textTracks.addEventListener('change', syncLocalTracks)
    const nativeAudio = (media as NativeVideo).audioTracks
    nativeAudio?.addEventListener('addtrack', syncLocalTracks)
    nativeAudio?.addEventListener('removetrack', syncLocalTracks)
    window.addEventListener('pagehide', onPageHide)
    const interval = window.setInterval(
      () => report?.progress(media.currentTime, media.paused),
      progressInterval,
    )

    async function addCaption(plan: Stream) {
      if (!item.Id || !plan.source?.Id || !plan.subtitle || !plan.externalSubtitle) return
      try {
        const url = await subtitleBlob(session, item.Id, plan.source.Id, plan.subtitle.Index, signal)
        if (signal.aborted || hasMediaError || stopped) {
          URL.revokeObjectURL(url)
          return
        }
        captionBlob = url
        trackElement = document.createElement('track')
        trackElement.kind = 'subtitles'
        trackElement.src = url
        trackElement.srclang = plan.subtitle.Language || 'und'
        trackElement.addEventListener('error', () => {
          if (!signal.aborted && !hasMediaError) setSubtitleFailed(true)
        })
        const cues = new Map<TextTrackCue, [number, number]>()
        trackElement.addEventListener('load', () => {
          if (signal.aborted || !trackElement) return
          for (const cue of Array.from(trackElement.track.cues ?? []))
            cues.set(cue, [cue.startTime, cue.endTime])
          applyOffset.current = () => {
            for (const [cue, [start, end]] of cues) {
              cue.startTime = Math.max(0, start + offset.current)
              cue.endTime = Math.max(0.001, end + offset.current)
            }
          }
          applyOffset.current()
        })
        media.append(trackElement)
        trackElement.track.mode = 'showing'
      } catch {
        if (!signal.aborted && !hasMediaError) setSubtitleFailed(true)
      }
    }

    // Saved external subtitles of an original download, offered as local tracks.
    function addSavedSubtitles(text: OfflineText) {
      savedChoice =
        remembered && remembered.index === undefined
          ? { exclusive: false }
          : offlineSubtitleChoice(text, settingsRef.current, remembered?.index ?? request.subtitle)
      for (const saved of text.tracks) {
        if (!saved.vtt) continue
        const url = URL.createObjectURL(new Blob([saved.vtt], { type: 'text/vtt' }))
        const element = document.createElement('track')
        element.kind = 'subtitles'
        element.src = url
        element.srclang = saved.language || 'und'
        element.label = saved.label || saved.title || ''
        element.addEventListener('error', () => {
          if (!signal.aborted && !hasMediaError && element.track.mode === 'showing') setSubtitleFailed(true)
        })
        savedTracks.push({ element, url })
        media.append(element)
        savedIndex.current.set(element.track, saved.index)
        element.track.mode = savedChoice.show === saved.index ? 'showing' : 'disabled'
      }
      syncLocalTracks()
    }

    async function load() {
      try {
        if (offline) {
          const { offlineMedia } = await import('../storage')
          if (signal.aborted || hasMediaError) return
          const { url, conversion, subtitles } = await offlineMedia(session, item)
          if (signal.aborted || hasMediaError) {
            URL.revokeObjectURL(url)
            return
          }
          offlineBlob = url
          currentStream = { url, hls: false, method: 'DirectPlay', conversion }
          savedText = subtitles
        } else {
          currentStream = await resolveStream(session, request, config, settingsRef.current, signal)
          if (signal.aborted || hasMediaError) return
        }
        setResolved({ config, stream: currentStream })
        void addCaption(currentStream)
        const { url, hls: useHls } = currentStream
        if (useHls) {
          const { default: HlsClass, FetchLoader } = await import('hls.js')
          if (signal.aborted || hasMediaError) return
          if (HlsClass.isSupported()) {
            hls = new HlsClass({
              loader: FetchLoader,
              startPosition: start.seconds,
              // Return a rejection to the loader when a manifest references an untrusted location.
              fetchSetup: async (context, init: RequestInit) => hlsRequest(session.api, context.url, init),
            })
            hls.on(HlsClass.Events.ERROR, (_event, data) => {
              if (data.fatal) fail()
            })
            hls.attachMedia(media)
            hls.loadSource(url)
          } else {
            media.src = nativeMediaUrl(session.api, url)
            media.load()
          }
        } else {
          media.src = offline ? url : nativeMediaUrl(session.api, url)
          media.load()
        }
        if (savedText) addSavedSubtitles(savedText)
      } catch {
        fail()
      }
    }
    void load()

    return () => {
      controller.abort()
      window.clearTimeout(deadline)
      window.clearInterval(interval)
      window.removeEventListener('pagehide', onPageHide)
      for (const [event, listener] of Object.entries(listeners)) media.removeEventListener(event, listener)
      media.textTracks.removeEventListener('addtrack', syncLocalTracks)
      media.textTracks.removeEventListener('removetrack', syncLocalTracks)
      media.textTracks.removeEventListener('change', syncLocalTracks)
      nativeAudio?.removeEventListener('addtrack', syncLocalTracks)
      stop(media.ended)
      media.pause()
      applyOffset.current = () => {}
      // Disabling first clears the browser's active cue boxes. Removing a showing track
      // after hls.js has detached the video can leave the old line painted over the new one.
      if (trackElement) {
        trackElement.track.mode = 'disabled'
        trackElement.remove()
      }
      for (const { element, url } of savedTracks) {
        element.track.mode = 'disabled'
        element.remove()
        URL.revokeObjectURL(url)
      }
      savedTracks = []
      hls?.destroy()
      media.removeAttribute('src')
      media.load()
      if (captionBlob) URL.revokeObjectURL(captionBlob)
      if (offlineBlob) URL.revokeObjectURL(offlineBlob)
    }
  }, [session.key, request, config, generation])

  useEffect(() => {
    const media = video.current
    if (!media) return
    media.volume = Math.min(1, Math.max(0, settings.volume))
    const rate = Number.isFinite(settings.speed) ? Math.min(4, Math.max(0.25, settings.speed)) : 1
    media.defaultPlaybackRate = rate
    media.playbackRate = rate
    media.muted = muted
  }, [settings.volume, settings.speed, muted, request, config, generation])

  function seek(target: number) {
    const media = video.current
    if (!media || !ready || !Number.isFinite(target)) return
    const position = clampPosition(target, duration)
    if (ended) {
      resume.current = { seconds: position, playing: false }
      setGeneration((value) => value + 1)
    } else {
      media.currentTime = position
      publishPosition(position, true)
    }
  }

  function play() {
    if (failed || ended) {
      viewerPause.cancel()
      resume.current = { seconds: ended ? 0 : resume.current.seconds, playing: true }
      setConfig((previous) => (failed ? { ...previous, forceTranscode: false } : previous))
      setGeneration((value) => value + 1)
      return
    }
    resume.current.playing = true
    const media = video.current
    if (!ready || !media) return
    // Only a viewer resume of a paused title may skip back; resuming running playback drops the pause.
    if (media.paused) {
      const target = viewerPause.resumed(media.currentTime)
      if (target < media.currentTime) seek(target)
    } else {
      viewerPause.cancel()
    }
    void media.play().catch(() => {})
  }

  function pause() {
    resume.current.playing = false
    const media = video.current
    if (ready && media && !media.paused && !media.ended) viewerPause.paused(media.currentTime)
    media?.pause()
  }

  // Decide from the element, not from rendered state: `play()` and `pause()` change `paused` at
  // once, while the events that update the state arrive later. Quick presses must alternate.
  // Before the first frame the pending start decides; buffering counts as playing.
  function toggle() {
    const media = video.current
    const running = failed || ended ? false : ready && media ? !media.paused : resume.current.playing
    if (running) pause()
    else play()
  }

  function changeStream(options: Partial<StreamConfig>) {
    const media = video.current
    resume.current = {
      seconds: ready && media ? media.currentTime : resume.current.seconds,
      playing: ready && media ? !media.paused : resume.current.playing,
    }
    setConfig((previous) => {
      // A newer choice can arrive before PlaybackInfo. Only an answer to this exact
      // request can replace its indices (e.g. if the selected track went away).
      const actual = resolved?.config === previous ? resolved.stream : undefined
      return {
        ...previous,
        sourceId: actual?.source?.Id ?? previous.sourceId,
        audio: actual ? actual.audio?.Index : previous.audio,
        subtitle: actual ? (actual.subtitle?.Index ?? -1) : previous.subtitle,
        ...options,
      }
    })
  }

  function changeLocalTrack(kind: 'audio' | 'subtitles', index: number) {
    if (kind === 'subtitles') {
      const track = localTracks.subtitles[index]
      localChoice.current = {
        request,
        index: track ? savedIndex.current.get(track) : -1,
      }
    }
    if (kind === 'audio') {
      localTracks.audio.forEach((track, i) => {
        track.enabled = index === i
      })
    } else {
      localTracks.subtitles.forEach((track, i) => {
        track.mode = index === i ? 'showing' : 'disabled'
      })
    }
    setLocalTracks({ ...localTracks })
  }

  function stop() {
    const media = video.current
    stopRef.current(media?.ended)
    media?.pause()
  }

  return {
    video,
    stream,
    selectedAudio: resolved?.config === config ? stream?.audio?.Index : config.audio,
    selectedSubtitle: (resolved?.config === config ? stream?.subtitle?.Index : config.subtitle) ?? -1,
    localTracks,
    getPosition,
    subscribePosition,
    positionEpoch,
    duration,
    aspectRatio,
    paused,
    loading,
    ready,
    buffering,
    ended,
    failed,
    subtitleFailed,
    delay,
    setDelay,
    muted,
    mobile,
    bitrate: config.bitrate,
    maxHeight: config.maxHeight ?? 0,
    /** The original failed in this browser and the player switched to transcoding. */
    fallback: config.forceTranscode === true,
    seek,
    play,
    pause,
    stop,
    toggle,
    changeStream,
    changeLocalTrack,
    setMuted,
  }
}
