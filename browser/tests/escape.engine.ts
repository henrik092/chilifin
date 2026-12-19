import { test, expect } from '@playwright/test'
import { engineServers } from './engineServers'

// Chromium under Playwright hands Escape to the page even in fullscreen (app.spec.ts checks that
// order). Real browsers end DOM fullscreen themselves and keep the key from the page. Whatever the
// engine does, one Escape must take away exactly one layer: menu, fullscreen or player.
test('each Escape in fullscreen with an open menu removes exactly one layer', async ({
  page,
  browserName,
}) => {
  const { api, web } = await engineServers({ offline: false })
  try {
    await page.goto(web.url)
    await page.getByRole('button', { name: 'Continue', exact: true }).click()
    await page.getByLabel('Jellyfin Server').fill(api.url)
    await page.locator('[name=name]').fill('Alex')
    await page.locator('form button.primary').click()
    await page.locator('.feature .primary').click()
    const media = page.locator('video')
    await expect.poll(() => media.evaluate((v: HTMLVideoElement) => v.currentTime)).toBeGreaterThan(7.2)
    await page.keyboard.press('f')
    const full = () => page.evaluate(() => !!document.fullscreenElement)
    const entered = await expect
      .poll(full)
      .toBe(true)
      .then(
        () => true,
        () => false,
      )
    test.skip(!entered, `${browserName} offers no DOM fullscreen here`)
    const options = page.getByRole('button', { name: 'Playback options', exact: true })
    await options.click()
    await expect(options).toHaveAttribute('aria-expanded', 'true')
    const layers = async () =>
      ((await options.count()) && (await options.getAttribute('aria-expanded')) === 'true' ? 1 : 0) +
      ((await full()) ? 1 : 0) +
      (await media.count())
    expect(await layers()).toBe(3)
    const order: string[] = []
    for (const left of [2, 1, 0]) {
      const menu = (await options.getAttribute('aria-expanded')) === 'true'
      const fullscreen = await full()
      await page.keyboard.press('Escape')
      await expect.poll(layers).toBe(left)
      // Give a late key or fullscreen event the chance to take a second layer.
      await page.waitForTimeout(500)
      expect(await layers()).toBe(left)
      if (left > 0) {
        if (menu && (await options.getAttribute('aria-expanded')) === 'false') order.push('menu')
        else if (fullscreen && !(await full())) order.push('fullscreen')
      } else order.push('player')
    }
    if (browserName === 'firefox') expect(order).toEqual(['fullscreen', 'menu', 'player'])
    else expect(order.at(-1)).toBe('player')
  } finally {
    web.stop()
    api.stop()
  }
})
