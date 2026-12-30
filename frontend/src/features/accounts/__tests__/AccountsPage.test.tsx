import { afterEach, describe, expect, it } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter } from 'react-router-dom';
import { http, HttpResponse } from 'msw';
import { setupServer } from 'msw/node';
import { ToastProvider } from '@/components/ui/Toast';
import { AccountsPage } from '../AccountsPage';

const server = setupServer();

afterEach(() => {
  server.resetHandlers();
  server.close();
});

function renderAccounts() {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <MemoryRouter>
      <QueryClientProvider client={qc}>
        <ToastProvider>
          <AccountsPage />
        </ToastProvider>
      </QueryClientProvider>
    </MemoryRouter>,
  );
}

describe('AccountsPage', () => {
  it('supports sequence-cursor ledger pagination and adding funding instruments', async () => {
    const accId = '11111111-1111-4111-8111-111111111111';
    const fiItems: Array<{
      id: string;
      kind: 'BANK_ACCOUNT' | 'CARD_TOKEN' | 'PAYROLL_SOURCE';
      maskedDisplay: string;
      currency: 'USD' | 'GBP';
      status: 'ACTIVE' | 'REVOKED';
    }> = [];

    server.listen();
    server.use(
      http.get('/api/v1/accounts', () =>
        HttpResponse.json({
          items: [
            {
              id: accId,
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
      http.get(`/api/v1/accounts/${accId}/ledger`, ({ request }) => {
        const cursor = new URL(request.url).searchParams.get('cursor');
        if (!cursor) {
          return HttpResponse.json({
            items: [
              {
                id: 'e1',
                sequence: 20,
                journalId: 'j1',
                sourceType: 'TRANSFER_IN',
                side: 'CREDIT',
                amountMinor: 10000,
                currency: 'UNI',
                valueDate: '2026-12-30',
                msdValueDate: 60842,
                createdAt: '2026-12-30T10:00:00Z',
              },
            ],
            nextCursor: 'seq-19',
            hasMore: true,
          });
        }
        return HttpResponse.json({
          items: [
            {
              id: 'e2',
              sequence: 19,
              journalId: 'j2',
              sourceType: 'DEPOSIT',
              side: 'CREDIT',
              amountMinor: 490000,
              currency: 'UNI',
              valueDate: '2026-12-29',
              msdValueDate: 60841,
              createdAt: '2026-12-29T10:00:00Z',
            },
          ],
          nextCursor: null,
          hasMore: false,
        });
      }),
      http.get('/api/v1/funding-instruments', () => HttpResponse.json({ items: fiItems })),
      http.post('/api/v1/funding-instruments', async ({ request }) => {
        const body = (await request.json()) as { kind: 'BANK_ACCOUNT'; currency: 'USD' | 'GBP'; externalRefToken: string };
        const created = {
          id: 'fi-1',
          kind: body.kind,
          maskedDisplay: '•••• 9941',
          currency: body.currency,
          status: 'ACTIVE' as const,
        };
        fiItems.push(created);
        return HttpResponse.json(created, { status: 201 });
      }),
    );

    const user = userEvent.setup();
    renderAccounts();

    await waitFor(() => {
      expect(screen.getByText('#20')).toBeInTheDocument();
    });

    await user.click(screen.getByRole('button', { name: 'Load Older Entries' }));
    await waitFor(() => {
      expect(screen.getByText('#19')).toBeInTheDocument();
    });

    await user.click(screen.getByRole('button', { name: /Add Funding Source/i }));
    await user.type(screen.getByLabelText(/External reference token/i), 'tok_earth_bank_zurich_9941');
    await user.click(screen.getByRole('button', { name: 'Register Source' }));

    await waitFor(() => {
      expect(screen.getByText(/•••• 9941 · USD/i)).toBeInTheDocument();
    });
  });
});
