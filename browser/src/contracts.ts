import type { Api } from '@jellyfin/sdk'
import type { ProfileLanguages } from './profileLanguages'
import type { CarriedTracks } from './player/carriedTracks'
import type { BaseItemDto } from '@jellyfin/sdk/lib/generated-client/models'
export type Item = BaseItemDto
export type Session = {
  api: Api
  userId: string
  key: string
  name: string
  server: string
  canDownload: boolean
}
export type SegmentMode = 'ask' | 'auto' | 'off'
export type NextWhen = 'end' | 'credits' | 'never'
export type PlaybackPreferences = {
  audio: string
  /** Second audio language for files without the first one; '' = none. */
  audioFallback: string
  subtitle: string
  subtitles: 'off' | 'forced' | 'always' | 'auto' | 'default' | 'smart'
  back: number
  forward: number
  resumeBack: number
  minPause: number
  autoplay: boolean
  still: number
  delay: number
  /** When the next title is offered, same as Android's "Show next up" (player-core NextUpTiming). */
  nextWhen: NextWhen
  intro: number
  skip: SegmentMode
  outro: SegmentMode
  recap: SegmentMode
  preview: SegmentMode
  commercial: SegmentMode
  shortcuts: string
}
export type Settings = PlaybackPreferences & {
  /** Manual dubs for this account in this browser only. */
  seriesAudio?: Record<string, string>
  readonly profileLanguages?: ProfileLanguages
  language: string
  quality: number
  mobileQuality: number
  /** Device-only maximum picture height, 0 or missing = no limit (player-core QualityLimits). */
  maxResolution?: number
  volume: number
  speed: number
  captionSize: number
  captionColor: string
  // Device-only subtitle look; missing means the browser's own look (see captionStyle.ts).
  captionBold?: boolean
  captionItalic?: boolean
  captionEdge?: string
  captionBackground?: number
  hidden: string[]
}
export type Route = {
  page:
    | 'shelf'
    | 'home'
    | 'search'
    | 'libraries'
    | 'favorites'
    | 'history'
    | 'settings'
    | 'downloads'
    | 'remote'
    | 'discover'
    | 'library'
    | 'detail'
  id?: string
  parentId?: string
  homeVideoFolder?: boolean
  query?: string
  title?: string
}
export type Play = {
  item: Item
  queueAudio?: string
  unattended?: number
  /** In-player limits last until the viewer leaves the player, including subsequent episodes. */
  limits?: { bitrate: number; maxHeight: number }
  /** An explicit playlist/collection starts each entry at zero, even a repeated item. */
  playlist?: boolean
  seconds?: number
  queue?: Item[]
  index?: number
  offline?: boolean
  sourceId?: string
  /** Audio stream picked before playback (detail page), for this item only; missing = automatic. */
  audio?: number
  /** Subtitle stream picked before playback, -1 = off; missing = automatic. */
  subtitle?: number
  /** Track choices made in the player for the previous episode of this series (player/carriedTracks.ts). */
  tracks?: CarriedTracks
}
export type Context = {
  session: Session
  settings: Settings
  update: (s: Partial<Settings>) => void
  t: (english: string, german: string, ...values: (string | number)[]) => string
  go: (r: Route) => void
  play: (p: Play) => void
  notify: (message: string) => void
  revision: number
  refresh: () => void
  route: Route
}
