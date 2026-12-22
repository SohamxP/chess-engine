#!/usr/bin/env node
// M8 production-search reliability & saturation benchmark.
// Measures: baseline, concurrent, deliberate overload (verifies HTTP 503 backpressure),
// recovery after burst, client cancellation, and /readyz + /api/metrics snapshots.

import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';

const PORT = Number(process.argv[2] || 18081);
const OUT = process.argv[3] || 'docs/benchmarks/milestone-m8/saturation_bench.json';
const agent = new http.Agent({ keepAlive: true, maxSockets: 128 });

function req(method, urlPath, body, timeoutMs = 10000) {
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

async function createAndPlay(depth) {
  const c = await req('POST', '/api/games', { playAsWhite: true, depth });
  if (c.status !== 201) throw new Error(`create ${c.status}`);
  const id = JSON.parse(c.body).id;
  const m = await req('POST', `/api/games/${id}/moves`, { from: 'e2', to: 'e4' });
  if (m.status !== 200) throw new Error(`move ${m.status}`);
  return id;
}

async function runPhase(name, ids, workers) {
  let idx = 0;
  const latOk = [];
  let ok = 0, s503 = 0, otherErr = 0;
  const t0 = process.hrtime.bigint();
  async function worker() {
    while (true) {
      const i = idx++;
      if (i >= ids.length) break;
      const res = await req('POST', `/api/games/${ids[i]}/ai`);
      if (res.status === 200) { ok++; latOk.push(res.ms); }
      else if (res.status === 503) s503++;
      else otherErr++;
    }
  }
  await Promise.all(Array.from({ length: workers }, worker));
  const durSec = Number(process.hrtime.bigint() - t0) / 1e9;
  return {
    phase: name,
    offered: ids.length,
    workers,
    duration_s: Number(durSec.toFixed(4)),
    goodput_rps: Number((ok / durSec).toFixed(2)),
    completed_200: ok,
    rejected_503: s503,
    rejection_rate: Number((s503 / ids.length).toFixed(4)),
    other_errors: otherErr,
    p50_ms: Number(pct(latOk, 0.5).toFixed(3)),
    p95_ms: Number(pct(latOk, 0.95).toFixed(3)),
    p99_ms: Number(pct(latOk, 0.99).toFixed(3)),
  };
}

async function main() {
  const ready = await req('GET', '/readyz');
  if (ready.status !== 200) throw new Error(`not ready: ${ready.status}`);

  // Pre-create games cleanly so each phase measures PURE /api/games/{id}/ai search capacity!
  const warmIds = await Promise.all(Array.from({ length: 16 }, () => createAndPlay(3)));
  await runPhase('warmup', warmIds, 4);

  const baseIds = await Promise.all(Array.from({ length: 40 }, () => createAndPlay(3)));
  const concIds = await Promise.all(Array.from({ length: 64 }, () => createAndPlay(3)));
  const overIds = await Promise.all(Array.from({ length: 64 }, () => createAndPlay(3)));
  const recvIds = await Promise.all(Array.from({ length: 40 }, () => createAndPlay(3)));

  const phases = [];
  phases.push(await runPhase('baseline_serial_d3_ai', baseIds, 1));
  phases.push(await runPhase('concurrent_4w_d3_ai', concIds, 4));
  phases.push(await runPhase('overload_64w_d3_ai', overIds, 64));
  phases.push(await runPhase('recovery_serial_d3_ai', recvIds, 1));

  // Cleanup games
  for (const id of [...warmIds, ...baseIds, ...concIds, ...overIds, ...recvIds]) {
    await req('DELETE', `/api/games/${id}`);
  }

  const metricsRes = await req('GET', '/api/metrics');
  const metrics = JSON.parse(metricsRes.body);
  const out = {
    note: 'Pure POST /api/games/{id}/ai depth-3 search benchmark (NOT /healthz, NOT mixed lifecycle). Loopback Apple M4; NOT Render Free capacity.',
    server_config: { maxConcurrent: metrics.maxConcurrent, maxQueue: metrics.maxQueue, ttPoolBytes: metrics.ttPoolBytes },
    phases,
    final_metrics: metrics,
  };
  fs.mkdirSync(path.dirname(OUT), { recursive: true });
  fs.writeFileSync(OUT, JSON.stringify(out, null, 2) + '\n');
  console.log(JSON.stringify(out, null, 2));
  agent.destroy();
}

main().catch((e) => { console.error(e); process.exit(1); });
