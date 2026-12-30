import { Link } from 'react-router-dom';
import { RefreshCw } from 'lucide-react';
import { Card } from '@/components/ui/Card';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { AlertBanner } from '@/components/ui/AlertBanner';
import { Skeleton } from '@/components/ui/Misc';
import { Table, TableBody, TableContainer, TableHead, Td, Th, Tr } from '@/components/ui/Table';
import { MarsCrest } from '@/components/layout/MarsCrest';
import { ThemeToggle } from '@/components/layout/ThemeToggle';
import { useConjunctionWindows, usePublicStatus } from '@/features/telemetry/hooks';
import { formatMinor } from '@/lib/money';
import { formatUtcDateTime } from '@/lib/marsTime';
import { useAuth } from '@/features/auth/AuthContext';

export function PublicStatusPage() {
  const { user } = useAuth();
  const status = usePublicStatus();
  const conjunctions = useConjunctionWindows();

  const linkTone =
    status.data?.linkStatus === 'UP'
      ? 'success'
      : status.data?.linkStatus === 'MORATORIUM'
        ? 'error'
        : 'warning';

  const reconTone =
    status.data?.reconciliation.status === 'CLEAN'
      ? 'success'
      : status.data?.reconciliation.status === 'BREAK_DETECTED'
        ? 'error'
        : 'warning';

  return (
    <div className="flex min-h-screen flex-col bg-surface text-on-surface">
      <header className="flex h-14 items-center justify-between border-b border-outline-variant bg-surface-low px-6">
        <Link to="/" className="flex items-center gap-3 bom-focus rounded-sm">
          <MarsCrest className="h-7 w-7" />
          <span className="font-headline text-title-md text-on-surface">Bank of Mars</span>
        </Link>
        <div className="flex items-center gap-4">
          <Link
            to={user ? '/' : '/login'}
            className="font-mono text-mono-sm text-primary hover:underline bom-focus rounded-sm px-1"
          >
            {user ? 'RETURN TO VAULT' : 'SIGN IN'}
          </Link>
          <ThemeToggle />
        </div>
      </header>

      <main className="mx-auto flex w-full max-w-5xl flex-1 flex-col gap-8 p-6 sm:p-8">
        <div className="flex flex-wrap items-end justify-between gap-4">
          <div className="flex flex-col gap-1">
            <span className="font-label text-label-sm uppercase tracking-wider text-on-surface-variant">
              Public Verification Feed
            </span>
            <h1 className="font-headline text-headline-lg text-on-surface">
              Deep-Space Link &amp; Bilateral Reconciliation
            </h1>
          </div>
          <Button
            variant="secondary"
            size="sm"
            onClick={() => {
              void status.refetch();
              void conjunctions.refetch();
            }}
          >
            <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
            <span>Refresh</span>
          </Button>
        </div>

        {status.isLoading ? (
          <Skeleton className="h-32 w-full" />
        ) : status.isError || !status.data ? (
          <AlertBanner tone="error">Unable to fetch public network status right now.</AlertBanner>
        ) : (
          <>
            <Card className="grid grid-cols-1 gap-6 md:grid-cols-4">
              <div className="flex flex-col gap-2">
                <span className="font-label text-label-sm uppercase tracking-wider text-on-surface-variant">
                  Earth Link
                </span>
                <Badge tone={linkTone} className="w-fit">
                  {status.data.linkStatus}
                </Badge>
              </div>
              <div className="flex flex-col gap-1">
                <span className="font-label text-label-sm uppercase tracking-wider text-on-surface-variant">
                  Queue Depth
                </span>
                <span className="font-mono text-mono-lg tabular-nums text-on-surface">
                  {status.data.queueDepth}
                </span>
                {status.data.dlqDepth !== undefined ? (
                  <span className="font-mono text-mono-sm text-on-surface-variant">
                    DLQ: {status.data.dlqDepth}
                  </span>
                ) : null}
              </div>
              <div className="flex flex-col gap-1">
                <span className="font-label text-label-sm uppercase tracking-wider text-on-surface-variant">
                  Settlement p95
                </span>
                <span className="font-mono text-mono-lg tabular-nums text-on-surface">
                  {status.data.settlementP95Ms !== null ? `${status.data.settlementP95Ms} ms` : '—'}
                </span>
                <span className="font-mono text-mono-sm text-on-surface-variant">
                  {status.data.sloWindow}
                </span>
              </div>
              <div className="flex flex-col gap-2">
                <span className="font-label text-label-sm uppercase tracking-wider text-on-surface-variant">
                  Reconciliation
                </span>
                <Badge tone={reconTone} className="w-fit">
                  {status.data.reconciliation.status.replaceAll('_', ' ')}
                </Badge>
              </div>
            </Card>

            <Card className="grid grid-cols-1 gap-6 md:grid-cols-3">
              <div className="flex flex-col gap-1">
                <span className="font-label text-label-sm uppercase tracking-wider text-on-surface-variant">
                  Gross In-Flight (M → E)
                </span>
                <span className="font-mono text-mono-md tabular-nums text-on-surface">
                  {formatMinor(status.data.reconciliation.inFlightM2eMinor, 'MRS')}
                </span>
              </div>
              <div className="flex flex-col gap-1">
                <span className="font-label text-label-sm uppercase tracking-wider text-on-surface-variant">
                  Gross In-Flight (E → M)
                </span>
                <span className="font-mono text-mono-md tabular-nums text-on-surface">
                  {formatMinor(status.data.reconciliation.inFlightE2mMinor, 'USD')}
                </span>
              </div>
              <div className="flex flex-col gap-1">
                <span className="font-label text-label-sm uppercase tracking-wider text-on-surface-variant">
                  Unreconciled Suspense
                </span>
                <span className="font-mono text-mono-md tabular-nums text-on-surface">
                  {formatMinor(status.data.reconciliation.unreconciledSuspenseMinor, 'MRS')}
                </span>
                <span className="font-mono text-mono-sm text-on-surface-variant">
                  As of MSD {status.data.reconciliation.asOfMarsMsd} · lag {status.data.reconciliation.lagSols} sols
                </span>
              </div>
            </Card>
          </>
        )}

        <section className="flex flex-col gap-4">
          <h2 className="font-headline text-headline-md text-on-surface">
            Upcoming Solar Conjunction Windows
          </h2>
          {conjunctions.isLoading ? (
            <Skeleton className="h-36 w-full" />
          ) : conjunctions.data?.windows?.length ? (
            <TableContainer>
              <Table>
                <TableHead>
                  <tr>
                    <Th>Conjunction Peak</Th>
                    <Th>Moratorium Start</Th>
                    <Th>Moratorium End</Th>
                    <Th className="text-right">Min SEP</Th>
                    <Th>Source</Th>
                  </tr>
                </TableHead>
                <TableBody>
                  {conjunctions.data.windows.map((win) => (
                    <Tr key={win.conjunctionAt}>
                      <Td className="font-mono text-mono-sm tabular-nums whitespace-nowrap">
                        {formatUtcDateTime(win.conjunctionAt)}
                      </Td>
                      <Td className="font-mono text-mono-sm tabular-nums whitespace-nowrap text-on-surface-variant">
                        {formatUtcDateTime(win.moratoriumStart)}
                      </Td>
                      <Td className="font-mono text-mono-sm tabular-nums whitespace-nowrap text-on-surface-variant">
                        {formatUtcDateTime(win.moratoriumEnd)}
                      </Td>
                      <Td className="font-mono text-mono-sm tabular-nums text-right whitespace-nowrap">
                        {win.minSepDeg !== null && win.minSepDeg !== undefined
                          ? `${win.minSepDeg.toFixed(2)}°`
                          : '—'}
                      </Td>
                      <Td className="font-mono text-mono-sm text-on-surface-variant whitespace-nowrap">
                        {win.source}
                      </Td>
                    </Tr>
                  ))}
                </TableBody>
              </Table>
            </TableContainer>
          ) : (
            <AlertBanner tone="info">No conjunction windows returned.</AlertBanner>
          )}
        </section>
      </main>
    </div>
  );
}
