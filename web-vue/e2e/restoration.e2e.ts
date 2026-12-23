import { expect, test } from '@playwright/test';

const positions = [
  'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1',
  'r1bqkb1r/pppp1ppp/2n2n2/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR w KQkq - 4 4',
  '8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1',
  '3q2k1/P4ppp/8/8/8/8/5PPP/3Q2K1 w - - 0 1',
];

test('board geometry remains square across positions, widths and orientations', async ({ page }) => {
  await page.goto('/games');
  const sizes = new Map<number, number>();
  for (const fen of positions) {
    for (const white of [true, false]) {
      // A local practice fixture renders the production shared board in each orientation.
      await page.evaluate(({ fen, white }) => {
        const now = new Date().toISOString();
        localStorage.setItem('plyforge-decision-lab-v1', JSON.stringify([{
          id: 'geometry', gameId: 'fixture', fen, white, ply: 1, originalUci: 'a7a8n',
          originalSan: 'a8=N', addedAt: now, dueAt: now, streak: 0, attempts: 0, lastPlan: '', lastSuccess: null, patterns: [],
        }]));
      }, { fen, white });
      await page.goto('/practice');
      const squares = page.locator('[data-square]');
      await expect(squares).toHaveCount(64);
      await expect(squares.first()).toHaveAttribute('data-square', white ? 'a8' : 'h1');
      for (const width of [320, 375, 768, 1024, 1440]) {
        await page.setViewportSize({ width, height: 900 });
        const cells = await squares.evaluateAll(es => es.map(e => {
          const { width, height } = e.getBoundingClientRect();
          return [width, height];
        }));
        const expected = sizes.get(width) ?? cells[0][0];
        sizes.set(width, expected);
        expect(expected).toBeGreaterThan(20);
        expect(cells.every(cell => cell.every(v => Math.abs(v - expected) < 1))).toBe(true);
      }
      if (fen === positions[3] && white) {
        for (const piece of ['Queen', 'Knight', 'Rook', 'Bishop']) {
          await page.reload();
          await page.locator('[data-square=a7]').click();
          await page.locator('[data-square=a8]').click();
          const dialog = page.getByRole('dialog', { name: 'Promote pawn' });
          await dialog.getByRole('button', { name: 'Promote to ' + piece }).click();
          await expect(dialog).toBeHidden();
          await expect(page.locator('[data-square=a8] img')).toHaveAttribute('src', '/pieces/w' + (piece === 'Knight' ? 'N' : piece[0]) + '.svg');
        }
      }
    }
  }
});

test('configuration renders labels and starts a black-side game', async ({ page }) => {
  await page.goto('/play');
  await page.getByRole('button', { name: 'New game' }).click();
  const dialog = page.getByRole('dialog', { name: 'Start a new game' });
  await dialog.getByRole('combobox').first().click();
  await page.getByRole('option', { name: 'Play as Black' }).click();
  await dialog.getByRole('combobox').last().click();
  await page.getByRole('option', { name: 'Easy (Depth 1)' }).click();
  await dialog.getByRole('button', { name: 'Start game' }).click();
  await expect(page.getByText('Live · Move 1')).toBeVisible();
  await expect(page.locator('[data-square]').first()).toHaveAttribute('data-square', 'h1');
});

test('a confirmed alternative can be explored without changing the saved game', async ({ page }) => {
  await page.goto('/games');
  await page.getByText('Import PGN', { exact: true }).click();
  await page.locator('textarea').fill('[Event "Restoration fixture"]\n[White "Audit White"]\n[Black "Audit Black"]\n[SetUp "1"]\n[FEN "3q2k1/P4ppp/8/8/8/8/5PPP/3Q2K1 w - - 0 1"]\n[Result "0-1"]\n\n1. a8=N Qxd1# 0-1');
  await page.getByRole('button', { name: 'Preview PGN' }).click();
  await page.getByRole('button', { name: /Import 1 selected/ }).click();
  await page.getByRole('button', { name: 'Review', exact: true }).click();
  await page.getByRole('button', { name: 'Analyze game' }).click();
  await page.getByRole('button', { name: 'Build practice deck' }).waitFor();
  await page.getByRole('button', { name: 'Previous move' }).click();
  await page.getByRole('button', { name: 'Preview alternative' }).click();
  await expect(page.locator('[data-square=d8] img')).toHaveAttribute('src', '/pieces/wQ.svg');
  if (process.env.PLY_SCREENSHOT_DIR) {
    await page.screenshot({ path: `${process.env.PLY_SCREENSHOT_DIR}/review-alternative-1440-light.png`, fullPage: false });
  }
  await page.getByRole('button', { name: 'Return to game' }).click();
  await expect(page.locator('[data-square=a8] img')).toHaveAttribute('src', '/pieces/wN.svg');
  await page.getByRole('button', { name: 'Build practice deck' }).click();
  await page.goto('/practice');
  await page.locator('[data-square=g2]').click();
  await page.locator('[data-square=g3]').click();
  await expect(page.getByText('Mistake', { exact: true })).toBeVisible();
  await page.goto('/patterns');
  await expect(page.getByText('Single game', { exact: true }).first()).toBeVisible();
});

test('large libraries paginate and preserve games after reloading', async ({ page }) => {
  await page.goto('/games');
  await page.getByText('Import PGN', { exact: true }).click();
  const games = Array.from({ length: 26 }, (_, i) =>
    '[Event "Library fixture ' + i + '"]\n[White "Player ' + i + '"]\n[Black "Fixture"]\n[Result "*"]\n\n1. e4 *');
  await page.locator('textarea').fill(games.join('\n\n'));
  await page.getByRole('button', { name: 'Preview PGN' }).click();
  await page.getByRole('button', { name: /Import 26 selected/ }).click();
  await expect(page.getByText(/Imported 26 games/)).toBeVisible();
  await page.reload();
  await expect(page.locator('article')).toHaveCount(24);
  await page.getByRole('button', { name: /Show more/ }).click();
  await expect(page.locator('article')).toHaveCount(26);
});

test('lab switches expose both board representations and race implementations', async ({ page }) => {
  await page.goto('/lab/search');
  await page.getByText('64-Bit Bitboards', { exact: true }).click();
  await expect(page).toHaveURL(/bitboards$/);
  await page.getByText('Search Algorithms', { exact: true }).click();
  await expect(page).toHaveURL(/search$/);
  await page.goto('/lab/jvm');
  await page.getByText('Striped lock', { exact: true }).click();
  await page.getByRole('button', { name: 'Next step' }).click();
  await expect(page.getByText(/Step 2 \/ /)).toBeVisible();
});

test('responsive overflow, tablet theme focus and restoration screenshots', async ({ page }) => {
  const shotDir = process.env.PLY_SCREENSHOT_DIR;
  const routes = [
    ['/', 'play'],
    ['/games', 'games'],
    ['/practice', 'practice'],
    ['/patterns', 'patterns'],
    ['/lab', 'lab-hub'],
    ['/lab/search', 'lab-search'],
    ['/lab/bitboards', 'lab-bitboards'],
    ['/lab/jvm', 'lab-jvm'],
    ['/lab/strength', 'lab-strength'],
    ['/lab/architecture', 'lab-architecture'],
  ] as const;

  for (const width of [320, 375, 768, 1024, 1440]) {
    await page.setViewportSize({ width, height: width === 768 ? 1024 : 900 });
    for (const [path, slug] of routes) {
      await page.goto(path);
      await expect(page.locator('h1')).toBeVisible();
      const metrics = await page.evaluate(() => ({
        scrollWidth: document.documentElement.scrollWidth,
        innerWidth: window.innerWidth,
        htmlScrollLeft: document.documentElement.scrollLeft,
        bodyScrollLeft: document.body.scrollLeft,
        h1Left: document.querySelector('h1')?.getBoundingClientRect().left ?? 0,
      }));
      expect(metrics.scrollWidth, `${width}px ${path} overflow`).toBeLessThanOrEqual(metrics.innerWidth + 1);
      expect(metrics.htmlScrollLeft, `${width}px ${path} html scrollLeft`).toBe(0);
      expect(metrics.bodyScrollLeft, `${width}px ${path} body scrollLeft`).toBe(0);
      expect(metrics.h1Left, `${width}px ${path} h1 clipped left`).toBeGreaterThanOrEqual(-1);

      if (width === 768 && path === '/lab/architecture') {
        await page.getByRole('button', { name: /Switch to dark theme/i }).click();
        await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
        await page.waitForTimeout(200);
        const afterToggle = await page.evaluate(() => ({
          htmlScrollLeft: document.documentElement.scrollLeft,
          bodyScrollLeft: document.body.scrollLeft,
          h1Left: document.querySelector('h1')?.getBoundingClientRect().left ?? 0,
        }));
        expect(afterToggle.htmlScrollLeft).toBe(0);
        expect(afterToggle.bodyScrollLeft).toBe(0);
        expect(afterToggle.h1Left).toBeGreaterThanOrEqual(-1);
        if (shotDir) {
          await page.screenshot({ path: `${shotDir}/lab-architecture-768-dark.png`, fullPage: false });
        }
        await page.getByRole('button', { name: /Switch to light theme/i }).click();
      }

      if (shotDir && (width === 1440 || width === 375)) {
        await page.screenshot({ path: `${shotDir}/${slug}-${width}-light.png`, fullPage: false });
      }
    }
  }

  // Dark-mode representative desktop shots + key dialogs
  await page.setViewportSize({ width: 1440, height: 900 });
  await page.goto('/');
  await page.getByRole('button', { name: /Switch to dark theme/i }).click();
  await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
  await page.waitForTimeout(200);
  if (shotDir) {
    await page.screenshot({ path: `${shotDir}/play-1440-dark.png`, fullPage: false });
    await page.getByRole('button', { name: 'New game' }).click();
    const ngDialog = page.getByRole('dialog', { name: 'Start a new game' });
    await expect(ngDialog).toBeVisible();
    await page.waitForTimeout(350);
    await expect.poll(() => ngDialog.evaluate((el) => Number(getComputedStyle(el).opacity))).toBeGreaterThan(0.95);
    await page.screenshot({ path: `${shotDir}/dialog-new-game-1440-dark.png`, fullPage: false });
    await page.getByRole('button', { name: 'Cancel' }).click();

    await page.getByRole('button', { name: 'Resign' }).click();
    const rsDialog = page.getByRole('dialog', { name: 'Resign current game?' });
    await expect(rsDialog).toBeVisible();
    await page.waitForTimeout(350);
    await expect.poll(() => rsDialog.evaluate((el) => Number(getComputedStyle(el).opacity))).toBeGreaterThan(0.95);
    await page.screenshot({ path: `${shotDir}/dialog-resign-1440-dark.png`, fullPage: false });
    await page.getByRole('button', { name: 'Keep playing' }).click();

    await page.goto('/lab/jvm');
    await page.waitForTimeout(150);
    await page.screenshot({ path: `${shotDir}/lab-jvm-1440-dark.png`, fullPage: false });
    await page.goto('/lab/search');
    await page.waitForTimeout(150);
    await page.screenshot({ path: `${shotDir}/lab-search-1440-dark.png`, fullPage: false });
  }
  await page.getByRole('button', { name: /Switch to light theme/i }).click();

  // Promotion dialog screenshot
  if (shotDir) {
    await page.evaluate(() => {
      const now = new Date().toISOString();
      localStorage.setItem('plyforge-decision-lab-v1', JSON.stringify([{
        id: 'promo-shot', gameId: 'fixture', fen: '3q2k1/P4ppp/8/8/8/8/5PPP/3Q2K1 w - - 0 1', white: true, ply: 1, originalUci: 'a7a8n',
        originalSan: 'a8=N', addedAt: now, dueAt: now, streak: 0, attempts: 0, lastPlan: '', lastSuccess: null, patterns: [],
      }]));
    });
    await page.goto('/practice');
    await page.locator('[data-square=a7]').click();
    await page.locator('[data-square=a8]').click();
    const prDialog = page.getByRole('dialog', { name: 'Promote pawn' });
    await expect(prDialog).toBeVisible();
    await page.waitForTimeout(350);
    await expect.poll(() => prDialog.evaluate((el) => Number(getComputedStyle(el).opacity))).toBeGreaterThan(0.95);
    await page.screenshot({ path: `${shotDir}/dialog-promotion-1440-light.png`, fullPage: false });
  }
});
