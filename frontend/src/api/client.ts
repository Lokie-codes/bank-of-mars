import { BomApiError, getErrorCodeForStatus, isErrorResponse, parseRetryAfter } from './errors';
import { IS_DEMO_MODE } from './demoFlag';
import type { AuthTokenResponse } from './types';

const REFRESH_STORAGE_KEY = 'bom-refresh-token';

// Access token lives strictly in memory to avoid persistent XSS exposure.
let accessToken: string | null = null;
let refreshPromise: Promise<string | null> | null = null;
let onSessionExpired: ((reason?: 'expired' | 'reuse') => void) | null = null;

function readStoredRefreshToken(): string | null {
  try {
    return sessionStorage.getItem(REFRESH_STORAGE_KEY);
  } catch {
    return null;
  }
}

function writeStoredRefreshToken(token: string | null): void {
  try {
    if (token) {
      sessionStorage.setItem(REFRESH_STORAGE_KEY, token);
    } else {
      sessionStorage.removeItem(REFRESH_STORAGE_KEY);
    }
  } catch {
    // Ignore storage access restrictions
  }
}

export const tokenStore = {
  getAccessToken: () => accessToken,
  getRefreshToken: () => readStoredRefreshToken(),
  setTokens: (tokens: Pick<AuthTokenResponse, 'accessToken' | 'refreshToken'>) => {
    accessToken = tokens.accessToken;
    writeStoredRefreshToken(tokens.refreshToken);
  },
  clear: () => {
    accessToken = null;
    writeStoredRefreshToken(null);
  },
  setOnSessionExpired: (cb: ((reason?: 'expired' | 'reuse') => void) | null) => {
    onSessionExpired = cb;
  },
};

function getApiBase(): string {
  const configured = import.meta.env.VITE_API_BASE_URL as string | undefined;
  return (configured ?? '').replace(/\/$/, '') + '/api/v1';
}

async function parseJsonSafe(res: Response): Promise<unknown> {
  const text = await res.text();
  if (!text) return undefined;
  try {
    return JSON.parse(text) as unknown;
  } catch {
    return undefined;
  }
}

function buildApiError(res: Response, body: unknown): BomApiError {
  const retryAfterSeconds = parseRetryAfter(res.headers.get('Retry-After'));
  if (isErrorResponse(body)) {
    return new BomApiError({
      status: res.status,
      code: body.error.code,
      message: body.error.message,
      traceId: body.error.traceId,
      details: body.error.details,
      retryAfterSeconds,
    });
  }
  return new BomApiError({
    status: res.status,
    code: getErrorCodeForStatus(res.status),
    message: res.statusText || 'Request failed.',
    retryAfterSeconds,
  });
}

/**
 * Single-flight refresh mutex: concurrent 401 responses await the exact same
 * rotation call so a rotated token is never sent twice (which would trigger
 * TOKEN_REUSE_DETECTED family revocation on the backend).
 */
export async function refreshAccessToken(): Promise<string | null> {
  if (IS_DEMO_MODE) {
    return tokenStore.getAccessToken() ?? 'demo-access-token';
  }
  if (refreshPromise) return refreshPromise;

  refreshPromise = (async () => {
    const currentRefresh = readStoredRefreshToken();
    if (!currentRefresh) {
      tokenStore.clear();
      return null;
    }

    try {
      // In production with BOM_REFRESH_COOKIE_ENABLED=true, the backend issues an
      // HttpOnly; Secure; SameSite=Strict `bom_refresh` cookie (sessionStorage remains
      // the cross-origin/dev fallback).
      const res = await fetch(`${getApiBase()}/auth/refresh`, {
        method: 'POST',
        credentials: 'same-origin',
        headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
        body: JSON.stringify({ refreshToken: currentRefresh }),
      });

      const body = await parseJsonSafe(res);
      if (!res.ok) {
        const err = buildApiError(res, body);
        tokenStore.clear();
        onSessionExpired?.(err.code === 'TOKEN_REUSE_DETECTED' ? 'reuse' : 'expired');
        return null;
      }

      const tokens = body as AuthTokenResponse;
      tokenStore.setTokens(tokens);
      return tokens.accessToken;
    } catch {
      return null;
    }
  })();

  try {
    return await refreshPromise;
  } finally {
    refreshPromise = null;
  }
}

export interface ApiRequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  body?: unknown;
  query?: Record<string, string | number | boolean | undefined | null>;
  headers?: Record<string, string | undefined>;
  idempotencyKey?: string;
  /** Skip Bearer header and 401 refresh handling (for public/auth endpoints). */
  auth?: boolean;
  signal?: AbortSignal;
}

function buildUrl(path: string, query?: ApiRequestOptions['query']): string {
  const base = `${getApiBase()}${path.startsWith('/') ? path : `/${path}`}`;
  if (!query) return base;
  const params = new URLSearchParams();
  for (const [k, v] of Object.entries(query)) {
    if (v !== undefined && v !== null && v !== '') {
      params.set(k, String(v));
    }
  }
  const qs = params.toString();
  return qs ? `${base}?${qs}` : base;
}

async function executeFetch(path: string, options: ApiRequestOptions, bearer: string | null): Promise<Response> {
  const headers: Record<string, string> = {
    Accept: 'application/json',
  };
  if (options.body !== undefined) {
    headers['Content-Type'] = 'application/json';
  }
  if (bearer) {
    headers['Authorization'] = `Bearer ${bearer}`;
  }
  if (options.idempotencyKey) {
    headers['Idempotency-Key'] = options.idempotencyKey;
  }
  if (options.headers) {
    for (const [k, v] of Object.entries(options.headers)) {
      if (v !== undefined) headers[k] = v;
    }
  }

  return fetch(buildUrl(path, options.query), {
    method: options.method ?? 'GET',
    credentials: 'same-origin',
    headers,
    body: options.body !== undefined ? JSON.stringify(options.body) : undefined,
    signal: options.signal,
  });
}

export async function apiRequest<T>(path: string, options: ApiRequestOptions = {}): Promise<T> {
  if (IS_DEMO_MODE) {
    const { handleDemoRequest } = await import('./demoMode');
    return handleDemoRequest<T>(path, options.method ?? 'GET', options.body, options.query);
  }
  const useAuth = options.auth !== false;
  let token = useAuth ? tokenStore.getAccessToken() : null;

  if (useAuth && !token && readStoredRefreshToken()) {
    token = await refreshAccessToken();
  }

  const res = await executeFetch(path, options, token);

  if (useAuth && res.status === 401 && readStoredRefreshToken()) {
    const rotatedToken = await refreshAccessToken();
    if (rotatedToken) {
      const retryRes = await executeFetch(path, options, rotatedToken);
      if (retryRes.status === 204) return undefined as T;
      const retryBody = await parseJsonSafe(retryRes);
      if (!retryRes.ok) throw buildApiError(retryRes, retryBody);
      return retryBody as T;
    }
    const errBody = await parseJsonSafe(res);
    throw buildApiError(res, errBody);
  }

  if (res.status === 204) {
    return undefined as T;
  }

  const body = await parseJsonSafe(res);
  if (!res.ok) {
    throw buildApiError(res, body);
  }
  return body as T;
}
