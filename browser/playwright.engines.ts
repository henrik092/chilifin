import { defineConfig } from '@playwright/test'

// Use real HTTP and shut both listeners down. Routing and offline emulation differ by engine.
export default defineConfig({
  testDir: 'tests',
  testMatch: '**/*.engine.ts',
  workers: 1,
  timeout: 45000,
  use: { locale: 'en-US', actionTimeout: 8000 },
  projects: [
    { name: 'Firefox', use: { browserName: 'firefox' } },
    { name: 'WebKit', use: { browserName: 'webkit' } },
  ],
})
