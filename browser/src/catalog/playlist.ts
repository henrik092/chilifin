import { getPlaylistApi } from '@jellyfin/sdk/lib/utils/api/playlist-api'
import type { Session } from '../contracts'

export type PlaylistAccess = 'owner' | 'editor' | 'read-only' | 'unknown'
function statusOf(error: unknown): number | undefined {
  if (typeof error !== 'object' || error === null) return undefined
  const response = (error as { response?: { status?: unknown } }).response
  return typeof response?.status === 'number' ? response.status : undefined
}

export async function playlistAccess(
  session: Session,
  playlistId: string,
  signal?: AbortSignal,
): Promise<PlaylistAccess> {
  const api = getPlaylistApi(session.api)
  const opts = signal ? { signal } : undefined
  try {
    await api.getPlaylistUsers({ playlistId }, opts)
    return 'owner'
  } catch (error) {
    if (signal?.aborted) throw error
    if (statusOf(error) !== 403) return 'unknown'
  }
  try {
    const { data } = await api.getPlaylistUser({ playlistId, userId: session.userId }, opts)
    return data?.CanEdit ? 'editor' : 'read-only'
  } catch (error) {
    if (signal?.aborted) throw error
    const status = statusOf(error)
    return status === 403 || status === 404 ? 'read-only' : 'unknown'
  }
}
