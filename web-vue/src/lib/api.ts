import type { GameState, LegalMove } from './chess';

export type ApiErrorKind = 'network' | 'capacity' | 'timeout' | 'aborted' | 'not_found' | 'conflict' | 'bad_request' | 'server';

export class ApiError extends Error {
  readonly kind: ApiErrorKind;
  readonly status?: number;
  readonly retryAfterSeconds?: number;

  constructor(message: string, kind: ApiErrorKind, status?: number, retryAfterSeconds?: number) {
    super(message);
    this.name = 'ApiError';
    this.kind = kind;
    this.status = status;
    this.retryAfterSeconds = retryAfterSeconds;
  }
}

export interface RequestOptions {
  signal?: AbortSignal;
  timeoutMs?: number;
}

async function request<T>(
  url: string,
  method: 'GET' | 'POST' | 'DELETE' = 'GET',
  data?: unknown,
  options: RequestOptions = {},
): Promise<T> {
  const controller = new AbortController();
  let timedOut = false;
  const timeoutMs = options.timeoutMs ?? (url.endsWith('/ai') ? 15_000 : 12_000);
  const timer = window.setTimeout(() => {
    timedOut = true;
    controller.abort();
  }, timeoutMs);

  const forwardAbort = () => controller.abort();
  if (options.signal) {
    if (options.signal.aborted) {
      window.clearTimeout(timer);
      throw new ApiError('Request cancelled.', 'aborted');
    }
    options.signal.addEventListener('abort', forwardAbort, { once: true });
  }

  let response: Response;
  try {
    response = await fetch(url, {
      method,
      headers: data === undefined ? undefined : { 'Content-Type': 'application/json' },
      body: data === undefined ? undefined : JSON.stringify(data),
      signal: controller.signal,
    });
  } catch {
    if (timedOut) {
      throw new ApiError('The Java engine server took too long to respond. Please retry.', 'timeout');
    }
    if (options.signal?.aborted) {
      throw new ApiError('Request cancelled.', 'aborted');
    }
    throw new ApiError(
      'Cannot reach the PlySense Java server. Check your connection or retry once the service starts.',
      'network',
    );
  } finally {
    window.clearTimeout(timer);
    options.signal?.removeEventListener('abort', forwardAbort);
  }

  if (!response.ok) {
    const body: { message?: string } = await response.json().catch(() => ({}));
    if (response.status === 503) {
      const retryHeader = Number(response.headers.get('Retry-After'));
      const retryAfter = Number.isFinite(retryHeader) && retryHeader > 0 ? retryHeader : 1;
      throw new ApiError(
        body.message || 'The Java search queue is temporarily full (HTTP 503). Retry in a moment.',
        'capacity',
        503,
        retryAfter,
      );
    }
    if (response.status === 404) {
      throw new ApiError(body.message || 'Game session not found or expired on the server.', 'not_found', 404);
    }
    if (response.status === 409) {
      throw new ApiError(body.message || 'Game state changed before this action could be applied.', 'conflict', 409);
    }
    if (response.status === 400) {
      throw new ApiError(body.message || 'The server rejected this request as invalid.', 'bad_request', 400);
    }
    throw new ApiError(body.message || `Server returned HTTP ${response.status}.`, 'server', response.status);
  }

  return response.status === 204 ? (undefined as T) : ((await response.json()) as T);
}

export interface ServerMetrics {
  ready: boolean;
  activeSessions?: number;
  maxSessions?: number;
  activeSearches?: number;
  queueDepth?: number;
  queueCapacity?: number;
  maxConcurrent?: number;
  completedSearches?: number;
  rejectedSearches?: number;
  timedOutSearches?: number;
  cancelledSearches?: number;
  avgQueueWaitMs?: number;
  avgSearchExecMs?: number;
  heapUsedMiB?: number;
  [key: string]: unknown;
}

export const api = {
  get: (id: string, opts?: RequestOptions) => request<GameState>(`/api/games/${encodeURIComponent(id)}`, 'GET', undefined, opts),
  create: (playAsWhite: boolean, depth: number, opts?: RequestOptions) =>
    request<GameState>('/api/games', 'POST', { playAsWhite, depth }, opts),
  move: (id: string, move: LegalMove, opts?: RequestOptions) =>
    request<GameState>(`/api/games/${encodeURIComponent(id)}/moves`, 'POST', move, opts),
  ai: (id: string, opts?: RequestOptions) =>
    request<GameState>(`/api/games/${encodeURIComponent(id)}/ai`, 'POST', undefined, opts),
  undo: (id: string, opts?: RequestOptions) =>
    request<GameState>(`/api/games/${encodeURIComponent(id)}/undo`, 'POST', undefined, opts),
  claim: (id: string, claim: 'THREEFOLD_REPETITION' | 'FIFTY_MOVE_RULE', opts?: RequestOptions) =>
    request<GameState>(`/api/games/${encodeURIComponent(id)}/claims`, 'POST', { claim }, opts),
  resign: (id: string, opts?: RequestOptions) =>
    request<GameState>(`/api/games/${encodeURIComponent(id)}/resign`, 'POST', undefined, opts),
  offerDraw: (id: string, opts?: RequestOptions) =>
    request<{ game: GameState; accepted: boolean; message: string }>(
      `/api/games/${encodeURIComponent(id)}/offers/draw`,
      'POST',
      undefined,
      opts,
    ),
  close: (id: string, opts?: RequestOptions) =>
    request<void>(`/api/games/${encodeURIComponent(id)}`, 'DELETE', undefined, opts),
  metrics: (opts?: RequestOptions) => request<ServerMetrics>('/api/metrics', 'GET', undefined, opts),
  readyz: (opts?: RequestOptions) => request<ServerMetrics>('/readyz', 'GET', undefined, opts),
};
