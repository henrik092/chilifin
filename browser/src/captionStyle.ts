import { captionCss, captionKind, captionValues } from './generated/player.mjs'
import type { Settings } from './contracts'

/** The device-only subtitle look in Settings. Values come from localStorage and may be anything. */
export type CaptionFields = Partial<
  Pick<
    Settings,
    'captionSize' | 'captionColor' | 'captionBold' | 'captionItalic' | 'captionEdge' | 'captionBackground'
  >
>

export const captionReset: Required<CaptionFields> = {
  captionSize: 100,
  captionColor: '#ffffff',
  captionBold: false,
  captionItalic: false,
  captionEdge: 'auto',
  captionBackground: -1,
}

/** Cleaned values (shared Kotlin rules): unknown or broken entries fall back to the browser's own look. */
export function captionValuesOf(s: CaptionFields) {
  return captionValues(
    s.captionSize,
    s.captionColor,
    s.captionBold,
    s.captionItalic,
    s.captionEdge,
    s.captionBackground,
  )
}

function cssOf(s: CaptionFields, preview: boolean) {
  return captionCss(
    s.captionSize,
    s.captionColor,
    s.captionBold,
    s.captionItalic,
    s.captionEdge,
    s.captionBackground,
    preview,
  )
}

/**
 * CSS variables and data attributes for the player element. player.css only writes a `::cue`
 * property when its attribute is present, so "browser default" keeps the browser's own cue box.
 */
export function captionStage(s: CaptionFields): {
  style: Record<string, string>
  attributes: Record<string, string>
} {
  const css = cssOf(s, false)
  const style: Record<string, string> = {
    '--player-caption-size': css.size,
    '--player-caption-color': css.color,
  }
  const attributes: Record<string, string> = {}
  if (css.weight) attributes['data-caption-bold'] = 'true'
  if (css.fontStyle) attributes['data-caption-italic'] = 'true'
  if (css.shadow) {
    style['--player-caption-shadow'] = css.shadow
    attributes['data-caption-shadow'] = 'true'
  }
  if (css.background) {
    style['--player-caption-background'] = css.background
    attributes['data-caption-background'] = 'true'
  }
  return { style, attributes }
}

/** Inline style for an element that imitates a cue (settings preview), browser defaults filled in. */
export function captionPreviewStyle(s: CaptionFields, baseRem = 1.25): Record<string, string> {
  const css = cssOf(s, true)
  const size = captionValuesOf(s).size
  const style: Record<string, string> = {
    fontSize: `${(baseRem * size) / 100}rem`,
    color: css.color,
    fontWeight: css.weight ?? 'normal',
    fontStyle: css.fontStyle ?? 'normal',
    textShadow: css.shadow ?? 'none',
  }
  if (css.background) style.backgroundColor = css.background
  return style
}

/**
 * A short note for a subtitle track that does not follow the caption style, or '' for plain text.
 * In the browser every track that is not sent as WebVTT is burned into the video by the server.
 */
export function captionTrackNote(
  codec: string | null | undefined,
  burnedIn: boolean,
  t: (english: string, german: string) => string,
): string {
  switch (captionKind(codec ?? null, burnedIn)) {
    case 'burned_in':
      return t('burned in', 'eingebrannt')
    case 'image':
      return t('image', 'Bild')
    case 'styled':
      return t('own style', 'eigener Stil')
    default:
      return ''
  }
}
