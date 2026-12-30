import { useEffect } from 'react';
import { createBrowserRouter, Navigate, Outlet, useLocation } from 'react-router-dom';
import { AppShell } from '@/components/layout/AppShell';
import { RequireAuth } from '@/features/auth/RequireAuth';
import { LoginPage } from '@/features/auth/LoginPage';
import { RegisterPage } from '@/features/auth/RegisterPage';
import { OverviewPage } from '@/features/overview/OverviewPage';
import { AccountsPage } from '@/features/accounts/AccountsPage';
import { TransfersPage } from '@/features/transfers/TransfersPage';
import { BondsPage } from '@/features/bonds/BondsPage';
import { CardsPage } from '@/features/cards/CardsPage';
import { PublicStatusPage } from '@/features/public/PublicStatusPage';
import { SharedTrackPage } from '@/features/public/SharedTrackPage';

function TitleSync() {
  const { pathname } = useLocation();
  useEffect(() => {
    const map: Record<string, string> = {
      '/': 'Account & Balance Overview — Bank of Mars',
      '/transfers': 'Earth–Mars Transfers & FX — Bank of Mars',
      '/bonds': 'Colony Bonds & Investments — Bank of Mars',
      '/cards': 'Cards & Credit Controls — Bank of Mars',
      '/accounts': 'Accounts & Ledger — Bank of Mars',
      '/status': 'Network Status — Bank of Mars',
      '/login': 'Sign In — Bank of Mars',
      '/register': 'Register — Bank of Mars',
    };
    document.title = map[pathname] ?? 'Bank of Mars — Sovereign Interplanetary Banking';
  }, [pathname]);
  return <Outlet />;
}

function AuthenticatedLayout() {
  return (
    <RequireAuth>
      <AppShell>
        <Outlet />
      </AppShell>
    </RequireAuth>
  );
}

export const router = createBrowserRouter([
  {
    element: <TitleSync />,
    children: [
      { path: '/login', element: <LoginPage /> },
      { path: '/register', element: <RegisterPage /> },
      { path: '/status', element: <PublicStatusPage /> },
      { path: '/track/:shareToken', element: <SharedTrackPage /> },
      {
        element: <AuthenticatedLayout />,
        children: [
          { path: '/', element: <OverviewPage /> },
          { path: '/accounts', element: <AccountsPage /> },
          { path: '/transfers', element: <TransfersPage /> },
          { path: '/bonds', element: <BondsPage /> },
          { path: '/cards', element: <CardsPage /> },
        ],
      },
      { path: '*', element: <Navigate to="/" replace /> },
    ],
  },
]);
