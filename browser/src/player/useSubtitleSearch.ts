import { useEffect, useMemo, useRef, useSyncExternalStore } from 'react'
import type { Session } from '../contracts'
import {
  remoteSubtitleSource,
  SubtitleSearchController,
  type DownloadedSubtitle,
  type SearchTarget,
} from '../subtitleSearch'

/**
 * The subtitle search of the player: one controller per account, following the title and
 * version on screen. `target` is undefined for downloads and while nothing streams; then nothing
 * is sent. `adopt` is read when a download finishes, so it may change on every render.
 */
export function useSubtitleSearch(
  session: Session,
  target: SearchTarget | undefined,
  adopt: (started: SearchTarget, result: DownloadedSubtitle) => boolean,
) {
  const sessionRef = useRef(session)
  sessionRef.current = session
  const adoptRef = useRef(adopt)
  adoptRef.current = adopt
  const controller = useMemo(
    () =>
      new SubtitleSearchController(
        remoteSubtitleSource(() => sessionRef.current),
        (started, result) => adoptRef.current(started, result),
      ),
    // One controller per account: another account never sees the results or the permission.
    [session.key],
  )
  useEffect(() => {
    controller.activate()
    return () => controller.dispose()
  }, [controller])
  useEffect(() => {
    controller.follow(target)
  }, [controller, target?.itemId, target?.sourceId])
  const ui = useSyncExternalStore(controller.subscribe, () => controller.ui)
  return { controller, ui }
}
