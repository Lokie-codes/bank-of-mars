import { afterEach, describe, expect, it, vi } from 'vitest';
import { http, HttpResponse } from 'msw';
import { setupServer } from 'msw/node';
import { apiRequest, tokenStore } from '../client';

const server = setupServer();

afterEach(() => {
  server.resetHandlers();
  server.close();
  tokenStore.clear();
  tokenStore.setOnSessionExpired(null);
});

describe('apiRequest single-flight refresh mutex', () => {
  it('coalesces concurrent 401 responses into exactly one refresh call', async () => {
    let refreshCalls = 0;

    server.listen();
    server.use(
      http.get('/api/v1/accounts', ({ request }) => {
        if (request.headers.get('Authorization') === 'Bearer new-access') {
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
          accessToken: 'new-access',
          refreshToken: 'new-refresh',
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
    expect(tokenStore.getAccessToken()).toBe('new-access');
    expect(tokenStore.getRefreshToken()).toBe('new-refresh');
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
});
