import { originalDownloadId } from './generated/player.mjs'

/** Subtitle search uses the cut's own library id, or the parent for a non-library stream. */
export function versionId(target: { itemId: string; sourceId?: string }): string {
  return originalDownloadId(target.itemId, target.sourceId ?? null, true) ?? target.itemId
}
