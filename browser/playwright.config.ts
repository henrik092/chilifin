import { defineConfig } from '@playwright/test'
export default defineConfig({
  testDir: 'tests',
  workers: 1,
  timeout: 45000,
  expect: { timeout: 8000 },
  webServer: {
    command: 'npm run start -- --host 127.0.0.1 --port 4397 --strictPort --bypass-lock',
    url: 'http://127.0.0.1:4397',
  },
  use: {
    actionTimeout: 8000,
    baseURL: 'http://127.0.0.1:4397',
    locale: 'en-US',
    launchOptions: { args: ['--mute-audio'] },
  },
  projects: [
    { name: 'desktop', use: { viewport: { width: 1440, height: 900 } } },
    { name: 'touch', use: { viewport: { width: 390, height: 844 }, hasTouch: true, isMobile: true } },
  ],
})
