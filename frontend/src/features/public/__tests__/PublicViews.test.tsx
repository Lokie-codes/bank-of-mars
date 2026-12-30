import { afterEach, describe, expect, it } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { http, HttpResponse } from 'msw';
import { setupServer } from 'msw/node';
import { ThemeProvider } from '@/components/layout/ThemeToggle';
import { ToastProvider } from '@/components/ui/Toast';
import { AuthProvider } from '@/features/auth/AuthContext';
import { PublicStatusPage } from '../PublicStatusPage';
import { SharedTrackPage } from '../SharedTrackPage';

const server = setupServer();

afterEach(() => {
  server.resetHandlers();
  server.close();
});

function renderWithProviders(initialPath: string) {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <ThemeProvider>
      <QueryClientProvider client={qc}>
        <ToastProvider>
          <AuthProvider>
            <MemoryRouter initialEntries={[initialPath]}>
              <Routes>
                <Route path="/status" element={<PublicStatusPage />} />
                <Route path="/track/:shareToken" element={<SharedTrackPage />} />
              </Routes>
            </MemoryRouter>
          </AuthProvider>
        </ToastProvider>
      </QueryClientProvider>
    </ThemeProvider>,
  );
}

describe('PublicStatusPage & SharedTrackPage', () => {
  it('renders public status, reconciliation metrics, and conjunction windows', async () => {
    server.listen();
    server.use(
      http.get('/api/v1/status', () =>
        HttpResponse.json({
          linkStatus: 'MORATORIUM',
          queueDepth: 42,
          dlqDepth: 1,
          settlementP95Ms: 185,
          sloWindow: '28d_excl_moratorium',
          reconciliation: {
            status: 'CLEAN',
            asOfMarsMsd: 60842,
            asOfEarthUtc: '2026-12-30T12:00:00Z',
            inFlightM2eMinor: 500000,
            inFlightE2mMinor: 250000,
            unreconciledSuspenseMinor: 0,
            lagSols: 0,
          },
        }),
      ),
      http.get('/api/v1/earth-link/conjunction', () =>
        HttpResponse.json({
          windows: [
            {
              conjunctionAt: '2028-03-21T12:00:00Z',
              moratoriumStart: '2028-03-14T00:00:00Z',
              moratoriumEnd: '2028-03-28T00:00:00Z',
              minSepDeg: 0.72,
              source: 'JPL-DE440',
            },
          ],
        }),
      ),
    );

    renderWithProviders('/status');
    await waitFor(() => {
      expect(screen.getByText('MORATORIUM')).toBeInTheDocument();
      expect(screen.getByText('CLEAN')).toBeInTheDocument();
      expect(screen.getByText('42')).toBeInTheDocument();
      expect(screen.getByText('JPL-DE440')).toBeInTheDocument();
      expect(screen.getByText('0.72°')).toBeInTheDocument();
    });
  });

  it('shows clean error message when shared tracking token returns 404', async () => {
    server.listen();
    server.use(
      http.get('/api/v1/track/bad-token', () =>
        HttpResponse.json({ error: { code: 'NOT_FOUND', message: 'Missing' } }, { status: 404 }),
      ),
    );
    const user = userEvent.setup();
    renderWithProviders('/track/bad-token');

    await waitFor(() => {
      expect(screen.getByRole('alert')).toHaveTextContent(/not found/i);
    });
    expect(user).toBeTruthy();
  });
});
