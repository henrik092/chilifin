import { expect, test, vi } from 'vitest'
import type { Session } from './contracts'
import { nextUp } from './HomeActions'
import { nextUpSeriesKey } from './generated/player.mjs'

const series = '12345678-90ab-cdef-1234-567890abcdef'
const alias = series.replaceAll('-', '').toUpperCase()
const getItems = vi.fn()

vi.mock('@jellyfin/sdk/lib/utils/api/show-api', () => ({
  getShowApi: () => ({
    getNextUp: async () => ({ data: { Items: [{ SeriesId: alias }, { SeriesId: 'other' }] } }),
  }),
}))
vi.mock('@jellyfin/sdk/lib/utils/api/library-api', () => ({ getLibraryApi: () => ({ getItems }) }))
vi.mock('@jellyfin/sdk/lib/utils/api/display-preference-api', () => ({
  getDisplayPreferenceApi: () => ({
    getDisplayPreferences: async () => ({
      data: {
        CustomPrefs: {
          removeNextUp: JSON.stringify({
            value: { [series]: '2026-01-01T10:00:00.123400', [alias]: '2026-01-01T10:00' },
          }),
        },
      },
    }),
  }),
}))

test('only playback after the latest removal restores the series, even within a millisecond', async () => {
  expect(nextUpSeriesKey(alias)).toBe(series)
  const check = (fraction: string) => {
    const utc = new Date(2026, 0, 1, 10).toISOString().replace('.000Z', '.' + fraction + 'Z')
    getItems.mockResolvedValueOnce({ data: { Items: [{ UserData: { LastPlayedDate: utc } }] } })
    return nextUp({ userId: 'user' } as Session, {}, { signal: new AbortController().signal })
  }
  expect(await check('1234')).toEqual({ items: [{ SeriesId: 'other' }], count: 2 })
  expect((await check('123400001')).items).toHaveLength(2)
  expect(getItems).toHaveBeenCalledTimes(2)
})
