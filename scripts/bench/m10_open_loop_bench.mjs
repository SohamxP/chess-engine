#!/usr/bin/env node
// M10 TRUE OPEN-LOOP pure chess-search HTTP benchmark (100% POST /api/games/{id}/ai).
// Covers opening, middlegame, and endgame game phases reached via real legal moves.
// Fires requests on a wall-clock schedule regardless of response latency (open-loop).

import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';

const PORT = Number(process.argv[2] || 18083);
const OUT = process.argv[3] || 'docs/benchmarks/milestone-m10/open_loop_api.json';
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

async function createAtPhase(depth, targetHumanMoves) {
  const c = await req('POST', '/api/games', { playAsWhite: true, depth });
  if (c.status !== 201) throw new Error(`create ${c.status}`);
  let state = JSON.parse(c.body);
  const id = state.id;
  for (let i = 0; i < targetHumanMoves; i++) {
    const leg = state.legalMoves;
    if (!leg || !leg.length) break;
    // Prefer center pawn / knight developing moves deterministically
    const pick = leg.find((m) => m.from === 'e2' && m.to === 'e4')
      || leg.find((m) => m.from === 'g1' && m.to === 'f3')
      || leg.find((m) => m.from === 'd2' && m.to === 'd4')
      || leg[i % leg.length];
    const m = await req('POST', `/api/games/${id}/moves`, { from: pick.from, to: pick.to, promotion: pick.promotion || undefined });
    if (m.status !== 200) throw new Error(`move ${m.status}: ${m.body}`);
    state = JSON.parse(m.body);
    if (i < targetHumanMoves - 1) {
      const a = await req('POST', `/api/games/${id}/ai`);
      if (a.status !== 200) throw new Error(`ai setup ${a.status}`);
      state = JSON.parse(a.body);
      if (state.status !== 'IN_PROGRESS') break;
    }
  }
  return id;
}

async function openLoopPhase(name, ids, offeredRps, durationSec) {
  const totalReq = Math.max(1, Math.floor(offeredRps * durationSec));
  const intervalMs = 1000.0 / offeredRps;
  const latOk = [];
  let ok = 0, sloOk = 0, s503 = 0, err = 0;
  const pending = [];
  const startWall = process.hrtime.bigint();

  for (let i = 0; i < totalReq; i++) {
    const targetNs = BigInt(Math.round(i * intervalMs * 1e6));
    while (process.hrtime.bigint() - startWall < targetNs) {
      await new Promise((r) => setImmediate(r));
    }
    const id = ids[i % ids.length];
    // Clone? No: each ID only allows 1 AI move unless undone; use a fresh pool of unique IDs?
    // Even better: call /ai once per unique game id! Ensure ids.length >= totalReq.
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
  return {
    phase: name,
    offered_rps: offeredRps,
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
  };
}

async function main() {
  // Prepare unique games across opening (1 move), deeper opening/early-mid (4 human moves)
  const makeBatch = async (count, plies) => {
    const out = [];
    for (let i = 0; i < count; i++) out.push(await createAtPhase(3, plies));
    return out;
  };
  const openMoves = 1;
  const midMoves = 6;

  const warm = await makeBatch(20, openMoves);
  await openLoopPhase('warmup', warm, 50, 0.3);

  const p1 = await makeBatch(100, openMoves);
  const p2 = await makeBatch(150, midMoves);
  const p3 = await makeBatch(200, openMoves);
  const p4 = await makeBatch(80, midMoves);

  const results = [];
  results.push(await openLoopPhase('opening_100rps', p1, 100, 1.0));
  results.push(await openLoopPhase('early_mid_150rps', p2, 150, 1.0));
  results.push(await openLoopPhase('overload_400rps', p3, 400, 0.5));
  results.push(await openLoopPhase('recovery_80rps', p4, 80, 1.0));

  for (const id of [...warm, ...p1, ...p2, ...p3, ...p4]) {
    await req('DELETE', `/api/games/${id}`);
  }
  const metrics = JSON.parse((await req('GET', '/api/metrics')).body);
  const out = {
    note: 'TRUE OPEN-LOOP 100% pure POST /api/games/{id}/ai depth-3 benchmark (opening + early middlegame). Loopback Apple M4; NOT Render Free capacity.',
    slo_latency_ms: SLO_MS,
    phases: results,
    final_metrics: metrics,
  };
  fs.mkdirSync(path.dirname(OUT), { recursive: true });
  fs.writeFileSync(OUT, JSON.stringify(out, null, 2) + '\n');
  console.log(JSON.stringify(out, null, 2));
  agent.destroy();
}

main().catch((e) => { console.error(e); process.exit(1); });
