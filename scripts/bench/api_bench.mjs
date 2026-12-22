#!/usr/bin/env node
// Bounded loopback HTTP benchmark for PlySense Spring Boot API.
// Measures real engine-search workloads (create, move, ai, undo, delete),
// NOT health endpoint throughput.

import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';

const PORT = Number(process.argv[2] || 18080);
const OUT = process.argv[3] || 'docs/benchmarks/baseline-m1/api_bench.json';
const GAMES_PER_LEVEL = Number(process.argv[4] || 160);
const LEVELS = [1, 4, 8, 16];
const OPENINGS = [
  { from: 'e2', to: 'e4' },
  { from: 'd2', to: 'd4' },
  { from: 'c2', to: 'c4' },
  { from: 'g1', to: 'f3' },
  { from: 'e2', to: 'e3' },
  { from: 'd2', to: 'd3' },
  { from: 'b1', to: 'c3' },
  { from: 'g2', to: 'g3' },
];

const agent = new http.Agent({ keepAlive: true, maxSockets: 64 });

function req(method, urlPath, body) {
  return new Promise((resolve, reject) => {
    const payload = body ? JSON.stringify(body) : null;
    const t0 = process.hrtime.bigint();
    const r = http.request({
      host: '127.0.0.1',
      port: PORT,
      path: urlPath,
      method,
      agent,
      timeout: 15000,
      headers: payload ? {
        'Content-Type': 'application/json',
        'Content-Length': Buffer.byteLength(payload),
      } : {},
    }, (res) => {
      const chunks = [];
      res.on('data', (c) => chunks.push(c));
      res.on('end', () => {
        const dtMs = Number(process.hrtime.bigint() - t0) / 1e6;
        resolve({ status: res.statusCode, body: Buffer.concat(chunks).toString('utf8'), ms: dtMs });
      });
    });
    r.on('timeout', () => { r.destroy(new Error('timeout')); });
    r.on('error', reject);
    if (payload) r.write(payload);
    r.end();
  });
}

function pct(arr, p) {
  if (!arr.length) return 0;
  const s = [...arr].sort((a, b) => a - b);
  return s[Math.max(0, Math.ceil(p * s.length) - 1)];
}

async function runGame(idx, record) {
  // Match prior workload mix: 25% depth 1, 50% default (2), 25% depth 3
  const mod = idx % 4;
  const depth = mod === 0 ? 1 : mod === 3 ? 3 : null;
  const opening = OPENINGS[idx % OPENINGS.length];
  const ops = [];

  const createRes = await req('POST', '/api/games', depth == null ? { playAsWhite: true } : { playAsWhite: true, depth });
  if (createRes.status !== 201) throw new Error(`create ${createRes.status}: ${createRes.body}`);
  const id = JSON.parse(createRes.body).id;
  ops.push({ op: 'create', ms: createRes.ms, depth: depth ?? 2 });

  const moveRes = await req('POST', `/api/games/${id}/moves`, opening);
  if (moveRes.status !== 200) throw new Error(`move ${moveRes.status}: ${moveRes.body}`);
  ops.push({ op: 'move', ms: moveRes.ms, depth: depth ?? 2 });

  const aiRes = await req('POST', `/api/games/${id}/ai`);
  if (aiRes.status !== 200) throw new Error(`ai ${aiRes.status}: ${aiRes.body}`);
  ops.push({ op: 'ai', ms: aiRes.ms, depth: depth ?? 2 });

  const undoRes = await req('POST', `/api/games/${id}/undo`);
  if (undoRes.status !== 200) throw new Error(`undo ${undoRes.status}: ${undoRes.body}`);
  ops.push({ op: 'undo', ms: undoRes.ms, depth: depth ?? 2 });

  const delRes = await req('DELETE', `/api/games/${id}`);
  if (delRes.status !== 204) throw new Error(`delete ${delRes.status}: ${delRes.body}`);
  ops.push({ op: 'delete', ms: delRes.ms, depth: depth ?? 2 });

  if (record) return ops;
  return null;
}

async function runLevel(workers, games, record) {
  let nextIdx = 0;
  let errors = 0;
  const allOps = [];
  const t0 = process.hrtime.bigint();
  async function worker() {
    while (true) {
      const idx = nextIdx++;
      if (idx >= games) break;
      try {
        const ops = await runGame(idx, record);
        if (ops) allOps.push(...ops);
      } catch (e) {
        errors++;
      }
    }
  }
  await Promise.all(Array.from({ length: workers }, worker));
  const totalSec = Number(process.hrtime.bigint() - t0) / 1e9;
  if (!record) return null;

  const allMs = allOps.map((o) => o.ms);
  const aiD2Ms = allOps.filter((o) => o.op === 'ai' && o.depth === 2).map((o) => o.ms);
  const aiD3Ms = allOps.filter((o) => o.op === 'ai' && o.depth === 3).map((o) => o.ms);
  return {
    workers,
    games,
    requests: allOps.length,
    errors,
    duration_s: Number(totalSec.toFixed(4)),
    rps: Number((allOps.length / totalSec).toFixed(2)),
    mixed_p50_ms: Number(pct(allMs, 0.5).toFixed(3)),
    mixed_p95_ms: Number(pct(allMs, 0.95).toFixed(3)),
    mixed_p99_ms: Number(pct(allMs, 0.99).toFixed(3)),
    ai_depth2_n: aiD2Ms.length,
    ai_depth2_p50_ms: Number(pct(aiD2Ms, 0.5).toFixed(3)),
    ai_depth2_p95_ms: Number(pct(aiD2Ms, 0.95).toFixed(3)),
    ai_depth2_p99_ms: Number(pct(aiD2Ms, 0.99).toFixed(3)),
    ai_depth3_n: aiD3Ms.length,
    ai_depth3_p50_ms: Number(pct(aiD3Ms, 0.5).toFixed(3)),
    ai_depth3_p95_ms: Number(pct(aiD3Ms, 0.95).toFixed(3)),
    ai_depth3_p99_ms: Number(pct(aiD3Ms, 0.99).toFixed(3)),
  };
}

async function main() {
  // Warmup
  await runLevel(4, 32, false);
  const results = [];
  for (const w of LEVELS) {
    await runLevel(w, 16, false);
    const res = await runLevel(w, GAMES_PER_LEVEL, true);
    results.push(res);
    console.log(JSON.stringify(res));
  }
  const output = {
    workload: 'mixed_chess_search_loopback',
    note: 'Loopback benchmark on local machine; NOT deployed Render capacity. Health endpoint excluded from throughput.',
    games_per_level: GAMES_PER_LEVEL,
    depth_mix: { depth1: 0.25, depth2_default: 0.50, depth3: 0.25 },
    results,
  };
  fs.mkdirSync(path.dirname(OUT), { recursive: true });
  fs.writeFileSync(OUT, JSON.stringify(output, null, 2) + '\n');
  agent.destroy();
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
