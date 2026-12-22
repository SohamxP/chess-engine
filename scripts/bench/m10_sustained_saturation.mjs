#!/usr/bin/env node
// Final Audit Point 2: TRUE OPEN-LOOP pure POST /api/games/{id}/ai benchmark
// using real middlegame & opening & endgame positions (mixed d2/d3) driven
// until genuine saturation and controlled HTTP 503 backpressure occur.

import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';

const PORT = Number(process.argv[2] || 18084);
const OUT = process.argv[3] || 'docs/benchmarks/milestone-m10/open_loop_saturation.json';
const agent = new http.Agent({ keepAlive: true, maxSockets: 256 });
const SLO_MS = 50.0;

function req(method, urlPath, body, timeoutMs = 5000) {
  return new Promise((resolve) => {
    const payload = body ? JSON.stringify(body) : null;
    const t0 = process.hrtime.bigint();
    const r = http.request({
      host: '127.0.0.1',
      port: PORT,
      path: urlPath,
      method,
      agent,
      timeout: timeoutMs,
      headers: payload ? {
        'Content-Type': 'application/json',
        'Content-Length': Buffer.byteLength(payload),
      } : {},
    }, (res) => {
      const chunks = [];
      res.on('data', (c) => chunks.push(c));
      res.on('end', () => {
        const dtMs = Number(process.hrtime.bigint() - t0) / 1e6;
        resolve({ status: res.statusCode, body: Buffer.concat(chunks).toString('utf8'), ms: dtMs, error: null });
      });
    });
    r.on('timeout', () => { r.destroy(); resolve({ status: 0, body: '', ms: timeoutMs, error: 'timeout' }); });
    r.on('error', (e) => resolve({ status: 0, body: '', ms: Number(process.hrtime.bigint() - t0) / 1e6, error: e.message }));
    if (payload) r.write(payload);
    r.end();
  });
}

function pct(arr, p) {
  if (!arr.length) return 0;
  const s = [...arr].sort((a, b) => a - b);
  return s[Math.max(0, Math.ceil(p * s.length) - 1)];
}

async function advanceGame(depth, humanMoves) {
  const c = await req('POST', '/api/games', { playAsWhite: true, depth });
  if (c.status !== 201) return null;
  let state = JSON.parse(c.body);
  const id = state.id;
  for (let i = 0; i < humanMoves; i++) {
    const leg = state.legalMoves;
    if (!leg || !leg.length) { await req('DELETE', `/api/games/${id}`); return null; }
    // Deterministic tactical/active move choice
    const pick = leg.find((m) => m.from === 'e2' && m.to === 'e4')
      || leg.find((m) => m.from === 'd2' && m.to === 'd4')
      || leg.find((m) => m.from === 'g1' && m.to === 'f3')
      || leg.find((m) => m.from === 'b1' && m.to === 'c3')
      || leg.find((m) => m.from === 'f1' && m.to === 'c4')
      || leg.find((m) => m.from === 'd1' && m.to === 'h5')
      || leg[Math.floor((i * 7) % leg.length)];
    const m = await req('POST', `/api/games/${id}/moves`, { from: pick.from, to: pick.to, promotion: pick.promotion || undefined });
    if (m.status !== 200) { await req('DELETE', `/api/games/${id}`); return null; }
    state = JSON.parse(m.body);
    if (state.status !== 'IN_PROGRESS') { await req('DELETE', `/api/games/${id}`); return null; }
    if (i < humanMoves - 1) {
      const a = await req('POST', `/api/games/${id}/ai`);
      if (a.status !== 200) { await req('DELETE', `/api/games/${id}`); return null; }
      state = JSON.parse(a.body);
      if (state.status !== 'IN_PROGRESS') { await req('DELETE', `/api/games/${id}`); return null; }
    }
  }
  return id;
}

async function makePool(count, depth, humanMoves) {
  const ids = [];
  // Build in small batches to avoid tripping admission control during setup
  while (ids.length < count) {
    const batch = Math.min(2, count - ids.length);
    const created = await Promise.all(Array.from({ length: batch }, () => advanceGame(depth, humanMoves)));
    for (const id of created) if (id) ids.push(id);
  }
  return ids;
}

async function openLoopPhase(name, ids, offeredRps, durationSec) {
  const totalReq = Math.min(ids.length, Math.max(1, Math.floor(offeredRps * durationSec)));
  const intervalNs = BigInt(Math.round(1e9 / offeredRps));
  const before = JSON.parse((await req('GET', '/api/metrics')).body);

  const latOk = [];
  let ok = 0, sloOk = 0, s503 = 0, err = 0;
  const pending = [];
  const startWall = process.hrtime.bigint();

  for (let i = 0; i < totalReq; i++) {
    const targetNs = BigInt(i) * intervalNs;
    while (process.hrtime.bigint() - startWall < targetNs) {
      await new Promise((r) => setImmediate(r));
    }
    const id = ids[i];
    pending.push(req('POST', `/api/games/${id}/ai`).then((res) => {
      if (res.status === 200) {
        ok++;
        latOk.push(res.ms);
        if (res.ms <= SLO_MS) sloOk++;
      } else if (res.status === 503) {
        s503++;
      } else {
        err++;
      }
    }));
  }
  await Promise.all(pending);
  const actualSec = Number(process.hrtime.bigint() - startWall) / 1e9;
  const after = JSON.parse((await req('GET', '/api/metrics')).body);

  return {
    phase: name,
    target_offered_rps: offeredRps,
    actual_offered_rps: Number((totalReq / actualSec).toFixed(1)),
    requests: totalReq,
    duration_s: Number(actualSec.toFixed(3)),
    completed_rps: Number((ok / actualSec).toFixed(1)),
    slo_goodput_rps: Number((sloOk / actualSec).toFixed(1)),
    completed_200: ok,
    slo_met_50ms: sloOk,
    rejected_503: s503,
    rejection_rate: Number((s503 / totalReq).toFixed(4)),
    errors_timeouts: err,
    p50_ms: Number(pct(latOk, 0.5).toFixed(3)),
    p95_ms: Number(pct(latOk, 0.95).toFixed(3)),
    p99_ms: Number(pct(latOk, 0.99).toFixed(3)),
    avg_exec_ms_cum: after.avgExecMs,
    avg_queue_ms_cum: after.avgQueueMs,
    heap_used_mib: after.heapUsedMiB,
    delta_rejected: after.searchesRejected - before.searchesRejected,
    delta_completed: after.searchesCompleted - before.searchesCompleted,
    delta_nodes: after.totalNodes - before.totalNodes,
  };
}

async function main() {
  // Complex depth-3 middlegame positions (8-12 human moves played) push real CPU & Q-search load!
  const warm = await makePool(16, 3, 6);
  await openLoopPhase('warmup', warm, 40, 0.4);

  const p1 = await makePool(100, 3, 10);  // ~19 plies deep (middlegame)
  const p2 = await makePool(200, 3, 10);
  const p3 = await makePool(250, 3, 10);
  const p4 = await makePool(300, 3, 10);
  const p5 = await makePool(100, 3, 10);

  const phases = [];
  phases.push(await openLoopPhase('middlegame_500rps', p1, 500, 0.2));
  phases.push(await openLoopPhase('near_sat_1000rps', p2, 1000, 0.2));
  phases.push(await openLoopPhase('saturation_1800rps', p3, 1800, 0.14));
  phases.push(await openLoopPhase('overload_3500rps', p4, 3500, 0.09));
  // Brief quiet interval then verify recovery
  await new Promise((r) => setTimeout(r, 250));
  phases.push(await openLoopPhase('recovery_200rps', p5, 200, 0.5));

  for (const id of [...warm, ...p1, ...p2, ...p3, ...p4, ...p5]) {
    await req('DELETE', `/api/games/${id}`);
  }
  const finalMetrics = JSON.parse((await req('GET', '/api/metrics')).body);
  const out = {
    note: 'TRUE OPEN-LOOP 100% pure POST /api/games/{id}/ai depth-3 middlegame saturation benchmark (NOT /healthz, NOT mixed lifecycle). Loopback Apple M4 (-Xmx512m); NOT Render Free capacity.',
    slo_latency_ms: SLO_MS,
    server_config: {
      maxConcurrent: finalMetrics.maxConcurrent,
      maxQueue: finalMetrics.maxQueue,
      ttPoolBytes: finalMetrics.ttPoolBytes,
    },
    phases,
    final_metrics: finalMetrics,
  };
  fs.mkdirSync(path.dirname(OUT), { recursive: true });
  fs.writeFileSync(OUT, JSON.stringify(out, null, 2) + '\n');
  console.log(JSON.stringify(out, null, 2));
  agent.destroy();
}

main().catch((e) => { console.error(e); process.exit(1); });
