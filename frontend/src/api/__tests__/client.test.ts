import { afterEach, describe, expect, it, vi } from 'vitest';
import { http, HttpResponse } from 'msw';
import { setupServer } from 'msw/node';
import { apiRequest, tokenStore } from '../client';

const server = setupServer();

afterEach(() => {
  vi.restoreAllMocks();
  server.resetHandlers();
  server.close();
  tokenStore.clear();
  tokenStore.setOnSessionExpired(null);
});

describe('apiRequest single-flight refresh mutex', () => {
  it('coalesces concurrent 401 responses into exactly one refresh call and resets mutex', async () => {
    let refreshCalls = 0;
    let currentAccess = 'new-access-1';

    server.listen();
    server.use(
      http.get('/api/v1/accounts', ({ request }) => {
        if (request.headers.get('Authorization') === `Bearer ${currentAccess}`) {
          return HttpResponse.json({ items: [], hasMore: false });
        }
        return HttpResponse.json(
          { error: { code: 'UNAUTHORIZED', message: 'Expired' } },
          { status: 401 },
        );
      }),
      http.post('/api/v1/auth/refresh', async () => {
        refreshCalls += 1;
        await new Promise((r) => setTimeout(r, 30));
        return HttpResponse.json({
          accessToken: currentAccess,
          refreshToken: `new-refresh-${refreshCalls}`,
          tokenType: 'Bearer',
          expiresInSeconds: 900,
        });
      }),
    );

    tokenStore.setTokens({ accessToken: 'expired-access', refreshToken: 'old-refresh-token-1234567890123456' });

    const results = await Promise.all([
      apiRequest('/accounts'),
      apiRequest('/accounts'),
      apiRequest('/accounts'),
      apiRequest('/accounts'),
      apiRequest('/accounts'),
    ]);

    expect(refreshCalls).toBe(1);
    expect(results).toHaveLength(5);
    expect(tokenStore.getAccessToken()).toBe('new-access-1');
    expect(tokenStore.getRefreshToken()).toBe('new-refresh-1');

    // A later 401 must trigger a fresh refresh rather than reusing a settled promise
    currentAccess = 'new-access-2';
    await apiRequest('/accounts');
    expect(refreshCalls).toBe(2);
    expect(tokenStore.getAccessToken()).toBe('new-access-2');
    expect(tokenStore.getRefreshToken()).toBe('new-refresh-2');
  });

  it('clears tokens and triggers reuse callback on TOKEN_REUSE_DETECTED', async () => {
    const expiredSpy = vi.fn();
    tokenStore.setOnSessionExpired(expiredSpy);

    server.listen();
    server.use(
      http.get('/api/v1/accounts', () =>
        HttpResponse.json({ error: { code: 'UNAUTHORIZED' } }, { status: 401 }),
      ),
      http.post('/api/v1/auth/refresh', () =>
        HttpResponse.json(
          { error: { code: 'TOKEN_REUSE_DETECTED', message: 'Family revoked' } },
          { status: 401 },
        ),
      ),
    );

    tokenStore.setTokens({ accessToken: 'stale-access', refreshToken: 'reused-refresh-token-123456789012' });

    await expect(apiRequest('/accounts')).rejects.toMatchObject({ status: 401 });
    expect(tokenStore.getAccessToken()).toBeNull();
    expect(tokenStore.getRefreshToken()).toBeNull();
    expect(expiredSpy).toHaveBeenCalledWith('reuse');
  });

  it('clears tokens and triggers expired callback on non-reuse refresh failure', async () => {
    const expiredSpy = vi.fn();
    tokenStore.setOnSessionExpired(expiredSpy);

    server.listen();
    server.use(
      http.get('/api/v1/accounts', () =>
        HttpResponse.json({ error: { code: 'UNAUTHORIZED' } }, { status: 401 }),
      ),
      http.post('/api/v1/auth/refresh', () =>
        HttpResponse.json(
          { error: { code: 'UNAUTHORIZED', message: 'Expired' } },
          { status: 401 },
        ),
      ),
    );

    tokenStore.setTokens({ accessToken: 'stale-access', refreshToken: 'expired-refresh-token-1234567890' });

    await expect(apiRequest('/accounts')).rejects.toMatchObject({ status: 401 });
    expect(tokenStore.getAccessToken()).toBeNull();
    expect(tokenStore.getRefreshToken()).toBeNull();
    expect(expiredSpy).toHaveBeenCalledWith('expired');
  });

  it('sends credentials same-origin on both API and refresh fetch calls', async () => {
    server.listen();
    const fetchSpy = vi.spyOn(globalThis, 'fetch');

    server.use(
      http.get('/api/v1/accounts', ({ request }) => {
        if (request.headers.get('Authorization') === 'Bearer refreshed-access') {
          return HttpResponse.json({ items: [], hasMore: false });
        }
        return HttpResponse.json({ error: { code: 'UNAUTHORIZED' } }, { status: 401 });
      }),
      http.post('/api/v1/auth/refresh', () =>
        HttpResponse.json({
          accessToken: 'refreshed-access',
          refreshToken: 'refreshed-refresh',
          tokenType: 'Bearer',
          expiresInSeconds: 900,
        }),
      ),
    );

    tokenStore.setTokens({ accessToken: 'expired', refreshToken: 'refresh-123' });
    await apiRequest('/accounts');

    expect(fetchSpy).toHaveBeenCalledTimes(3);
    for (const [, init] of fetchSpy.mock.calls) {
      expect(init?.credentials).toBe('same-origin');
    }
  });

  it('skips Authorization and refresh when auth is false and handles 204/query/idempotency', async () => {
    let refreshCalls = 0;
    let seenUrl = '';
    let seenAuth: string | null = null;
    let seenIdem: string | null = null;

    server.listen();
    server.use(
      http.post('/api/v1/auth/refresh', () => {
        refreshCalls += 1;
        return HttpResponse.json({}, { status: 500 });
      }),
      http.get('/api/v1/public', ({ request }) => {
        seenUrl = request.url;
        seenAuth = request.headers.get('Authorization');
        return HttpResponse.json({ error: { code: 'UNAUTHORIZED' } }, { status: 401 });
      }),
      http.post('/api/v1/transfers/cancel', ({ request }) => {
        seenIdem = request.headers.get('Idempotency-Key');
        return new HttpResponse(null, { status: 204 });
      }),
    );

    tokenStore.setTokens({ accessToken: 'secret', refreshToken: 'refresh-123' });

    await expect(
      apiRequest('/public', {
        auth: false,
        query: { status: 'ACTIVE', empty: '', skip: undefined, nothing: null },
      }),
    ).rejects.toMatchObject({ status: 401 });
    expect(refreshCalls).toBe(0);
    expect(seenAuth).toBeNull();
    expect(seenUrl).toContain('/api/v1/public?status=ACTIVE');
    expect(seenUrl).not.toContain('empty');
    expect(seenUrl).not.toContain('skip');
    expect(seenUrl).not.toContain('nothing');

    const res204 = await apiRequest('/transfers/cancel', {
      method: 'POST',
      idempotencyKey: 'idem-key-001',
    });
    expect(res204).toBeUndefined();
    expect(seenIdem).toBe('idem-key-001');
  });
});
