import type { Api } from '@jellyfin/sdk'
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
export type Settings = {
  language: 'de' | 'en'
  audio: string
  seriesAudio?: Record<string, string>
  subtitle: string
  subtitles: 'off' | 'forced' | 'always' | 'auto'
  quality: number
  mobileQuality: number
  volume: number
  speed: number
  autoplay: boolean
  still: number
  intro: number
  skip: 'ask' | 'auto' | 'off'
  captionSize: number
  captionColor: string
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
  query?: string
  title?: string
}
export type Play = {
  item: Item
  queueAudio?: string
  unattended?: number
  seconds?: number
  queue?: Item[]
  index?: number
  offline?: boolean
  sourceId?: string
}
export type Context = {
  session: Session
  settings: Settings
  update: (s: Partial<Settings>) => void
  t: (english: string, german: string) => string
  go: (r: Route) => void
  play: (p: Play) => void
  notify: (message: string) => void
  revision: number
  refresh: () => void
  route: Route
}
