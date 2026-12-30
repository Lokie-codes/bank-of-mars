import { afterEach, describe, expect, it } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter } from 'react-router-dom';
import { http, HttpResponse } from 'msw';
import { setupServer } from 'msw/node';
import { ToastProvider } from '@/components/ui/Toast';
import { OverviewPage } from '../OverviewPage';

const server = setupServer();

afterEach(() => {
  server.resetHandlers();
  server.close();
});

function renderOverview() {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <MemoryRouter>
      <QueryClientProvider client={qc}>
        <ToastProvider>
          <OverviewPage />
        </ToastProvider>
      </QueryClientProvider>
    </MemoryRouter>,
  );
}

describe('OverviewPage', () => {
  it('computes exact MRS net worth across accounts and opens Journey Drawer on row click', async () => {
    const mrsAccId = '11111111-1111-4111-8111-111111111111';
    const gbpAccId = '22222222-2222-4222-8222-222222222222';
    const txId = '33333333-3333-4333-8333-333333333333';

    server.listen();
    server.use(
      http.get('/api/v1/accounts', () =>
        HttpResponse.json({
          items: [
            {
              id: mrsAccId,
              accountNumber: 'MARS-0482-M',
              type: 'CHECKING',
              accountClass: 'LIABILITY',
              normalSide: 'CREDIT',
              currency: 'MRS',
              status: 'ACTIVE',
              balanceMinor: 1000000, // 10,000.00 MRS
            },
            {
              id: gbpAccId,
              accountNumber: 'EARTH-0482-G',
              type: 'SAVINGS',
              accountClass: 'LIABILITY',
              normalSide: 'CREDIT',
              currency: 'GBP',
              status: 'ACTIVE',
              balanceMinor: 100000, // 1,000.00 GBP -> 1,270.00 MRS
            },
          ],
          hasMore: false,
        }),
      ),
      http.get('/api/v1/transfers', () =>
        HttpResponse.json({
          items: [
            {
              id: txId,
              direction: 'MARS_TO_EARTH',
              status: 'IN_TRANSIT',
              fromAccountId: mrsAccId,
              toEarthMasked: 'CH93-****-5295-7',
              amountMinor: 145000,
              feeMinor: 150,
              currency: 'MRS',
              settlementAmountMinor: 144850,
              settlementCurrency: 'USD',
              fxRate: '1.00000000',
              valueDate: '2026-12-30',
              msdValueDate: 60842,
              eta: {
                earthUtc: '2026-12-30T14:22:00Z',
                marsMsd: 60842.6,
                marsMtc: '14:22:00',
                confidence: 'HIGH',
              },
              createdAt: '2026-12-30T13:00:00Z',
            },
          ],
          hasMore: false,
        }),
      ),
      http.get(`/api/v1/transfers/${txId}/journey`, () =>
        HttpResponse.json({
          transferId: txId,
          direction: 'MARS_TO_EARTH',
          status: 'IN_TRANSIT',
          queuePosition: 1,
          lightTimeSeconds: 862,
          events: [
            {
              state: 'IN_TRANSIT',
              observedAtUtc: '2026-12-30T13:05:00Z',
              observedAtMsd: 60842.5,
              planet: 'MARS',
              note: 'Dispatched via Phobos Relay B.',
            },
          ],
        }),
      ),
    );

    const user = userEvent.setup();
    renderOverview();

    // 10,000.00 + 1,270.00 = 11,270.00 MRS
    await waitFor(() => {
      expect(screen.getByRole('heading', { name: '11,270.00 MRS' })).toBeInTheDocument();
    });
    expect(screen.getByText('≈ $11,270.00 USD')).toBeInTheDocument();

    // Click item in Light-Delay Queue to open Journey Drawer
    const queueButtons = screen.getAllByText('CH93-****-5295-7');
    await user.click(queueButtons[0]!);

    await waitFor(() => {
      expect(screen.getByRole('dialog')).toBeInTheDocument();
      expect(screen.getByText('Dispatched via Phobos Relay B.')).toBeInTheDocument();
    });
  });
});
