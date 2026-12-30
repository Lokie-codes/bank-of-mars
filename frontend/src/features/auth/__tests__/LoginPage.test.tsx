import { afterEach, describe, expect, it } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { http, HttpResponse } from 'msw';
import { setupServer } from 'msw/node';
import { ThemeProvider } from '@/components/layout/ThemeToggle';
import { ToastProvider } from '@/components/ui/Toast';
import { AuthProvider } from '../AuthContext';
import { LoginPage } from '../LoginPage';

const server = setupServer();

afterEach(() => {
  server.resetHandlers();
  server.close();
});

function renderLogin() {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <ThemeProvider>
      <QueryClientProvider client={qc}>
        <ToastProvider>
          <AuthProvider>
            <MemoryRouter initialEntries={['/login']}>
              <Routes>
                <Route path="/login" element={<LoginPage />} />
                <Route path="/" element={<div>VAULT_HOME</div>} />
              </Routes>
            </MemoryRouter>
          </AuthProvider>
        </ToastProvider>
      </QueryClientProvider>
    </ThemeProvider>,
  );
}

describe('LoginPage', () => {
  it('shows lockout countdown banner and disables submit on 423 ACCOUNT_LOCKED', async () => {
    server.listen();
    server.use(
      http.post('/api/v1/auth/login', () =>
        HttpResponse.json(
          { error: { code: 'ACCOUNT_LOCKED', message: 'Locked', traceId: 'tr-lock-1' } },
          { status: 423, headers: { 'Retry-After': '30' } },
        ),
      ),
    );

    const user = userEvent.setup();
    renderLogin();

    await user.type(screen.getByLabelText(/Email address/i), 'aria.vance@gale.mars');
    await user.type(screen.getByLabelText(/Password/i), 'wrong-password');
    await user.click(screen.getByRole('button', { name: /Access Sovereign Vault/i }));

    await waitFor(() => {
      expect(screen.getByRole('alert')).toHaveTextContent(/temporarily locked/i);
    });
    expect(screen.getByText(/Trace: tr-lock-1/i)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Locked \(30s\)|Locked \(29s\)/i })).toBeDisabled();
  });

  it('authenticates, loads /auth/me, and navigates to vault home', async () => {
    server.listen();
    server.use(
      http.post('/api/v1/auth/login', () =>
        HttpResponse.json({
          accessToken: 'jwt-valid',
          refreshToken: 'refresh-token-valid-1234567890123456',
          tokenType: 'Bearer',
          expiresInSeconds: 900,
        }),
      ),
      http.get('/api/v1/auth/me', () =>
        HttpResponse.json({
          userId: 'aaaa1111-1111-4111-8111-111111111111',
          email: 'aria.vance@gale.mars',
          roles: ['CUSTOMER'],
          residence: 'MARS',
          colonyCode: 'GALE',
          status: 'ACTIVE',
        }),
      ),
    );

    const user = userEvent.setup();
    renderLogin();

    await user.type(screen.getByLabelText(/Email address/i), 'aria.vance@gale.mars');
    await user.type(screen.getByLabelText(/Password/i), 'MarsDemoPass!2026');
    await user.click(screen.getByRole('button', { name: /Access Sovereign Vault/i }));

    await waitFor(() => {
      expect(screen.getByText('VAULT_HOME')).toBeInTheDocument();
    });
  });
});
