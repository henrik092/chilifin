import { useCallback, useEffect, useRef, useState } from 'react'
import type Hls from 'hls.js'
import type { Context, Play } from '../contracts'
import { reporter } from '../progress'
import { clampPosition, isMobileConnection, seconds } from './model'
import {
  hlsRequest,
  nativeMediaUrl,
  resolveStream,
  subtitleBlob,
  type Stream,
  type StreamConfig,
} from './stream'

type NativeAudioTrack = { id?: string; label?: string; language?: string; enabled: boolean }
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
    bitrate: (mobile ? settings.mobileQuality : settings.quality) || 0,
    sourceId: request.sourceId,
  }))
  const [generation, setGeneration] = useState(0)
  const [stream, setStream] = useState<Stream>()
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
  const [active, setActive] = useState(request)
  if (active !== request) {
    setActive(request)
    setDelay(0)
    setConfig({ bitrate: mobile ? settings.mobileQuality : settings.quality, sourceId: request.sourceId })
    positionRef.current = request.seconds ?? 0
    setStream(undefined)
    setEnded(false)
    setReady(false)
    setLoading(true)
  }
  useEffect(() => {
    resume.current = { seconds: request.seconds ?? 0, playing: true }
  }, [request])
  const stopRef = useRef<(ended?: boolean) => void>(() => {})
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

    async function load() {
      try {
        if (offline) {
          const { offlineUrl } = await import('../storage')
          if (signal.aborted || hasMediaError) return
          const url = await offlineUrl(session, item)
          if (signal.aborted || hasMediaError) {
            URL.revokeObjectURL(url)
            return
          }
          offlineBlob = url
          currentStream = { url, hls: false, method: 'DirectPlay' }
        } else {
          currentStream = await resolveStream(session, request, config, settingsRef.current, signal)
          if (signal.aborted || hasMediaError) return
        }
        setStream(currentStream)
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
      nativeAudio?.removeEventListener('addtrack', syncLocalTracks)
      stop(media.ended)
      media.pause()
      hls?.destroy()
      applyOffset.current = () => {}
      trackElement?.remove()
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
      resume.current = { seconds: ended ? 0 : resume.current.seconds, playing: true }
      setConfig((previous) => (failed ? { ...previous, forceTranscode: false } : previous))
      setGeneration((value) => value + 1)
      return
    }
    resume.current.playing = true
    if (ready) void video.current?.play().catch(() => {})
  }

  function pause() {
    resume.current.playing = false
    video.current?.pause()
  }

  function changeStream(options: Partial<StreamConfig>) {
    const media = video.current
    resume.current = {
      seconds: ready && media ? media.currentTime : resume.current.seconds,
      playing: ready && media ? !media.paused : resume.current.playing,
    }
    setConfig((previous) => ({
      bitrate: previous.bitrate,
      sourceId: stream?.source?.Id ?? previous.sourceId,
      audio: stream?.audio?.Index ?? previous.audio,
      subtitle: stream?.subtitle?.Index ?? previous.subtitle ?? (stream ? -1 : undefined),
      ...options,
    }))
  }

  function changeLocalTrack(kind: 'audio' | 'subtitles', index: number) {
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
    seek,
    play,
    pause,
    stop,
    toggle: () => (paused ? play() : pause()),
    changeStream,
    changeLocalTrack,
    setMuted,
  }
}
