import { afterEach, describe, expect, it, vi } from 'vitest';
import { api, ApiError } from './api';

describe('API client error classification and cancellation', () => {
  const originalFetch = globalThis.fetch;
  const originalWindow = globalThis.window;

  afterEach(() => {
    globalThis.fetch = originalFetch;
    globalThis.window = originalWindow;
    vi.restoreAllMocks();
  });

  function stubWindowTimers() {
    globalThis.window = {
      setTimeout: globalThis.setTimeout.bind(globalThis),
      clearTimeout: globalThis.clearTimeout.bind(globalThis),
    } as unknown as Window & typeof globalThis;
  }

  it('classifies HTTP 503 with Retry-After as capacity error', async () => {
    stubWindowTimers();
    globalThis.fetch = vi.fn().mockResolvedValue(
      new Response(JSON.stringify({ message: 'Queue full' }), {
        status: 503,
        headers: { 'Content-Type': 'application/json', 'Retry-After': '3' },
      }),
    );

    await expect(api.ai('game-1')).rejects.toMatchObject({
      name: 'ApiError',
      kind: 'capacity',
      status: 503,
      retryAfterSeconds: 3,
      message: 'Queue full',
    });
  });

  it('classifies 404, 409, 400, and 500 responses distinctly', async () => {
    stubWindowTimers();
    for (const [status, kind] of [
      [404, 'not_found'],
      [409, 'conflict'],
      [400, 'bad_request'],
      [500, 'server'],
    ] as const) {
      globalThis.fetch = vi.fn().mockResolvedValue(
        new Response(JSON.stringify({ message: `err-${status}` }), {
          status,
          headers: { 'Content-Type': 'application/json' },
        }),
      );
      await expect(api.get('g1')).rejects.toMatchObject({ kind, status });
    }
  });

  it('maps network failure and pre-aborted signal cleanly', async () => {
    stubWindowTimers();
    globalThis.fetch = vi.fn().mockRejectedValue(new TypeError('Failed to fetch'));
    await expect(api.get('g1')).rejects.toMatchObject({ kind: 'network' });

    const ac = new AbortController();
    ac.abort();
    await expect(api.get('g1', { signal: ac.signal })).rejects.toBeInstanceOf(ApiError);
    await expect(api.get('g1', { signal: ac.signal })).rejects.toMatchObject({ kind: 'aborted' });
  });

  it('classifies timeout separately from caller abort', async () => {
    stubWindowTimers();
    globalThis.fetch = vi.fn().mockImplementation(
      (_url: string, init?: RequestInit) =>
        new Promise((_resolve, reject) => {
          init?.signal?.addEventListener('abort', () => reject(new DOMException('Aborted', 'AbortError')));
        }),
    );
    await expect(api.ai('g1', { timeoutMs: 15 })).rejects.toMatchObject({ kind: 'timeout' });
  });
});
