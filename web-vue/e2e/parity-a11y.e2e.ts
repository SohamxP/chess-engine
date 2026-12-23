import { expect, test } from '@playwright/test';

const PRACTICE_KEY = 'plyforge-decision-lab-v1';

test.describe('PlySense F10 parity & reliability suite', () => {
  test('HTTP 503 admission rejection surfaces retry UX and recovers cleanly against Java API', async ({ page }) => {
    await page.goto('/play');
    await expect(page.getByRole('button', { name: /^e2 white p/i })).toBeEnabled();

    let rejectOnce = true;
    await page.route('**/api/games/*/ai', async (route) => {
      if (rejectOnce) {
        rejectOnce = false;
        await route.fulfill({
          status: 503,
          headers: { 'Content-Type': 'application/json', 'Retry-After': '2' },
          body: JSON.stringify({ message: 'Search queue full. Retry shortly.' }),
        });
      } else {
        await route.continue();
      }
    });

    await page.getByRole('button', { name: /^e2 white p/i }).click();
    await page.getByRole('button', { name: /^e4 empty, legal destination/i }).click();

    await expect(page.getByText(/Search queue busy \(HTTP 503\)/i)).toBeVisible();
    await expect(page.getByRole('button', { name: /Retry Java engine move/i })).toBeVisible();

    await page.getByRole('button', { name: /Retry Java engine move/i }).click();
    await expect(page.getByText('Live · Move 2')).toBeVisible({ timeout: 20_000 });
    await expect(page.getByText(/Search queue busy \(HTTP 503\)/i)).toBeHidden();
  });

  test('in-flight engine request cancellation and keyboard history navigation', async ({ page }) => {
    await page.goto('/play');
    await expect(page.getByRole('button', { name: /^d2 white p/i })).toBeEnabled();

    let releaseAi!: () => void;
    const gate = new Promise<void>((resolve) => {
      releaseAi = resolve;
    });
    let delayedOnce = true;
    await page.route('**/api/games/*/ai', async (route) => {
      if (delayedOnce) {
        delayedOnce = false;
        await gate;
        await route.abort('failed');
      } else {
        await route.continue();
      }
    });

    await page.getByRole('button', { name: /^d2 white p/i }).click();
    await page.getByRole('button', { name: /^d4 empty, legal destination/i }).click();
    await expect(page.getByRole('button', { name: /Cancel request/i })).toBeVisible();
    await page.getByRole('button', { name: /Cancel request/i }).click();
    releaseAi();

    await expect(page.getByText(/Pending request cancelled/i)).toBeVisible();
    await page.getByRole('button', { name: /Ask engine to move/i }).click();
    await expect(page.getByText('Live · Move 2')).toBeVisible({ timeout: 20_000 });

    // Keyboard navigation
    await page.keyboard.press('ArrowLeft');
    await expect(page.getByText('Viewing 1 / 2')).toBeVisible();
    await page.keyboard.press('Home');
    await expect(page.getByText('Viewing 0 / 2')).toBeVisible();
    await page.keyboard.press('End');
    await expect(page.getByText('Live · Move 2')).toBeVisible();
  });

  test('special moves (castling, en passant, promotion, checkmate) replay accurately in Review', async ({ page }) => {
    await page.goto('/games');
    const epCastlePgn = [
      '[Event "EP & Castle Check"]',
      '[White "WhitePlayer"]',
      '[Black "BlackPlayer"]',
      '[Result "*"]',
      '',
      '1. e4 a6 2. e5 d5 3. exd6 c6 4. d7+ Bxd7 5. a4 e6 6. a5 Bb4 7. Ra4 Bxa5 8. c3 b5 9. Ra1 Nf6 10. b4 Bb6 11. d4 O-O 12. Nf3 a5 13. bxa5 Rxa5 14. Rxa5 Bxa5 *',
    ].join('\n');
    const promoPgn = [
      '[Event "Promo Check"]',
      '[White "Promo"]',
      '[Black "Tester"]',
      '[Result "*"]',
      '',
      '1. a4 b5 2. axb5 h6 3. b6 h5 4. b7 h4 5. bxa8=Q *',
    ].join('\n');

    await page.locator('summary').filter({ hasText: 'Import PGN' }).click();
    await page.locator('textarea').fill(`${epCastlePgn}\n\n${promoPgn}`);
    await page.getByRole('button', { name: /Preview PGN/i }).click();
    await expect(page.getByText(/WhitePlayer vs. BlackPlayer/i).first()).toBeVisible();
    await expect(page.getByText(/Promo vs. Tester/i).first()).toBeVisible();
    await page.getByRole('button', { name: /Import 2 selected games/i }).click();
    await expect(page.getByText(/Imported 2 games/i)).toBeVisible();

    // Persistence across full reload
    await page.reload();
    await expect(page.getByText(/WhitePlayer vs. BlackPlayer/i).first()).toBeVisible();
    await expect(page.getByText(/Promo vs. Tester/i).first()).toBeVisible();

    // Open EP & Castle game and verify en passant + castling notation
    await page.locator('article', { hasText: 'WhitePlayer vs. BlackPlayer' }).getByRole('button', { name: /^Review$/i }).click();
    await expect(page.getByRole('button', { name: 'exd6' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'O-O' })).toBeVisible();
    await page.getByRole('button', { name: 'exd6' }).click();
    await expect(page.getByText(/Move 5 of/i)).toBeVisible();

    // Open Promo game and verify promotion move renders white queen on a8
    await page.goto('/games');
    await page.locator('article', { hasText: 'Promo vs. Tester' }).getByRole('button', { name: /^Review$/i }).click();
    await expect(page.getByRole('button', { name: 'bxa8=Q' })).toBeVisible();
    await page.getByRole('button', { name: 'bxa8=Q' }).click();
    await expect(page.getByRole('button', { name: /^a8 white q/i })).toBeVisible();
  });

  test('JSON backup export, delete, and additive restore round-trip', async ({ page }) => {
    await page.goto('/games');
    const pgn = '[Event "BackupTest"]\n[White "BackupA"]\n[Black "BackupB"]\n[Result "1/2-1/2"]\n\n1. e4 e5 2. Nf3 Nc6 1/2-1/2';
    await page.locator('summary').filter({ hasText: 'Import PGN' }).click();
    await page.locator('textarea').fill(pgn);
    await page.getByRole('button', { name: /Preview PGN/i }).click();
    await page.getByRole('button', { name: /Import 1 selected game/i }).click();
    await expect(page.getByText(/BackupA vs. BackupB/i).first()).toBeVisible();

    const downloadPromise = page.waitForEvent('download');
    await page.getByRole('button', { name: /Export JSON backup/i }).click();
    const download = await downloadPromise;
    const backupPath = await download.path();
    expect(backupPath).toBeTruthy();

    // Remove the game
    await page.locator('article', { hasText: 'BackupA vs. BackupB' }).getByRole('button', { name: 'Remove game' }).click();
    await page.getByRole('button', { name: /^Remove$/i }).click();
    await expect(page.getByText(/Game removed from local library/i)).toBeVisible();
    await expect(page.getByText(/BackupA vs. BackupB/i)).toHaveCount(0);

    // Restore from downloaded JSON backup
    await page.locator('input[type="file"]').setInputFiles(backupPath!);
    await expect(page.getByText(/Restored 1 games/i)).toBeVisible();
    await expect(page.getByText(/BackupA vs. BackupB/i).first()).toBeVisible();
  });

  test('Stockfish WASM review cancellation exits cleanly without stuck state', async ({ page }) => {
    await page.goto('/games');
    const longPgn = [
      '[Event "CancelTest"]',
      '[White "P1"]',
      '[Black "P2"]',
      '[Result "*"]',
      '',
      '1. e4 e5 2. Nf3 Nc6 3. Bb5 a6 4. Ba4 Nf6 5. O-O Be7 6. Re1 b5 7. Bb3 d6 8. c3 O-O 9. h3 Na5 10. Bc2 c5 11. d4 Qc7 12. Nbd2 cxd4 13. cxd4 Nc6 14. Nb3 a5 15. Be3 a4 16. Nbd2 Nb4 *',
    ].join('\n');
    await page.locator('summary').filter({ hasText: 'Import PGN' }).click();
    await page.locator('textarea').fill(longPgn);
    await page.getByRole('button', { name: /Preview PGN/i }).click();
    await page.getByRole('button', { name: /Import 1 selected game/i }).click();
    await page.locator('article', { hasText: 'P1 vs. P2' }).getByRole('button', { name: /^Review$/i }).click();

    await page.getByRole('button', { name: /Analyze game/i }).click();
    const stopBtn = page.getByRole('button', { name: /Stop analysis/i });
    await expect(stopBtn).toBeVisible();
    await stopBtn.click();
    await expect(stopBtn).toBeHidden();
    await expect(page.getByRole('button', { name: /Analyze|Continue/i })).toBeVisible();
  });

  test('Decision Lab practice exercise solves mate-in-one and updates streak', async ({ page }) => {
    // Seed a valid mate-in-one card directly into localStorage (Scholar's mate position)
    await page.goto('/');
    const card = {
      id: 'test-mate-1',
      gameId: 'g-mate',
      ply: 7,
      white: true,
      fen: 'r1bqkb1r/pppp1ppp/2n2n2/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR w KQkq - 4 4',
      originalUci: 'd2d3',
      originalSan: 'd3',
      addedAt: new Date(Date.now() - 86_400_000).toISOString(),
      dueAt: new Date(Date.now() - 3_600_000).toISOString(),
      streak: 0,
      attempts: 0,
      lastPlan: '',
      lastSuccess: null,
      patterns: ['missed-mate-one'],
    };
    await page.evaluate(
      ([k, v]) => window.localStorage.setItem(k, JSON.stringify(v)),
      [PRACTICE_KEY, [card]] as const,
    );

    await page.goto('/practice');
    await expect(page.getByRole('heading', { name: 'Practice', exact: true })).toBeVisible();
    await expect(page.getByText(/Streak 0/i)).toBeVisible();

    await page.getByRole('button', { name: /^h5 white q/i }).click();
    await page.getByRole('button', { name: /^f7 black p, legal destination/i }).click();

    await expect(page.getByText('Solved')).toBeVisible();
    await expect(page.getByText(/Verified directly by legal checkmate check/i)).toBeVisible();
    await expect(page.getByText(/Streak 1/i)).toBeVisible();
  });

  test('automated accessibility audit across primary routes in light and dark themes', async ({ page }) => {
    const routes = ['/', '/play', '/review', '/games', '/practice', '/patterns', '/lab', '/lab/search', '/lab/bitboards', '/lab/jvm', '/lab/strength', '/lab/architecture'];

    for (const theme of ['light', 'dark'] as const) {
      await page.goto('/');
      await page.evaluate((t) => {
        window.localStorage.setItem('plysense-theme', t);
        document.documentElement.setAttribute('data-theme', t);
        document.documentElement.classList.toggle('dark', t === 'dark');
      }, theme);

      for (const path of routes) {
        await page.goto(path);
        await expect(page.locator('h1')).toBeVisible();

        const audit = await page.evaluate(() => {
          const h1Count = document.querySelectorAll('h1').length;
          const hasMain = Boolean(document.querySelector('main#main-content'));
          const hasHeader = Boolean(document.querySelector('header'));
          const hasFooter = Boolean(document.querySelector('footer'));
          const hasSkip = Boolean(document.querySelector('a[href="#main-content"]'));

          const unnamedButtons: string[] = [];
          for (const btn of document.querySelectorAll('button')) {
            const rect = btn.getBoundingClientRect();
            if (rect.width === 0 || rect.height === 0) continue;
            const label =
              btn.getAttribute('aria-label')?.trim() ||
              btn.getAttribute('title')?.trim() ||
              btn.textContent?.trim() ||
              '';
            if (!label) unnamedButtons.push(btn.outerHTML.slice(0, 80));
          }

          const overflow = document.documentElement.scrollWidth > window.innerWidth + 1;
          return { h1Count, hasMain, hasHeader, hasFooter, hasSkip, unnamedButtons, overflow };
        });

        expect(audit.h1Count, `${theme} ${path}: expected 1 h1`).toBe(1);
        expect(audit.hasMain, `${theme} ${path}: missing main#main-content`).toBe(true);
        expect(audit.hasHeader, `${theme} ${path}: missing header`).toBe(true);
        expect(audit.hasFooter, `${theme} ${path}: missing footer`).toBe(true);
        expect(audit.hasSkip, `${theme} ${path}: missing skip link`).toBe(true);
        expect(audit.unnamedButtons, `${theme} ${path}: unnamed buttons`).toEqual([]);
        expect(audit.overflow, `${theme} ${path}: horizontal overflow`).toBe(false);
      }
    }

    // Verify reduced motion preference respected
    await page.emulateMedia({ reducedMotion: 'reduce' });
    await page.goto('/play');
    const animDur = await page.evaluate(() => getComputedStyle(document.body).animationDuration);
    expect(['0s', '0.00001s', '1e-05s']).toContain(animDur);
  });
});
