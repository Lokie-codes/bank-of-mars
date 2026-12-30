import { test, expect } from '@playwright/test';
import path from 'node:path';
import fs from 'node:fs';

const SHOTS_DIR = path.resolve('test-results/visual');

test.beforeAll(() => {
  fs.mkdirSync(SHOTS_DIR, { recursive: true });
});

async function loginAsAria(page: import('@playwright/test').Page) {
  await page.goto('/login');
  await page.getByLabel('Email address').fill('aria.vance@gale.mars');
  await page.getByLabel('Password').fill('MarsDemoPass!2026');
  await page.getByRole('button', { name: /Access Sovereign Vault/i }).click();
  await expect(page.getByRole('heading', { level: 1, name: /MRS/ })).toBeVisible({ timeout: 15_000 });
}

test.describe('Bank of Mars Live E2E (demo Docker stack)', () => {
  test('full customer journey: public status, login, overview, theme persistence, transfers, bonds, cards, accounts, mobile drawer', async ({
    page,
  }) => {
    const consoleErrors: string[] = [];
    const pageErrors: string[] = [];

    page.on('response', (res) => {
      if (res.status() >= 400) {
        consoleErrors.push(`HTTP ${res.status()} ${res.url()}`);
      }
    });
    page.on('console', (msg) => {
      if (msg.type() === 'error') {
        consoleErrors.push(msg.text());
      }
    });
    page.on('pageerror', (err) => pageErrors.push(err.message));

    // 1. Public Status page (unauthenticated)
    await page.setViewportSize({ width: 1280, height: 960 });
    await page.goto('/status');
    await expect(page.getByRole('heading', { name: /Deep-Space Link/i })).toBeVisible();
    await expect(page.getByText(/Public Verification Feed/i)).toBeVisible();
    await expect(page.getByText(/Upcoming Solar Conjunction Windows/i)).toBeVisible();
    await page.screenshot({ path: path.join(SHOTS_DIR, 'status-dark.png'), fullPage: true });

    // 2. Login via live /api/v1/auth/login + /auth/me
    await loginAsAria(page);
    await expect(page.getByText('Recent Sovereign Ledger')).toBeVisible();
    await expect(page.getByText('Light-Delay Queue')).toBeVisible();
    await page.screenshot({ path: path.join(SHOTS_DIR, 'overview-dark.png'), fullPage: true });

    // Verify no horizontal overflow on desktop
    const desktopOverflow = await page.evaluate(
      () => document.documentElement.scrollWidth > document.documentElement.clientWidth,
    );
    expect(desktopOverflow).toBe(false);

    // 3. Theme toggle to Regolith Parchment (Light) + reload persistence
    await page.getByRole('button', { name: /Switch to light theme/i }).click();
    await expect(page.locator('html')).not.toHaveClass(/dark/);
    await page.waitForTimeout(250); // let 100ms transition settle before screenshot
    await page.screenshot({ path: path.join(SHOTS_DIR, 'overview-light.png'), fullPage: true });
    await page.reload();
    await expect(page.locator('html')).not.toHaveClass(/dark/);
    await expect(page.getByRole('heading', { level: 1, name: /MRS/ })).toBeVisible({ timeout: 15_000 });
    // Switch back to dark for remaining dark screenshots
    await page.getByRole('button', { name: /Switch to dark theme/i }).click();
    await expect(page.locator('html')).toHaveClass(/dark/);
    await page.waitForTimeout(200);

    // 4. Transfers & FX (live quote from /api/v1/transfers/quote)
    await page.getByRole('link', { name: 'Earth–Mars FX' }).click();
    await expect(page.getByRole('heading', { name: 'Initiate Settlement' })).toBeVisible();
    await expect(page.getByText(/Spot Reference Rate/i)).toBeVisible();
    await page.waitForTimeout(900); // allow debounced quote to resolve
    const receiveVal = await page.getByLabel(/Recipient Receives/i).inputValue();
    expect(receiveVal).not.toBe('—');
    const transitOverflow = await page.evaluate(() => {
      const tbl = document.querySelector('table');
      return tbl ? tbl.parentElement!.scrollWidth > tbl.parentElement!.clientWidth : false;
    });
    expect(transitOverflow).toBe(false);
    await page.screenshot({ path: path.join(SHOTS_DIR, 'transfers-dark.png'), fullPage: true });

    // Switch to Mars -> Mars Instant tab
    await page.getByRole('tab', { name: /Mars → Mars/i }).click();
    await expect(page.getByText(/INSTANT ACID/i)).toBeVisible();

    // 5. Accounts & Ledger
    await page.getByRole('link', { name: /Accounts & Funding/i }).click();
    await expect(page.getByRole('heading', { name: 'Sovereign Accounts' })).toBeVisible();
    await expect(page.getByRole('heading', { name: /Earth Funding Instruments/i })).toBeVisible();
    await page.screenshot({ path: path.join(SHOTS_DIR, 'accounts-dark.png'), fullPage: true });

    // 6. Colony Bonds (Simulated Preview)
    await page.getByRole('link', { name: /Colony Bonds/i }).click();
    await expect(page.getByText(/Simulated Preview/i)).toBeVisible();
    await expect(page.getByText('64,500.00 MRS')).toBeVisible();
    await page.waitForTimeout(200);
    await page.screenshot({ path: path.join(SHOTS_DIR, 'bonds-dark.png'), fullPage: true });

    // Subscribe to a tranche and verify recalculation
    await page.getByRole('button', { name: 'Subscribe Tranche' }).first().click();
    await page.getByLabel(/Subscription principal/i).fill('5500.00');
    await page.getByRole('button', { name: 'Confirm Subscription' }).click();
    await expect(page.getByText('70,000.00 MRS')).toBeVisible();

    // 7. Cards & Credit (Simulated Preview)
    await page.getByRole('link', { name: /Cards & Credit/i }).click();
    await expect(page.getByText(/Deferred to Phase 2/i)).toBeVisible();
    await page.screenshot({ path: path.join(SHOTS_DIR, 'cards-dark.png'), fullPage: true });
    await page.getByRole('button', { name: 'Reveal Credentials' }).click();
    await expect(page.getByText('4999 0000 0000 4829')).toBeVisible();

    // 8. Mobile responsiveness (390x844) + slide-over navigation drawer
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto('/');
    await expect(page.getByRole('heading', { level: 1, name: /MRS/ })).toBeVisible({ timeout: 15_000 });
    await page.screenshot({ path: path.join(SHOTS_DIR, 'overview-mobile.png'), fullPage: true });
    await page.getByRole('button', { name: 'Open navigation menu' }).click();
    await expect(page.getByRole('dialog')).toBeVisible();
    await page.getByRole('dialog').getByRole('link', { name: 'Earth–Mars FX' }).click();
    await expect(page.getByRole('heading', { name: 'Initiate Settlement' })).toBeVisible();

    // 9. Zero runtime console errors or uncaught page errors
    expect(pageErrors).toEqual([]);
    expect(consoleErrors).toEqual([]);
  });
});
