import { afterEach, describe, expect, it } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter } from 'react-router-dom';
import { http, HttpResponse } from 'msw';
import { setupServer } from 'msw/node';
import { ToastProvider } from '@/components/ui/Toast';
import { TransfersPage } from '../TransfersPage';

const server = setupServer();

afterEach(() => {
  server.resetHandlers();
  server.close();
});

function renderTransfers() {
  const qc = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <MemoryRouter>
      <QueryClientProvider client={qc}>
        <ToastProvider>
          <TransfersPage />
        </ToastProvider>
      </QueryClientProvider>
    </MemoryRouter>,
  );
}

describe('TransfersPage (live API contract via MSW)', () => {
  it('fetches authoritative quote and sends Idempotency-Key on Mars->Earth submit', async () => {
    let capturedIdempotencyKey: string | null = null;
    const accountId = '11111111-1111-4111-8111-111111111111';
    const quoteId = '22222222-2222-4222-8222-222222222222';
    const transferId = '33333333-3333-4333-8333-333333333333';

    server.listen();
    server.use(
      http.get('/api/v1/earth-link/status', () =>
        HttpResponse.json({
          status: 'UP',
          distanceKm: 225000000,
          oneWayLightTimeSeconds: 750,
          roundTripSeconds: 1500,
          queueDepth: 2,
          asOfUtc: '2026-12-30T13:00:00Z',
        }),
      ),
      http.get('/api/v1/accounts', () =>
        HttpResponse.json({
          items: [
            {
              id: accountId,
              accountNumber: 'MARS-0482-M',
              type: 'CHECKING',
              accountClass: 'LIABILITY',
              normalSide: 'CREDIT',
              currency: 'UNI',
              status: 'ACTIVE',
              balanceMinor: 9245018,
            },
          ],
          hasMore: false,
        }),
      ),
      http.get('/api/v1/funding-instruments', () => HttpResponse.json({ items: [] })),
      http.get('/api/v1/transfers', () => HttpResponse.json({ items: [], hasMore: false })),
      http.post('/api/v1/transfers/quote', () =>
        HttpResponse.json(
          {
            quoteId,
            direction: 'MARS_TO_EARTH',
            sourceCurrency: 'UNI',
            targetCurrency: 'USD',
            amountMinor: 250000,
            feeMinor: 150,
            fxRate: '1.00000000',
            settlementMinor: 249850,
            valueDate: '2026-12-30',
            msdValueDate: 60842,
            afterCutoff: false,
            conjunctionActive: false,
            lightTimeSeconds: 750,
            expiresAt: new Date(Date.now() + 15 * 60_000).toISOString(),
          },
          { status: 201 },
        ),
      ),
      http.post('/api/v1/transfers/earth', ({ request }) => {
        capturedIdempotencyKey = request.headers.get('Idempotency-Key');
        return HttpResponse.json(
          {
            id: transferId,
            direction: 'MARS_TO_EARTH',
            status: 'QUEUED_FOR_EARTH',
            fromAccountId: accountId,
            toEarthMasked: 'CH93-****-5295-7',
            amountMinor: 250000,
            feeMinor: 150,
            currency: 'UNI',
            settlementAmountMinor: 249850,
            settlementCurrency: 'USD',
            fxRate: '1.00000000',
            valueDate: '2026-12-30',
            msdValueDate: 60842,
            createdAt: '2026-12-30T13:05:00Z',
          },
          { status: 202 },
        );
      }),
      http.get(`/api/v1/transfers/${transferId}/journey`, () =>
        HttpResponse.json({
          transferId,
          direction: 'MARS_TO_EARTH',
          status: 'QUEUED_FOR_EARTH',
          queuePosition: 1,
          lightTimeSeconds: 750,
          events: [
            {
              state: 'QUEUED_FOR_EARTH',
              observedAtUtc: '2026-12-30T13:05:00Z',
              observedAtMsd: 60842.5,
              planet: 'MARS',
              note: 'Queued for next optical burst.',
            },
          ],
        }),
      ),
    );

    const user = userEvent.setup();
    renderTransfers();

    await waitFor(
      () => {
        const el = screen.getByLabelText(/Recipient Receives/i) as HTMLInputElement;
        expect(el.value).toBe('2,498.50');
      },
      { timeout: 2500 },
    );

    await user.click(screen.getByRole('button', { name: 'Transmit Settlement' }));
    expect(screen.getByRole('dialog')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Confirm & Transmit' }));

    await waitFor(() => {
      expect(capturedIdempotencyKey).toMatch(/^[0-9a-f-]{36}$/i);
    });
  });

  it('shows conjunction warning banner when quote indicates active moratorium', async () => {
    server.listen();
    server.use(
      http.get('/api/v1/earth-link/status', () =>
        HttpResponse.json({
          status: 'MORATORIUM',
          distanceKm: 390000000,
          oneWayLightTimeSeconds: 1300,
          roundTripSeconds: 2600,
          queueDepth: 12,
          asOfUtc: '2026-12-30T13:00:00Z',
        }),
      ),
      http.get('/api/v1/accounts', () =>
        HttpResponse.json({
          items: [
            {
              id: '11111111-1111-4111-8111-111111111111',
              accountNumber: 'MARS-0482-M',
              type: 'CHECKING',
              accountClass: 'LIABILITY',
              normalSide: 'CREDIT',
              currency: 'UNI',
              status: 'ACTIVE',
              balanceMinor: 500000,
            },
          ],
          hasMore: false,
        }),
      ),
      http.get('/api/v1/funding-instruments', () => HttpResponse.json({ items: [] })),
      http.get('/api/v1/transfers', () => HttpResponse.json({ items: [], hasMore: false })),
      http.post('/api/v1/transfers/quote', () =>
        HttpResponse.json(
          {
            quoteId: '22222222-2222-4222-8222-222222222222',
            direction: 'MARS_TO_EARTH',
            sourceCurrency: 'UNI',
            targetCurrency: 'USD',
            amountMinor: 250000,
            feeMinor: 150,
            fxRate: '1.00000000',
            settlementMinor: 249850,
            valueDate: '2026-12-31',
            msdValueDate: 60843,
            afterCutoff: true,
            conjunctionActive: true,
            lightTimeSeconds: 1300,
            expiresAt: new Date(Date.now() + 15 * 60_000).toISOString(),
          },
          { status: 201 },
        ),
      ),
    );

    renderTransfers();
    await waitFor(
      () => {
        expect(screen.getByText('Conjunction window active')).toBeInTheDocument();
        expect(screen.getByText('Post 18:00 MTC cut-off rollover')).toBeInTheDocument();
      },
      { timeout: 2500 },
    );
  });

  it('recovers cleanly from QUOTE_EXPIRED with Refresh Quote action', async () => {
    server.listen();
    server.use(
      http.get('/api/v1/earth-link/status', () =>
        HttpResponse.json({
          status: 'UP',
          distanceKm: 225000000,
          oneWayLightTimeSeconds: 750,
          roundTripSeconds: 1500,
          queueDepth: 0,
          asOfUtc: '2026-12-30T13:00:00Z',
        }),
      ),
      http.get('/api/v1/accounts', () =>
        HttpResponse.json({
          items: [
            {
              id: '11111111-1111-4111-8111-111111111111',
              accountNumber: 'MARS-0482-M',
              type: 'CHECKING',
              accountClass: 'LIABILITY',
              normalSide: 'CREDIT',
              currency: 'UNI',
              status: 'ACTIVE',
              balanceMinor: 500000,
            },
          ],
          hasMore: false,
        }),
      ),
      http.get('/api/v1/funding-instruments', () => HttpResponse.json({ items: [] })),
      http.get('/api/v1/transfers', () => HttpResponse.json({ items: [], hasMore: false })),
      http.post('/api/v1/transfers/quote', () =>
        HttpResponse.json(
          {
            quoteId: '22222222-2222-4222-8222-222222222222',
            direction: 'MARS_TO_EARTH',
            sourceCurrency: 'UNI',
            targetCurrency: 'USD',
            amountMinor: 250000,
            feeMinor: 150,
            fxRate: '1.00000000',
            settlementMinor: 249850,
            valueDate: '2026-12-30',
            msdValueDate: 60842,
            afterCutoff: false,
            conjunctionActive: false,
            lightTimeSeconds: 750,
            expiresAt: '2020-01-01T00:00:00Z', // already expired
          },
          { status: 201 },
        ),
      ),
    );

    renderTransfers();
    await waitFor(
      () => {
        expect(screen.getByText('FX quote expired')).toBeInTheDocument();
        expect(screen.getByRole('button', { name: 'Refresh Quote' })).toBeInTheDocument();
      },
      { timeout: 2500 },
    );
    expect(screen.getByRole('button', { name: 'Transmit Settlement' })).toBeDisabled();
  });
});
