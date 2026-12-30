import { useState, type ReactNode } from 'react';
import { NavLink, useLocation, useNavigate } from 'react-router-dom';
import {
  Activity,
  ArrowLeftRight,
  CreditCard,
  Landmark,
  LogOut,
  Menu,
  TrendingUp,
  Wallet,
} from 'lucide-react';
import { cn } from '@/lib/cn';
import { Drawer } from '@/components/ui/Drawer';
import { AlertBanner } from '@/components/ui/AlertBanner';
import { MarsCrest } from './MarsCrest';
import { ThemeToggle } from './ThemeToggle';
import { useAuth } from '@/features/auth/AuthContext';
import { IS_DEMO_MODE } from '@/api/demoFlag';
import { useDualPlanetTime, useEarthLinkStatus } from '@/features/telemetry/hooks';
import { NotificationsPopover } from '@/features/notifications/NotificationsPopover';
import { formatDurationCompact, formatUtcDateTime } from '@/lib/marsTime';

interface NavEntry {
  to: string;
  label: string;
  icon: typeof Landmark;
  preview?: boolean;
  end?: boolean;
}

const PRIMARY_NAV: NavEntry[] = [
  { to: '/', label: 'Overview', icon: Landmark, end: true },
  { to: '/transfers', label: 'Earth–Mars FX', icon: ArrowLeftRight },
  { to: '/bonds', label: 'Colony Bonds', icon: TrendingUp, preview: true },
  { to: '/cards', label: 'Cards & Credit', icon: CreditCard, preview: true },
];

const SECONDARY_NAV: NavEntry[] = [
  { to: '/accounts', label: 'Accounts & Funding', icon: Wallet },
  { to: '/status', label: 'Network Status', icon: Activity },
];

function getPageTitle(pathname: string): string {
  if (pathname === '/') return 'Account & Balance Overview';
  if (pathname.startsWith('/transfers')) return 'Earth–Mars Transfers & FX';
  if (pathname.startsWith('/bonds')) return 'Colony Bonds & Investments';
  if (pathname.startsWith('/cards')) return 'Cards & Credit Controls';
  if (pathname.startsWith('/accounts')) return 'Accounts & Ledger';
  if (pathname.startsWith('/status')) return 'Network & Conjunction Status';
  return 'Bank of Mars';
}

function getInitials(email?: string): string {
  if (!email) return 'BM';
  const local = email.split('@')[0] ?? 'BM';
  const parts = local.split(/[._-]/).filter(Boolean);
  if (parts.length >= 2) {
    return `${parts[0]?.[0] ?? ''}${parts[1]?.[0] ?? ''}`.toUpperCase();
  }
  return local.slice(0, 2).toUpperCase();
}

function RailContent({ onNavigate }: { onNavigate?: () => void }) {
  const { user, logout } = useAuth();
  const navigate = useNavigate();

  async function handleLogout() {
    await logout();
    onNavigate?.();
    navigate('/login');
  }

  const residenceLabel = user
    ? user.colonyCode
      ? `${user.colonyCode} · ${user.residence}`
      : user.residence
    : 'Guest';

  return (
    <div className="flex h-full flex-col justify-between bg-surface-lowest">
      <div className="flex flex-col gap-8 p-6">
        <div className="flex items-center gap-3">
          <MarsCrest className="h-8 w-8 shrink-0" />
          <div className="flex flex-col min-w-0">
            <span className="font-headline text-title-md text-on-surface tracking-tight truncate">
              Bank of Mars
            </span>
            <span className="font-mono text-mono-sm text-on-surface-variant whitespace-nowrap">
              EST. 2049 · ARES
            </span>
          </div>
        </div>

        <nav aria-label="Primary" className="flex flex-col gap-1.5">
          {PRIMARY_NAV.map((item) => {
            const Icon = item.icon;
            return (
              <NavLink
                key={item.to}
                to={item.to}
                end={item.end}
                onClick={onNavigate}
                className={({ isActive }) =>
                  cn(
                    'flex items-center justify-between gap-2 rounded-sm border px-3.5 py-2.5 font-label text-label-lg transition-colors duration-state-change bom-focus',
                    isActive
                      ? 'bg-surface-container text-primary border-outline-variant'
                      : 'border-transparent text-on-surface-variant hover:bg-surface-low hover:text-on-surface',
                  )
                }
              >
                <span className="flex items-center gap-3 min-w-0">
                  <Icon className="h-[18px] w-[18px] shrink-0" aria-hidden="true" />
                  <span className="truncate">{item.label}</span>
                </span>
                {item.preview ? (
                  <span className="font-mono text-[10px] uppercase tracking-wider text-on-surface-variant/80">
                    SIM
                  </span>
                ) : null}
              </NavLink>
            );
          })}
        </nav>

        <div className="border-t border-outline-variant pt-5">
          <p className="px-3.5 pb-2 font-label text-label-sm uppercase tracking-wider text-on-surface-variant">
            Infrastructure
          </p>
          <nav aria-label="Secondary" className="flex flex-col gap-1">
            {SECONDARY_NAV.map((item) => {
              const Icon = item.icon;
              return (
                <NavLink
                  key={item.to}
                  to={item.to}
                  onClick={onNavigate}
                  className={({ isActive }) =>
                    cn(
                      'flex items-center gap-3 rounded-sm border px-3.5 py-2 font-label text-label-sm transition-colors duration-state-change bom-focus',
                      isActive
                        ? 'bg-surface-container text-primary border-outline-variant'
                        : 'border-transparent text-on-surface-variant hover:bg-surface-low hover:text-on-surface',
                    )
                  }
                >
                  <Icon className="h-4 w-4 shrink-0" aria-hidden="true" />
                  <span className="truncate">{item.label}</span>
                </NavLink>
              );
            })}
          </nav>
        </div>
      </div>

      <div className="border-t border-outline-variant p-5 flex flex-col gap-3">
        <div className="flex items-center gap-3 min-w-0">
          <div className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full border border-outline-variant bg-surface-container-high font-mono text-mono-sm text-primary">
            {getInitials(user?.email)}
          </div>
          <div className="flex flex-col min-w-0">
            <span className="font-label text-label-lg text-on-surface truncate">
              {user?.email ?? 'Colonist'}
            </span>
            <span className="font-mono text-mono-sm text-on-surface-variant whitespace-nowrap truncate">
              {residenceLabel} · #{user ? user.userId.slice(0, 6).toUpperCase() : '------'}
            </span>
          </div>
        </div>
        <button
          type="button"
          onClick={handleLogout}
          className="inline-flex w-full items-center justify-center gap-2 rounded-sm border border-outline-variant bg-surface-container px-3 py-1.5 font-mono text-mono-sm text-on-surface-variant hover:bg-surface-container-high hover:text-on-surface transition-colors duration-state-change cursor-pointer bom-focus"
        >
          <LogOut className="h-3.5 w-3.5" aria-hidden="true" />
          <span>SIGN OUT</span>
        </button>
      </div>
    </div>
  );
}

export function AppShell({ children }: { children: ReactNode }) {
  const [mobileNavOpen, setMobileNavOpen] = useState(false);
  const location = useLocation();
  const title = getPageTitle(location.pathname);

  const time = useDualPlanetTime();
  const link = useEarthLinkStatus();

  const linkState = link.data?.status;
  const dotClass =
    linkState === 'UP'
      ? 'bg-success'
      : linkState === 'MORATORIUM'
        ? 'bg-error'
        : 'bg-warning';

  const relayLabel = link.data
    ? linkState === 'MORATORIUM'
      ? 'MORATORIUM'
      : `EARTH RELAY: ${formatDurationCompact(link.data.oneWayLightTimeSeconds)}`
    : link.isError
      ? 'RELAY OFFLINE'
      : 'RELAY SYNC…';

  const colonyTooltip = Object.entries(time.colonies)
    .map(([code, lmst]) => `${code}: ${lmst}`)
    .join(' · ');

  return (
    <div className="flex min-h-dvh bg-surface text-on-surface">
      {/* Desktop Sticky Rail */}
      <aside className="hidden w-64 shrink-0 border-r border-outline-variant bg-surface-lowest lg:sticky lg:top-0 lg:block lg:h-screen">
        <RailContent />
      </aside>

      {/* Mobile Nav Drawer */}
      <Drawer
        open={mobileNavOpen}
        onClose={() => setMobileNavOpen(false)}
        title="Bank of Mars"
        subtitle="EST. 2049 · ARES"
        side="left"
        widthClass="max-w-xs"
      >
        <div className="-m-6 min-h-[calc(100%+3rem)] pb-[env(safe-area-inset-bottom)]">
          <RailContent onNavigate={() => setMobileNavOpen(false)} />
        </div>
      </Drawer>

      <div className="flex min-w-0 flex-1 flex-col">
        <header className="sticky top-0 z-30 flex min-h-14 items-center justify-between gap-2 border-b border-outline-variant bg-surface-low px-[max(0.75rem,env(safe-area-inset-left))] pr-[max(0.75rem,env(safe-area-inset-right))] pt-[max(0.5rem,env(safe-area-inset-top))] pb-2 sm:gap-3 sm:px-8">
          <div className="flex min-w-0 items-center gap-2 sm:gap-3">
            <button
              type="button"
              onClick={() => setMobileNavOpen(true)}
              aria-label="Open navigation menu"
              className="inline-flex min-h-11 min-w-11 shrink-0 items-center justify-center rounded-sm border border-outline-variant bg-surface-container text-on-surface hover:bg-surface-container-high lg:hidden cursor-pointer bom-focus"
            >
              <Menu className="h-4 w-4" aria-hidden="true" />
            </button>
            <span className="truncate font-title text-title-md text-on-surface">{title}</span>
            {IS_DEMO_MODE ? (
              <span className="hidden whitespace-nowrap rounded-sm border border-warning bg-surface-container px-2 py-0.5 font-mono text-[10px] uppercase tracking-wider text-warning-text md:inline">
                DEMO · SIMULATED CORE
              </span>
            ) : null}
          </div>

          <div className="flex shrink-0 items-center gap-2 sm:gap-4">
            <span
              className="hidden font-mono text-mono-sm tabular-nums text-on-surface-variant whitespace-nowrap xl:inline"
              title={
                time.live
                  ? `UTC ${formatUtcDateTime(time.live.utcIso)}${colonyTooltip ? ` · ${colonyTooltip}` : ''}`
                  : undefined
              }
            >
              {time.live ? `${time.live.solDisplay} · ${time.live.mtc.slice(0, 5)} MTC` : 'MSD SYNC…'}
            </span>

            <div className="flex items-center gap-1.5 whitespace-nowrap sm:gap-2" aria-live="polite">
              <span className={cn('h-2 w-2 rounded-full shrink-0', dotClass)} aria-hidden="true" />
              <span
                className={cn(
                  'hidden font-mono text-mono-sm tabular-nums sm:inline',
                  linkState === 'MORATORIUM' ? 'text-error' : 'text-on-surface',
                )}
              >
                {relayLabel}
              </span>
              <span
                className={cn(
                  'font-mono text-[11px] tabular-nums sm:hidden',
                  linkState === 'MORATORIUM' ? 'text-error' : 'text-on-surface',
                )}
              >
                {link.data
                  ? linkState === 'MORATORIUM'
                    ? 'HALT'
                    : formatDurationCompact(link.data.oneWayLightTimeSeconds)
                  : '…'}
              </span>
            </div>

            <NotificationsPopover />
            <ThemeToggle />
          </div>
        </header>

        {linkState === 'MORATORIUM' ? (
          <div className="px-4 pt-4 sm:px-8">
            <AlertBanner tone="error" title="Solar Conjunction Uplink Moratorium Active">
              Earth–Mars settlements are safely queued ({link.data?.queueDepth ?? 0} in queue)
              {link.data?.moratoriumEndsAt
                ? ` until approximately ${formatUtcDateTime(link.data.moratoriumEndsAt)}.`
                : '.'}{' '}
              Local Mars-to-Mars transfers continue settling instantly.
            </AlertBanner>
          </div>
        ) : null}

        <main className="mx-auto flex w-full max-w-6xl flex-1 flex-col gap-6 p-4 pb-[calc(5rem+env(safe-area-inset-bottom))] sm:gap-8 sm:p-8 lg:pb-8">
          {children}
        </main>

        {/* Mobile Bottom Thumb Navigation */}
        <nav
          aria-label="Mobile navigation"
          className="fixed inset-x-0 bottom-0 z-30 grid grid-cols-4 border-t border-outline-variant bg-surface-lowest pb-[env(safe-area-inset-bottom)] lg:hidden"
        >
          {PRIMARY_NAV.map((item) => {
            const Icon = item.icon;
            const shortLabel =
              item.to === '/transfers'
                ? 'FX'
                : item.to === '/bonds'
                  ? 'Bonds'
                  : item.to === '/cards'
                    ? 'Cards'
                    : 'Overview';
            return (
              <NavLink
                key={item.to}
                to={item.to}
                end={item.end}
                className={({ isActive }) =>
                  cn(
                    'flex min-h-14 flex-col items-center justify-center gap-1 px-1 py-1.5 font-label text-[11px] transition-colors duration-state-change bom-focus',
                    isActive
                      ? 'text-primary'
                      : 'text-on-surface-variant hover:text-on-surface',
                  )
                }
              >
                <Icon className="h-[18px] w-[18px] shrink-0" aria-hidden="true" />
                <span className="truncate">{shortLabel}</span>
              </NavLink>
            );
          })}
        </nav>
      </div>
    </div>
  );
}
