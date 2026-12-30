import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import { RequireAuth, RequireRole } from '../RequireAuth';
import type { CurrentUser } from '@/api/types';

const mockUseAuth = vi.fn();

vi.mock('../AuthContext', () => ({
  useAuth: () => mockUseAuth(),
}));

function LoginProbe() {
  const location = useLocation();
  const from = (location.state as { from?: string } | null)?.from ?? 'none';
  return <div>LOGIN_PAGE from={from}</div>;
}

function makeUser(roles: string[]): CurrentUser {
  return {
    userId: 'aaaa1111-1111-4111-8111-111111111111',
    email: 'aria.vance@gale.mars',
    roles,
    residence: 'MARS',
    colonyCode: 'GALE',
    status: 'ACTIVE',
  };
}

describe('RequireAuth', () => {
  it('renders loading skeleton while auth bootstrap is pending', () => {
    mockUseAuth.mockReturnValue({
      user: null,
      isLoading: true,
      hasRole: () => false,
    });

    render(
      <MemoryRouter initialEntries={['/accounts']}>
        <Routes>
          <Route
            path="/accounts"
            element={
              <RequireAuth>
                <div>PROTECTED</div>
              </RequireAuth>
            }
          />
        </Routes>
      </MemoryRouter>,
    );

    expect(screen.queryByText('PROTECTED')).not.toBeInTheDocument();
    expect(screen.queryByText(/LOGIN_PAGE/)).not.toBeInTheDocument();
  });

  it('redirects unauthenticated visitors to /login preserving state.from', () => {
    mockUseAuth.mockReturnValue({
      user: null,
      isLoading: false,
      hasRole: () => false,
    });

    render(
      <MemoryRouter initialEntries={['/transfers']}>
        <Routes>
          <Route path="/login" element={<LoginProbe />} />
          <Route
            path="/transfers"
            element={
              <RequireAuth>
                <div>PROTECTED</div>
              </RequireAuth>
            }
          />
        </Routes>
      </MemoryRouter>,
    );

    expect(screen.getByText('LOGIN_PAGE from=/transfers')).toBeInTheDocument();
  });

  it('renders protected content when authenticated', () => {
    mockUseAuth.mockReturnValue({
      user: makeUser(['CUSTOMER']),
      isLoading: false,
      hasRole: (role: string) => role === 'CUSTOMER',
    });

    render(
      <MemoryRouter initialEntries={['/accounts']}>
        <Routes>
          <Route
            path="/accounts"
            element={
              <RequireAuth>
                <div>PROTECTED_CONTENT</div>
              </RequireAuth>
            }
          />
        </Routes>
      </MemoryRouter>,
    );

    expect(screen.getByText('PROTECTED_CONTENT')).toBeInTheDocument();
  });
});

describe('RequireRole', () => {
  it('allows access when the user holds any required role', () => {
    const user = makeUser(['OPS']);
    mockUseAuth.mockReturnValue({
      user,
      isLoading: false,
      hasRole: (role: string) => user.roles.includes(role),
    });

    render(
      <MemoryRouter initialEntries={['/admin']}>
        <Routes>
          <Route path="/" element={<div>HOME</div>} />
          <Route
            path="/admin"
            element={
              <RequireRole roles={['ADMIN', 'OPS']}>
                <div>OPS_CONSOLE</div>
              </RequireRole>
            }
          />
        </Routes>
      </MemoryRouter>,
    );

    expect(screen.getByText('OPS_CONSOLE')).toBeInTheDocument();
  });

  it('redirects to / when the user lacks the required role', () => {
    const user = makeUser(['CUSTOMER']);
    mockUseAuth.mockReturnValue({
      user,
      isLoading: false,
      hasRole: (role: string) => user.roles.includes(role),
    });

    render(
      <MemoryRouter initialEntries={['/admin']}>
        <Routes>
          <Route path="/" element={<div>HOME</div>} />
          <Route
            path="/admin"
            element={
              <RequireRole roles={['ADMIN', 'OPS']}>
                <div>OPS_CONSOLE</div>
              </RequireRole>
            }
          />
        </Routes>
      </MemoryRouter>,
    );

    expect(screen.getByText('HOME')).toBeInTheDocument();
    expect(screen.queryByText('OPS_CONSOLE')).not.toBeInTheDocument();
  });

  it('redirects to / when unauthenticated', () => {
    mockUseAuth.mockReturnValue({
      user: null,
      isLoading: false,
      hasRole: () => false,
    });

    render(
      <MemoryRouter initialEntries={['/admin']}>
        <Routes>
          <Route path="/" element={<div>HOME</div>} />
          <Route
            path="/admin"
            element={
              <RequireRole roles={['ADMIN']}>
                <div>OPS_CONSOLE</div>
              </RequireRole>
            }
          />
        </Routes>
      </MemoryRouter>,
    );

    expect(screen.getByText('HOME')).toBeInTheDocument();
  });
});
