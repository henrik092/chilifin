import { readFileSync } from 'node:fs'
import { expect, test } from 'vitest'
import { captionCss, captionKind, captionValues } from './generated/player.mjs'
import {
  captionPreviewStyle,
  captionReset,
  captionStage,
  captionTrackNote,
  captionValuesOf,
} from './captionStyle'

// Android's unit tests and the desktop JVM tests consume exactly this file too.
const cases = JSON.parse(
  readFileSync(
    new URL('../../player-core/src/jvmTest/resources/caption-scenarios.json', import.meta.url),
    'utf8',
  ),
)
type Input = Record<string, unknown>
const t = (en: string, de: string) => `${en}|${de}`

function values(input: Input) {
  const v = captionValues(input.size, input.color, input.bold, input.italic, input.edge, input.background)
  return {
    size: v.size,
    color: v.color,
    bold: v.bold,
    italic: v.italic,
    edge: v.edge,
    background: v.background,
  }
}

test('stored values are cleaned like on the PC and Android', () => {
  expect(values({})).toEqual(cases.defaults)
  for (const c of cases.values) {
    const actual = values(c.input) as Record<string, unknown>
    for (const [key, value] of Object.entries(c.expect)) expect(actual[key], JSON.stringify(c)).toEqual(value)
  }
  // Not representable in JSON.
  expect(values({ size: NaN, background: Infinity })).toEqual(cases.defaults)
  expect(values({ size: undefined, color: undefined })).toEqual(cases.defaults)
  expect(values({ size: {}, color: [], edge: {}, background: [] })).toEqual(cases.defaults)
})

test('css mapping and the browser preview', () => {
  for (const c of cases.css) {
    const i = c.input as Input
    const css = captionCss(i.size, i.color, i.bold, i.italic, i.edge, i.background, c.preview === true)
    expect(
      {
        size: css.size,
        color: css.color,
        weight: css.weight ?? null,
        fontStyle: css.fontStyle ?? null,
        shadow: css.shadow ?? null,
        background: css.background ?? null,
      },
      JSON.stringify(c),
    ).toEqual(c.expect)
  }
})

test('track kinds', () => {
  for (const c of cases.kinds)
    expect(captionKind(c.codec, c.burnedIn === true), JSON.stringify(c)).toBe(c.kind)
})

test('existing size and color choices from localStorage are kept', () => {
  // Earlier versions stored only these two fields.
  const old = { captionSize: 150, captionColor: '#ffcc00' }
  expect(captionStage(old)).toEqual({
    style: { '--player-caption-size': '150%', '--player-caption-color': '#ffcc00' },
    attributes: {},
  })
  expect(captionValuesOf({ captionSize: 75, captionColor: '#00FF00' })).toMatchObject({
    size: 75,
    color: '#00ff00',
  })
})

test('the player writes nothing for browser defaults, so its own cue box stays', () => {
  expect(captionStage({})).toEqual({
    style: { '--player-caption-size': '100%', '--player-caption-color': '#ffffff' },
    attributes: {},
  })
  expect(captionStage(captionReset)).toEqual(captionStage({}))
  expect(captionValuesOf(captionReset).isDefault).toBe(true)
})

test('chosen parts become attributes with their values', () => {
  const stage = captionStage({
    captionSize: 200,
    captionColor: '#ff0000',
    captionBold: true,
    captionItalic: true,
    captionEdge: 'shadow',
    captionBackground: 0,
  })
  expect(stage.attributes).toEqual({
    'data-caption-bold': 'true',
    'data-caption-italic': 'true',
    'data-caption-shadow': 'true',
    'data-caption-background': 'true',
  })
  expect(stage.style['--player-caption-background']).toBe('rgba(0, 0, 0, 0)')
  expect(stage.style['--player-caption-shadow']).toBe('0.06em 0.08em 0.12em rgba(0, 0, 0, 0.9)')
  expect(captionStage({ captionEdge: 'none' }).style['--player-caption-shadow']).toBe('none')
})

test('the settings preview fills in the browser look', () => {
  expect(captionPreviewStyle({})).toEqual({
    fontSize: '1.25rem',
    color: '#ffffff',
    fontWeight: 'normal',
    fontStyle: 'normal',
    textShadow: 'none',
    backgroundColor: 'rgba(0, 0, 0, 0.8)',
  })
  expect(captionPreviewStyle({ captionSize: 250, captionBackground: 25 }, 2)).toMatchObject({
    fontSize: '5rem',
    backgroundColor: 'rgba(0, 0, 0, 0.25)',
  })
  expect(captionPreviewStyle({ captionSize: 10 }).fontSize).toBe('0.625rem')
})

test('tracks that keep their own look are named', () => {
  expect(captionTrackNote('srt', false, t)).toBe('')
  expect(captionTrackNote('srt', true, t)).toBe('burned in|eingebrannt')
  expect(captionTrackNote('ass', false, t)).toBe('own style|eigener Stil')
  expect(captionTrackNote('pgssub', false, t)).toBe('image|Bild')
  expect(captionTrackNote(undefined, false, t)).toBe('')
})
