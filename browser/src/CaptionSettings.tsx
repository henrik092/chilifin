import type { Context } from './contracts'
import { captionBackgrounds, captionEdges, captionSizes } from './generated/player.mjs'
import { captionPreviewStyle, captionReset, captionValuesOf } from './captionStyle'

/** Subtitle look on this device (localStorage, never the account), with a live preview. */
export function CaptionSettings({ ctx }: { ctx: Context }) {
  const { t, settings: s, update } = ctx
  const v = captionValuesOf(s)
  // A stored value outside the offered choices stays visible instead of showing an empty select.
  const sizes = withCurrent(captionSizes(), v.size)
  const backgrounds = withCurrent(captionBackgrounds(), v.background)
  const edgeNames: Record<string, string> = {
    auto: t('Browser default', 'Browser-Standard'),
    none: t('None', 'Keiner'),
    outline: t('Outline', 'Kontur'),
    shadow: t('Drop shadow', 'Schlagschatten'),
  }
  return (
    <>
      <h3>{t('Subtitle appearance', 'Untertiteldarstellung')}</h3>
      <div
        aria-hidden="true"
        style={{
          display: 'grid',
          placeItems: 'end center',
          minBlockSize: '120px',
          padding: '16px',
          borderRadius: '12px',
          background: 'linear-gradient(135deg, #6b7f99, #2e3a46 55%, #b7a58a)',
          textAlign: 'center',
        }}
      >
        <span style={{ padding: '0 0.3em', lineHeight: 1.35, ...captionPreviewStyle(s) }}>
          {t('This is how subtitles look', 'So sehen Untertitel aus')}
        </span>
      </div>
      <label className="setting">
        {t('Text size', 'Textgröße')}
        <select value={String(v.size)} onChange={(e) => update({ captionSize: Number(e.target.value) })}>
          {sizes.map((n) => (
            <option key={n} value={n}>
              {n}%
            </option>
          ))}
        </select>
      </label>
      <label className="setting">
        {t('Text color', 'Textfarbe')}
        <input type="color" value={v.color} onChange={(e) => update({ captionColor: e.target.value })} />
      </label>
      <label className="setting">
        {t('Bold', 'Fett')}
        <input type="checkbox" checked={v.bold} onChange={(e) => update({ captionBold: e.target.checked })} />
      </label>
      <label className="setting">
        {t('Italic', 'Kursiv')}
        <input
          type="checkbox"
          checked={v.italic}
          onChange={(e) => update({ captionItalic: e.target.checked })}
        />
      </label>
      <label className="setting">
        {t('Edge', 'Rand')}
        <select value={v.edge} onChange={(e) => update({ captionEdge: e.target.value })}>
          {captionEdges().map((edge) => (
            <option key={edge} value={edge}>
              {edgeNames[edge] ?? edge}
            </option>
          ))}
        </select>
      </label>
      <label className="setting">
        {t('Background', 'Hintergrund')}
        <select
          value={String(v.background)}
          onChange={(e) => update({ captionBackground: Number(e.target.value) })}
        >
          {backgrounds.map((n) => (
            <option key={n} value={n}>
              {n < 0 ? t('Browser default', 'Browser-Standard') : `${n}%`}
            </option>
          ))}
        </select>
      </label>
      <small>
        {t(
          'Applies to text subtitles such as SRT and WebVTT. The server burns ASS/SSA and image subtitles (PGS, VobSub) into the video; they keep their own look.',
          'Gilt für Text-Untertitel wie SRT und WebVTT. ASS/SSA- und Bild-Untertitel (PGS, VobSub) brennt der Server ins Video ein; sie behalten ihr eigenes Aussehen.',
        )}
      </small>
      {!v.isDefault && (
        <button type="button" onClick={() => update(captionReset)}>
          {t('Reset subtitle appearance', 'Untertiteldarstellung zurücksetzen')}
        </button>
      )}
    </>
  )
}

function withCurrent(choices: number[], current: number): number[] {
  return choices.includes(current) ? choices : [...choices, current].sort((a, b) => a - b)
}
