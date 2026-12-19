import { expect, test } from '@playwright/test'
import { readFileSync } from 'node:fs'
import tags from '../../i18n/languages.json' with { type: 'json' }
import arabic from '../../i18n/ar.json' with { type: 'json' }
import french from '../../i18n/fr.json' with { type: 'json' }

test.describe('first start', () => {
  test.use({ locale: 'de-AT' })
  test('selects the browser language before login and remembers the confirmed choice offline', async ({
    page,
    context,
  }) => {
    await page.goto('/')
    const picker = page.getByRole('combobox')
    await expect(picker).toHaveValue('de')
    await expect(page.locator('input[type=url]')).toHaveCount(0)
    await expect(picker.locator('option')).toHaveCount(tags.length)
    await picker.selectOption({ label: 'Français' })
    await expect(page.locator('html')).toHaveAttribute('lang', 'fr')
    await expect(page.getByRole('heading')).toHaveText(french['Choose your language'])
    expect(await page.evaluate(() => localStorage.getItem('chili.language'))).toBeNull()
    await page.getByRole('button', { name: french.Continue, exact: true }).click()
    await expect(page.getByLabel(french.Username)).toBeVisible()
    await page.evaluate(async () => {
      await navigator.serviceWorker.ready
    })
    await context.setOffline(true)
    await page.reload()
    await expect(page.getByLabel(french.Username)).toBeVisible()
    await expect(picker).toHaveValue('fr')
    await picker.selectOption('ar')
    await expect(page.locator('html')).toHaveAttribute('dir', 'rtl')
    await expect(page.getByLabel(arabic.Username)).toBeVisible()
    await page.reload()
    await expect(picker).toHaveValue('ar')
    await expect(page.getByLabel(arabic.Username)).toBeVisible()
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await picker.selectOption('de')
    await expect(page.getByLabel('Benutzername')).toBeVisible()
    await expect(page.locator('html')).toHaveAttribute('dir', 'ltr')
  })
})

test('old signed-out installations go straight to login', async ({ page }) => {
  await page.addInitScript(() => localStorage.setItem('chili.accounts', '[]'))
  await page.goto('/')
  await expect(page.getByLabel('Jellyfin Server')).toBeVisible()
})

test('a blocked language write does not lock a viewer out of setup', async ({ page }) => {
  await page.addInitScript(() => {
    const set = Storage.prototype.setItem
    Storage.prototype.setItem = function (key, value) {
      if (key === 'chili.language') throw new DOMException('full', 'QuotaExceededError')
      return set.call(this, key, value)
    }
  })
  await page.goto('/')
  await page.getByRole('button', { name: 'Continue', exact: true }).click()
  await expect(page.getByRole('alert')).toContainText('Could not save the language')
  await expect(page.getByLabel('Jellyfin Server')).toBeVisible()
})

// Exercise the actual per-language chunks and the saved value on a fresh page for every TV locale.
test('all interface languages survive a restart and still work offline', async ({ page, context }) => {
  test.setTimeout(120_000)
  await page.goto('/')
  await page.getByRole('button', { name: 'Continue', exact: true }).click()
  await page.evaluate(async () => {
    await navigator.serviceWorker.ready
  })
  await context.setOffline(true)
  for (const tag of tags) {
    await test.step(tag, async () => {
      const expected =
        tag === 'en'
          ? 'Username'
          : tag === 'de'
            ? 'Benutzername'
            : JSON.parse(readFileSync(`../i18n/${tag}.json`, 'utf8')).Username
      const picker = page.getByRole('combobox')
      await picker.selectOption(tag)
      await expect(page.locator('html')).toHaveAttribute('lang', tag)
      await page.reload()
      await expect(picker).toHaveValue(tag)
      await expect(page.locator('[name=name]')).toHaveAccessibleName(expected)
    })
  }
})
