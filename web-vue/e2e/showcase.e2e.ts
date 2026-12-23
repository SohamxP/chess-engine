import { expect, test } from '@playwright/test';
import { mkdirSync } from 'node:fs';
import { resolve } from 'node:path';

const SCREENSHOT_DIR = resolve(process.env.PLY_SCREENSHOT_DIR ?? '../docs/screenshots/frappe-ui');
mkdirSync(SCREENSHOT_DIR, { recursive: true });

test.describe('PlySense Vue 3 + Frappe UI showcase', () => {
  test('landing page renders cleanly at desktop, tablet, and mobile with dark theme', async ({ page }) => {
    const errors: string[] = [];
    page.on('pageerror', (err) => errors.push(err.message));

    await page.setViewportSize({ width: 1440, height: 900 });
    await page.goto('/');
    await expect(page.getByRole('heading', { name: /Play chess/i })).toBeVisible();
    await expect(page.getByRole('button', { name: 'New game' })).toBeVisible();
    await expect(page.locator('[data-square]')).toHaveCount(64);

    const overflow1440 = await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth + 1);
    expect(overflow1440).toBe(false);
    await page.screenshot({ path: resolve(SCREENSHOT_DIR, 'landing-desktop-light.png'), fullPage: false });

    // Toggle dark theme
    await page.getByRole('button', { name: /Switch to dark theme/i }).click();
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await page.waitForTimeout(300);
    await page.screenshot({ path: resolve(SCREENSHOT_DIR, 'landing-desktop-dark.png'), fullPage: false });
    await page.getByRole('button', { name: /Switch to light theme/i }).click();

    // Tablet 768
    await page.setViewportSize({ width: 768, height: 1024 });
    const overflow768 = await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth + 1);
    expect(overflow768).toBe(false);

    // Mobile 375
    await page.setViewportSize({ width: 375, height: 812 });
    const overflow375 = await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth + 1);
    expect(overflow375).toBe(false);
    await page.screenshot({ path: resolve(SCREENSHOT_DIR, 'landing-mobile.png'), fullPage: false });

    expect(errors).toEqual([]);
  });

  test('gameplay against authoritative Java engine works end-to-end', async ({ page }) => {
    const errors: string[] = [];
    page.on('pageerror', (err) => errors.push(err.message));

    await page.setViewportSize({ width: 1440, height: 900 });
    await page.goto('/play');
    await expect(page.getByText('PlySense Java Engine').first()).toBeVisible();
    await expect(page.getByRole('button', { name: /^e2 white p/i })).toBeEnabled();

    // Play 1. e4 by clicking e2 -> e4
    await page.getByRole('button', { name: /^e2 white p/i }).click();
    await page.getByRole('button', { name: /^e4 empty, legal destination/i }).click();

    // Wait for Java engine response (move 2 appears in history)
    await expect(page.getByText('Live · Move 2')).toBeVisible({ timeout: 25_000 });
    await page.getByText('Engine search details').click();
    await expect(page.getByText('Nodes (d')).toBeVisible();
    await page.waitForTimeout(350);
    await page.screenshot({ path: resolve(SCREENSHOT_DIR, 'play-desktop.png'), fullPage: false });

    // Flip board & step back/forward in history
    await page.getByRole('button', { name: 'Previous move' }).click();
    await expect(page.getByText('Viewing 1 / 2')).toBeVisible();
    await page.getByRole('button', { name: 'Latest position' }).click();
    await expect(page.getByText('Live · Move 2')).toBeVisible();

    // Undo turn
    await page.getByRole('button', { name: 'Undo' }).click();
    await expect(page.getByText('Live · Move 0')).toBeVisible();

    expect(errors).toEqual([]);
  });

  test('PGN import, library persistence, and Stockfish review worker route load', async ({ page }) => {
    const errors: string[] = [];
    page.on('pageerror', (err) => errors.push(err.message));

    await page.setViewportSize({ width: 1440, height: 900 });
    await page.goto('/games');
    await expect(page.getByRole('heading', { name: 'My Games' })).toBeVisible();

    const pgn = '[Event "Test"]\n[White "Alice"]\n[Black "Bob"]\n[Result "1-0"]\n\n1. e4 e5 2. Qh5 Nc6 3. Bc4 Nf6 4. Qxf7# 1-0';
    await page.locator('summary').filter({ hasText: 'Import PGN' }).click();
    await page.locator('textarea').fill(pgn);
    await page.getByRole('button', { name: /Preview PGN/i }).click();
    await expect(page.getByText(/Alice vs. Bob/i).first()).toBeVisible();
    await page.getByRole('button', { name: /Import 1 selected game/i }).click();
    await expect(page.getByText(/Imported 1 game/i)).toBeVisible();

    // Open review
    await page.getByRole('button', { name: /^Review$/i }).first().click();
    await expect(page.getByRole('heading', { name: 'Game Review' })).toBeVisible();
    await expect(page.getByText(/Stockfish 19 Lite/i).first()).toBeVisible();
    await page.screenshot({ path: resolve(SCREENSHOT_DIR, 'review-desktop.png'), fullPage: false });

    // Confirm Stockfish WASM worker loads and analyzes short 7-ply mate
    await page.getByRole('button', { name: /Analyze game/i }).click();
    await expect(page.getByText(/Evaluation over time/i)).toBeVisible({ timeout: 30_000 });

    // Visit Practice & Patterns
    await page.goto('/practice');
    await expect(page.getByRole('heading', { name: 'Practice', exact: true })).toBeVisible();
    await page.goto('/patterns');
    await expect(page.getByRole('heading', { name: 'Mistake Patterns', exact: true })).toBeVisible();

    expect(errors).toEqual([]);
  });

  test('engineering lab deep links render without errors or overflow', async ({ page }) => {
    const errors: string[] = [];
    page.on('pageerror', (err) => errors.push(err.message));

    await page.setViewportSize({ width: 1440, height: 900 });
    for (const [path, file] of [
      ['/lab', 'lab-hub-desktop.png'],
      ['/lab/search', 'lab-search-desktop.png'],
      ['/lab/bitboards', 'lab-bitboards-desktop.png'],
      ['/lab/jvm', 'lab-jvm-desktop.png'],
      ['/lab/strength', 'lab-strength-desktop.png'],
      ['/lab/architecture', 'lab-architecture-desktop.png'],
    ] as const) {
      await page.goto(path);
      await page.waitForLoadState('networkidle');
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth + 1);
      expect(overflow, `horizontal overflow on ${path}`).toBe(false);
      await page.screenshot({ path: resolve(SCREENSHOT_DIR, file), fullPage: false });
    }

    // Mobile check on architecture & bitboards
    await page.setViewportSize({ width: 375, height: 812 });
    await page.goto('/lab/bitboards');
    const mobOverflow = await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth + 1);
    expect(mobOverflow).toBe(false);

    expect(errors).toEqual([]);
  });
});
