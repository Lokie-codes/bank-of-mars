import { defineConfig } from '@playwright/test';

const apiTarget = process.env.VITE_API_TARGET || 'http://127.0.0.1:18080';

export default defineConfig({
  testDir: './e2e',
  fullyParallel: false,
  workers: 1,
  retries: 0,
  reporter: 'list',
  use: {
    baseURL: 'http://127.0.0.1:4173',
    channel: 'chrome',
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  webServer: {
    command: `npm run preview -- --host 127.0.0.1 --port 4173`,
    url: 'http://127.0.0.1:4173/login',
    reuseExistingServer: !process.env.CI,
    env: {
      ...process.env,
      VITE_API_TARGET: apiTarget,
    },
    timeout: 30_000,
  },
});
