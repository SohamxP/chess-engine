#!/usr/bin/env node
/**
 * Controlled React (web/dist) vs Vue 3 + Frappe UI (web-vue/dist) benchmark.
 * Repeated Playwright trials against production builds served via Vite preview
 * proxying API calls to the real Spring Boot Java JAR. Zero fabricated values.
 */
import { chromium } from '../../web-vue/node_modules/playwright/index.mjs';
import { spawn } from 'node:child_process';
import { setTimeout as delay } from 'node:timers/promises';

const CHROME = process.env.PLAYWRIGHT_EXECUTABLE_PATH || undefined;
const API_PORT = 18089;
const REACT_PORT = 4175;
const VUE_PORT = 4176;
const TRIALS = 5;

const PGN = '[Event "Bench"]\n[White "A"]\n[Black "B"]\n[Result "1-0"]\n\n1. e4 e5 2. Qh5 Nc6 3. Bc4 Nf6 4. Qxf7# 1-0';

function median(arr) {
  const s = [...arr].sort((a, b) => a - b);
  const m = Math.floor(s.length / 2);
  return s.length % 2 ? s[m] : (s[m - 1] + s[m]) / 2;
}

async function waitForHttp(url, timeoutMs = 30000) {
  const start = Date.now();
  while (Date.now() - start < timeoutMs) {
    try {
      const r = await fetch(url);
      if (r.ok) return;
    } catch {}
    await delay(200);
  }
  throw new Error(`Timed out waiting for ${url}`);
}

function spawnProc(cmd, args, cwd) {
  return spawn(cmd, args, { cwd, stdio: 'ignore' });
}

async function benchFrontend(browser, name, baseUrl, isVue) {
  const data = {
    initialRenderMs: [],
    initialRequests: [],
    boardMoveMs: [],
    playApiRequests: [],
    stockfishInitAndScanMs: [],
  };

  for (let t = -1; t < TRIALS; t++) {
    const context = await browser.newContext({ viewport: { width: 1440, height: 900 } });
    const page = await context.newPage();
    page.setDefaultTimeout(15000);

    let reqCount = 0;
    let apiCount = 0;
    page.on('response', (res) => {
      if (res.url().startsWith(baseUrl)) reqCount += 1;
      if (res.url().includes('/api/')) apiCount += 1;
    });

    await page.route('**/api/**', async (route) => {
      const req = route.request();
      const target = `http://127.0.0.1:${API_PORT}${new URL(req.url()).pathname}${new URL(req.url()).search}`;
      const res = await fetch(target, {
        method: req.method(),
        headers: { 'content-type': req.headers()['content-type'] || 'application/json' },
        body: ['GET', 'HEAD'].includes(req.method()) ? undefined : (req.postData() ?? undefined),
      });
      const body = Buffer.from(await res.arrayBuffer());
      await route.fulfill({
        status: res.status,
        headers: { 'content-type': res.headers.get('content-type') || 'application/json' },
        body,
      });
    });

    // 1. Initial route render
    const t0 = performance.now();
    await page.goto(baseUrl + '/', { waitUntil: 'networkidle' });
    await page.locator('h1').first().waitFor({ state: 'visible' });
    const renderMs = performance.now() - t0;
    const initReqs = reqCount;

    // 2. Real gameplay move + Java engine response
    const apiBefore = apiCount;
    if (isVue) {
      await page.goto(baseUrl + '/play', { waitUntil: 'networkidle' });
    }
    const e2 = page.getByRole('button', { name: /^e2 white p/i });
    await e2.waitFor({ state: 'visible' });
    const m0 = performance.now();
    await e2.click();
    await page.getByRole('button', { name: /^e4 empty, legal destination/i }).click();
    if (isVue) {
      await page.getByText('Live · Move 2').waitFor({ state: 'visible' });
    } else {
      await page.waitForFunction(() => document.querySelectorAll('.move-entry').length >= 2);
    }
    const moveMs = performance.now() - m0;
    const playApis = apiCount - apiBefore;

    // 3. Stockfish WASM worker initialization + 7-ply checkmate analysis
    let sfMs = null;
    if (isVue) {
      await page.goto(baseUrl + '/games', { waitUntil: 'networkidle' });
      await page.locator('textarea').fill(PGN);
      await page.getByRole('button', { name: /Preview PGN/i }).click();
      await page.getByRole('button', { name: /Import 1 selected game/i }).click();
      await page.getByRole('button', { name: /^Review$/i }).first().click();
      await page.getByRole('button', { name: /Analyze game/i }).waitFor({ state: 'visible' });
      const s0 = performance.now();
      await page.getByRole('button', { name: /Analyze game/i }).click();
      await page.getByText(/Evaluation over time/i).waitFor({ state: 'visible', timeout: 25000 });
      sfMs = performance.now() - s0;
    } else {
      const reviewBtn = page.getByRole('button', { name: /Analyze game/i }).first();
      if (await reviewBtn.isVisible().catch(() => false)) {
        await reviewBtn.click();
        const startBtn = page.getByRole('button', { name: /Analyze game/i }).first();
        await startBtn.waitFor({ state: 'visible' });
        const s0 = performance.now();
        await startBtn.click();
        await page.getByText(/Evaluation over time/i).waitFor({ state: 'visible', timeout: 25000 });
        sfMs = performance.now() - s0;
      }
    }

    if (t >= 0) {
      data.initialRenderMs.push(Number(renderMs.toFixed(1)));
      data.initialRequests.push(initReqs);
      data.boardMoveMs.push(Number(moveMs.toFixed(1)));
      data.playApiRequests.push(playApis);
      if (sfMs !== null) data.stockfishInitAndScanMs.push(Number(sfMs.toFixed(1)));
    }
    console.error(`[${name}] trial ${t + 1}/${TRIALS}: render=${renderMs.toFixed(0)}ms move=${moveMs.toFixed(0)}ms sf=${sfMs?.toFixed(0) ?? 'n/a'}ms`);
    await context.close();
  }

  return {
    name,
    trials: TRIALS,
    median_initial_render_ms: Number(median(data.initialRenderMs).toFixed(1)),
    range_initial_render_ms: [Math.min(...data.initialRenderMs), Math.max(...data.initialRenderMs)],
    median_initial_requests: median(data.initialRequests),
    median_board_move_ms: Number(median(data.boardMoveMs).toFixed(1)),
    range_board_move_ms: [Math.min(...data.boardMoveMs), Math.max(...data.boardMoveMs)],
    median_play_api_requests: median(data.playApiRequests),
    median_stockfish_ms: data.stockfishInitAndScanMs.length ? Number(median(data.stockfishInitAndScanMs).toFixed(1)) : null,
    range_stockfish_ms: data.stockfishInitAndScanMs.length
      ? [Math.min(...data.stockfishInitAndScanMs), Math.max(...data.stockfishInitAndScanMs)]
      : null,
  };
}

const javaProc = spawnProc('java', ['-Xmx512m', `-Dserver.port=${API_PORT}`, '-jar', 'target/chess-engine-1.0.0.jar'], process.cwd());
const reactProc = spawnProc('npx', ['vite', 'preview', '--host', '127.0.0.1', '--port', String(REACT_PORT), '--strictPort'], `${process.cwd()}/web`);
const vueProc = spawnProc('npx', ['vite', 'preview', '--host', '127.0.0.1', '--port', String(VUE_PORT), '--strictPort'], `${process.cwd()}/web-vue`);

try {
  await Promise.all([
    waitForHttp(`http://127.0.0.1:${API_PORT}/healthz`),
    waitForHttp(`http://127.0.0.1:${REACT_PORT}/`),
    waitForHttp(`http://127.0.0.1:${VUE_PORT}/`),
  ]);

  const browser = await chromium.launch({ executablePath: CHROME });
  try {
    const reactOut = await benchFrontend(browser, 'react-web', `http://127.0.0.1:${REACT_PORT}`, false);
    const vueOut = await benchFrontend(browser, 'vue-frappe-ui', `http://127.0.0.1:${VUE_PORT}`, true);
    console.log(JSON.stringify({ hardware: 'Apple M4 MacBook Air (local loopback, 5 measured trials + 1 warmup)', react: reactOut, vue: vueOut }, null, 2));
  } finally {
    await browser.close();
  }
} finally {
  javaProc.kill('SIGTERM');
  reactProc.kill('SIGTERM');
  vueProc.kill('SIGTERM');
}
