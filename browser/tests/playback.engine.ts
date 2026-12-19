import { test, expect } from '@playwright/test'
import { engineServers } from './engineServers'

test('cross-origin reports and offline restart with both servers stopped', async ({ page }) => {
  const { api, web, reports } = await engineServers({ offline: true })
  try {
    await page.goto(web.url)
    await page.getByRole('button', { name: 'Continue', exact: true }).click()
    await page.getByLabel('Jellyfin Server').fill(api.url)
    await page.locator('[name=name]').fill('Alex')
    await page.locator('form button.primary').click()
    await page.locator('.feature .primary').click()
    const playing = () =>
      page.waitForFunction(() => {
        const v = document.querySelector('video')
        return v && v.currentTime > 7.5 && v.videoWidth > 0 && !v.paused
      })
    await playing()
    const surface = page.locator('.player-touch')
    const video = page.locator('video')
    const fullscreen = () =>
      page.evaluate(() => document.fullscreenElement?.classList.contains('player') ?? false)
    const events = await video.evaluateHandle((v) => {
      const changes: string[] = []
      v.addEventListener('play', () => changes.push('play'))
      v.addEventListener('pause', () => changes.push('pause'))
      return changes
    })
    for (const paused of [true, false]) {
      await surface.click()
      await expect(video).toHaveJSProperty('paused', paused)
      for (const target of [true, false]) {
        await surface.dblclick()
        await expect.poll(fullscreen).toBe(target)
        // Wait beyond the single-click window to also catch delayed play/pause events.
        await page.waitForTimeout(600)
        await expect(video).toHaveJSProperty('paused', paused)
        expect(await events.jsonValue()).toEqual(paused ? ['pause'] : ['pause', 'play'])
      }
    }
    await playing()
    await page.keyboard.press('Escape')
    await expect.poll(() => reports.at(-1)).toBe('/Sessions/Playing/Stopped')
    expect(reports).toContain('/Sessions/Playing/Progress')
    expect(reports[0]).toBe('/Sessions/Playing')
    await page.evaluate(async () => {
      await navigator.serviceWorker.ready
    })
    await page.getByRole('button', { name: 'Details', exact: true }).click()
    await page.getByRole('button', { name: 'Download', exact: true }).click()
    await page.getByRole('button', { name: 'Original', exact: true }).click()
    await expect(page.getByRole('status')).toHaveText('Saved offline')
    web.stop()
    api.stop()
    await page.reload()
    await page.locator('.rail').getByText('Downloads', { exact: true }).click()
    await page.locator('main .primary').click()
    await playing()
    await page.keyboard.press('Escape')
    page.on('dialog', (dialog) => dialog.accept())
    await page.getByRole('button', { name: 'Remove download' }).click()
    await expect(page.getByText('Choose Download on a movie or episode page.')).toBeVisible()
  } finally {
    web.stop()
    api.stop()
  }
})
