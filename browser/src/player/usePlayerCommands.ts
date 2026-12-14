import { useEffect, useRef } from 'react'

type Commands = {
  back: number
  forward: number
  play: () => void
  pause: () => void
  toggle: () => void
  stop: () => void
  seek: (seconds: number) => void
  next: () => void
  previous: () => void
  key: (event: KeyboardEvent) => void
}

export function usePlayerCommands(
  commands: Commands,
  metadata: { title: string; artist: string; album: string },
  state: {
    paused: boolean
    getPosition: () => number
    positionEpoch: number
    duration: number
    speed: number
    ready: boolean
  },
) {
  const commandsRef = useRef(commands)
  commandsRef.current = commands
  const getPositionRef = useRef(state.getPosition)
  getPositionRef.current = state.getPosition

  useEffect(() => {
    function keyboard(event: KeyboardEvent) {
      commandsRef.current.key(event)
    }
    function remote(event: Event) {
      const detail = (event as CustomEvent<{ command?: string; seconds?: number }>).detail
      if (!detail || typeof detail.command !== 'string') return
      const { play, pause, toggle, stop, seek, next, previous } = commandsRef.current
      switch (detail.command.toLowerCase()) {
        case 'playpause':
          toggle()
          break
        case 'pause':
          pause()
          break
        case 'unpause':
          play()
          break
        case 'stop':
          stop()
          break
        case 'seek':
          if (typeof detail.seconds === 'number' && Number.isFinite(detail.seconds)) seek(detail.seconds)
          break
        case 'nexttrack':
          next()
          break
        case 'previoustrack':
          previous()
          break
      }
    }
    window.addEventListener('keydown', keyboard)
    window.addEventListener('chili-command', remote)
    return () => {
      window.removeEventListener('keydown', keyboard)
      window.removeEventListener('chili-command', remote)
    }
  }, [])

  useEffect(() => {
    const session = navigator.mediaSession
    if (!session) return
    const actions: Partial<Record<MediaSessionAction, MediaSessionActionHandler>> = {
      play: () => commandsRef.current.play(),
      pause: () => commandsRef.current.pause(),
      stop: () => commandsRef.current.stop(),
      nexttrack: () => commandsRef.current.next(),
      previoustrack: () => commandsRef.current.previous(),
      seekbackward: ({ seekOffset }) =>
        commandsRef.current.seek(getPositionRef.current() - (seekOffset ?? commandsRef.current.back)),
      seekforward: ({ seekOffset }) =>
        commandsRef.current.seek(getPositionRef.current() + (seekOffset ?? commandsRef.current.forward)),
      seekto: ({ seekTime }) => {
        if (typeof seekTime === 'number') commandsRef.current.seek(seekTime)
      },
    }
    for (const [action, handler] of Object.entries(actions)) {
      try {
        session.setActionHandler(action as MediaSessionAction, handler)
      } catch {
        /* Optional action. */
      }
    }
    return () => {
      for (const action of Object.keys(actions)) {
        try {
          session.setActionHandler(action as MediaSessionAction, null)
        } catch {
          /* Optional action. */
        }
      }
      session.metadata = null
      session.playbackState = 'none'
      session.setPositionState?.()
    }
  }, [])

  useEffect(() => {
    if (navigator.mediaSession && typeof MediaMetadata !== 'undefined') {
      navigator.mediaSession.metadata = new MediaMetadata(metadata)
    }
  }, [metadata.title, metadata.artist, metadata.album])

  useEffect(() => {
    const session = navigator.mediaSession
    if (!session) return
    session.playbackState = state.ready ? (state.paused ? 'paused' : 'playing') : 'none'
    if (state.ready && state.duration > 0 && Number.isFinite(state.duration)) {
      session.setPositionState?.({
        duration: state.duration,
        position: Math.min(state.duration, Math.max(0, getPositionRef.current())),
        playbackRate: Math.min(4, Math.max(0.25, state.speed || 1)),
      })
    } else {
      session.setPositionState?.()
    }
  }, [state.ready, state.paused, state.positionEpoch, state.duration, state.speed])
}
