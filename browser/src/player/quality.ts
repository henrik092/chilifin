import type {
  MediaSourceInfo,
  MediaStream,
  ProfileCondition,
} from '@jellyfin/sdk/lib/generated-client/models'
import type { Context, Settings } from '../contracts'
import {
  fitsResolution,
  qualityLimitsExceeded,
  resolutionChoices,
  resolutionLimit,
  resolutionLimitName,
} from '../generated/player.mjs'

// Device-local quality limits (bitrate and maximum resolution). The rules are player-core's
// QualityLimits, shared with Android and the PC: only the picture height counts, unknown sizes
// fit, and the original file is played only when it fits both limits.

/** The maximum picture height stored on this device as a valid choice; 0 = no limit. */
export function maxHeightOf(settings: Pick<Settings, 'maxResolution'>): number {
  return resolutionLimit(settings.maxResolution ?? null)
}

export function videoStream(source?: MediaSourceInfo | null): MediaStream | undefined {
  return source?.MediaStreams?.find((stream) => stream.Type === 'Video')
}

/** Whether the source picture may be played unscaled under [maxHeight]. */
export function withinResolution(source: MediaSourceInfo, maxHeight = 0): boolean {
  return fitsResolution(videoStream(source)?.Height ?? null, maxHeight)
}

/** Which limits keep the original file from being played: 'bitrate', 'resolution'. */
export function exceededLimits(
  source: MediaSourceInfo | undefined,
  bitrate: number,
  maxHeight = 0,
): string[] {
  if (!source) return []
  return qualityLimitsExceeded(
    source.Bitrate ?? null,
    videoStream(source)?.Height ?? null,
    bitrate,
    maxHeight,
  )
}

/**
 * Device profile conditions for the height limit, as Android adds them: the server checks them
 * for direct play and scales a transcode down to them. Empty without a limit.
 */
export function resolutionConditions(maxHeight = 0): ProfileCondition[] {
  const limit = resolutionLimit(maxHeight)
  return limit > 0
    ? [{ Condition: 'LessThanEqual', Property: 'Height', Value: String(limit), IsRequired: false }]
    : []
}

/** Choices of the maximum resolution for a select: "no limit" first, then ascending. */
export function resolutionOptions(t: Context['t']): Record<string, string> {
  return Object.fromEntries(resolutionChoices().map((limit) => [String(limit), resolutionLabel(limit, t)]))
}

export function resolutionLabel(maxHeight: number, t: Context['t']): string {
  return resolutionLimitName(maxHeight) ?? t('No limit', 'Keine Grenze')
}

/** "12.3 Mbit/s", "850 kbit/s" (same rounding as the PC's media info). */
export function bitrateText(bitsPerSecond: number, language: string): string {
  const format = (value: number, digits: number) =>
    new Intl.NumberFormat(language, { maximumFractionDigits: digits }).format(value)
  return bitsPerSecond >= 1_000_000
    ? `${format(bitsPerSecond / 1_000_000, 1)} Mbit/s`
    : `${format(Math.round(bitsPerSecond / 1000), 0)} kbit/s`
}

/** The chosen limits in one line: "Automatic · max. 1080p", "8 Mbit/s". */
export function qualitySummary(
  bitrate: number,
  maxHeight: number,
  t: Context['t'],
  language: string,
): string {
  const rate = bitrate > 0 ? bitrateText(bitrate, language) : t('Automatic', 'Automatisch')
  const height = resolutionLimitName(maxHeight)
  return height ? `${rate} · ${t('max.', 'max.')} ${height}` : rate
}
