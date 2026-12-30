import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { Plus } from 'lucide-react';
import { accountsApi } from '@/api/endpoints/accounts';
import { transfersApi } from '@/api/endpoints/transfers';
import type { Transfer } from '@/api/types';
import { BomApiError } from '@/api/errors';
import { Card } from '@/components/ui/Card';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { AlertBanner } from '@/components/ui/AlertBanner';
import { EmptyState, Skeleton } from '@/components/ui/Misc';
import { Table, TableBody, TableContainer, TableHead, Td, Th, Tr } from '@/components/ui/Table';
import { useToast } from '@/components/ui/Toast';
import { buildCsv, downloadCsv } from '@/lib/csvExport';
import { formatMinor, sumAccountsInUniIndicative } from '@/lib/money';
import { formatMsdTimestamp } from '@/lib/marsTime';
import { OpenAccountModal } from '@/features/accounts/OpenAccountModal';
import { TransferJourneyDrawer } from '@/features/transfers/TransferJourneyDrawer';
import {
  getDirectionLabel,
  getTransferStatusLabel,
  getTransferStatusTone,
  isTerminalStatus,
} from '@/features/transfers/statusMeta';

const SHOW_PHASE2_HELIUM3 = import.meta.env.VITE_ENABLE_PHASE2_MOCKS === 'true';

export function OverviewPage() {
  const [openAccountModal, setOpenAccountModal] = useState(false);
  const [selectedTransfer, setSelectedTransfer] = useState<Transfer | null>(null);
  const [exporting, setExporting] = useState(false);
  const toast = useToast();

  const accountsQuery = useQuery({
    queryKey: ['accounts'],
    queryFn: () => accountsApi.list({ limit: 50 }),
  });

  const transfersQuery = useQuery({
    queryKey: ['transfers', 'overview'],
    queryFn: () => transfersApi.list({ limit: 15 }),
    refetchInterval: (q) =>
      q.state.data?.items?.some((t) => !isTerminalStatus(t.status)) ? 10_000 : false,
  });

  const accounts = accountsQuery.data?.items ?? [];
  const accountIds = new Set(accounts.map((a) => a.id));
  const transfers = transfersQuery.data?.items ?? [];
  const recentFive = transfers.slice(0, 5);
  const inFlightQueue = transfers.filter((t) => !isTerminalStatus(t.status)).slice(0, 4);

  const totalUniMinor = sumAccountsInUniIndicative(accounts);

  async function handleExportSolStatement() {
    const primary = accounts[0];
    if (!primary) {
      toast.push({ tone: 'warning', title: 'No account available to export' });
      return;
    }
    setExporting(true);
    try {
      const ledger = await accountsApi.getLedger(primary.id, { limit: 100 });
      const csv = buildCsv(
        ['Sequence', 'MSD Value Date', 'Value Date (UTC)', 'Source Type', 'Side', 'Amount', 'Currency', 'Transfer ID'],
        ledger.items.map((e) => [
          e.sequence,
          e.msdValueDate,
          e.valueDate,
          e.sourceType,
          e.side,
          formatMinor(e.amountMinor, e.currency, { showCode: false }),
          e.currency,
          e.transferId ?? '',
        ]),
      );
      downloadCsv(`bank-of-mars-${primary.accountNumber}-statement.csv`, csv);
      toast.push({
        tone: 'success',
        title: 'Sol statement exported (CSV)',
        description: `${ledger.items.length} posted entries from ${primary.accountNumber}.`,
      });
    } catch {
      toast.push({ tone: 'error', title: 'Unable to export statement' });
    } finally {
      setExporting(false);
    }
  }

  return (
    <div className="flex flex-col gap-8">
      {/* Hero Net Worth & Actions */}
      <section className="flex flex-wrap items-end justify-between gap-6 rounded border border-outline-variant bg-surface-low p-6">
        <div className="flex flex-col gap-2 min-w-0">
          <span className="font-label text-label-sm uppercase tracking-wider text-on-surface-variant">
            Consolidated Sovereign Net Worth
          </span>
          {accountsQuery.isLoading ? (
            <Skeleton className="h-12 w-72" />
          ) : (
            <div className="flex flex-wrap items-baseline gap-x-4 gap-y-1">
              <h1 className="font-display text-display-lg-mobile sm:text-display-lg tabular-nums text-on-surface whitespace-nowrap">
                {formatMinor(totalUniMinor, 'UNI')}
              </h1>
              <span className="font-mono text-mono-md tabular-nums text-secondary whitespace-nowrap">
                ≈ {formatMinor(totalUniMinor, 'USD', { showSymbol: true })}
              </span>
            </div>
          )}
          <p className="font-body text-body-md text-on-surface-variant">
            Meridianis Planitia Reserve · Custodied under Martian Sovereign Charter 04 (1 UNI = 1.00 USD peg).
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-3">
          <Link
            to="/transfers"
            className="inline-flex items-center justify-center gap-2 rounded-sm border border-transparent bg-primary px-5 py-2.5 font-label text-label-lg text-on-primary transition-opacity duration-state-change hover:opacity-90 dark:bg-primary-container dark:text-on-primary-container whitespace-nowrap bom-focus"
          >
            Initiate Earth Settlement
          </Link>
          <Button
            variant="secondary"
            disabled={exporting || accounts.length === 0}
            onClick={handleExportSolStatement}
          >
            {exporting ? 'Exporting…' : 'Export Sol Statement'}
          </Button>
        </div>
      </section>

      {/* Reserve Account Cards */}
      <section aria-label="Reserve accounts" className="grid grid-cols-1 gap-6 md:grid-cols-3 items-stretch">
        {accountsQuery.isLoading ? (
          <>
            <Skeleton className="h-40" />
            <Skeleton className="h-40" />
            <Skeleton className="h-40" />
          </>
        ) : accountsQuery.isError ? (
          <div className="md:col-span-3">
            <AlertBanner
              tone="error"
              traceId={accountsQuery.error instanceof BomApiError ? accountsQuery.error.traceId : undefined}
              action={
                <Button variant="secondary" size="sm" onClick={() => accountsQuery.refetch()}>
                  Retry
                </Button>
              }
            >
              Unable to load reserve accounts from Mars Core.
            </AlertBanner>
          </div>
        ) : (
          <>
            {accounts.slice(0, SHOW_PHASE2_HELIUM3 ? 2 : 3).map((acc) => (
              <Link
                key={acc.id}
                to="/accounts"
                className="flex h-full flex-col justify-between gap-4 rounded border border-outline-variant bg-surface-low p-6 transition-colors duration-state-change hover:bg-surface-container bom-focus"
              >
                <div className="flex items-start justify-between gap-3">
                  <div className="min-w-0">
                    <h2 className="font-title text-title-md text-on-surface truncate">
                      {acc.currency === 'UNI'
                        ? 'Universal Credit (UNI)'
                        : acc.currency === 'USD'
                          ? 'Earth USD (USD)'
                          : 'British Pound (GBP)'}
                    </h2>
                    <p className="font-body text-body-md text-on-surface-variant truncate">
                      {acc.type === 'CHECKING' ? 'Primary Checking' : 'Reserve Savings'}
                    </p>
                    <p className="font-mono text-mono-sm text-on-surface-variant truncate">
                      {acc.accountNumber}
                    </p>
                  </div>
                  <Badge tone={acc.status === 'ACTIVE' ? 'success' : 'warning'}>{acc.status}</Badge>
                </div>
                <div className="flex flex-col gap-1">
                  <span className="font-mono text-mono-lg tabular-nums text-on-surface whitespace-nowrap">
                    {formatMinor(acc.balanceMinor, acc.currency, {
                      showCode: false,
                      showSymbol: acc.currency !== 'UNI',
                    })}
                  </span>
                  <span className="font-mono text-mono-sm text-on-surface-variant">
                    {acc.currency} · {acc.normalSide} LIABILITY
                  </span>
                </div>
              </Link>
            ))}

            {SHOW_PHASE2_HELIUM3 ? (
              <Card className="flex h-full flex-col justify-between gap-4">
                <div className="flex items-start justify-between gap-3">
                  <div>
                    <h2 className="font-title text-title-md text-on-surface">Helium-3 Vault</h2>
                    <p className="font-body text-body-md text-on-surface-variant">
                      Allocated Isotope Custody
                    </p>
                  </div>
                  <Badge tone="primary">SIM · P2</Badge>
                </div>
                <div className="flex flex-col gap-1">
                  <span className="font-mono text-mono-lg tabular-nums text-on-surface">
                    4.280 kg
                  </span>
                  <span className="font-mono text-mono-sm text-on-surface-variant">
                    PHASE 2 COMMODITY PREVIEW
                  </span>
                </div>
              </Card>
            ) : accounts.length < 3 ? (
              <button
                type="button"
                onClick={() => setOpenAccountModal(true)}
                className="flex h-full min-h-[156px] flex-col items-start justify-between gap-4 rounded border border-dashed border-outline bg-surface-low p-6 text-left transition-colors duration-state-change hover:bg-surface-container cursor-pointer bom-focus"
              >
                <div className="flex items-center gap-2 text-primary">
                  <Plus className="h-5 w-5" aria-hidden="true" />
                  <span className="font-title text-title-md">Open Reserve Account</span>
                </div>
                <p className="font-body text-body-md text-on-surface-variant">
                  Add an additional checking or savings vault under your Martian Sovereign profile.
                </p>
              </button>
            ) : null}
          </>
        )}
      </section>

      {/* Asymmetric 12-Col Lower Workspace */}
      <section className="grid grid-cols-1 items-start gap-6 lg:grid-cols-12">
        <div className="flex flex-col gap-4 lg:col-span-7 min-w-0">
          <div className="flex items-center justify-between gap-4">
            <h2 className="font-headline text-headline-md text-on-surface">
              Recent Sovereign Ledger
            </h2>
            <Link
              to="/transfers"
              className="font-mono text-mono-sm text-on-surface-variant hover:text-primary whitespace-nowrap bom-focus rounded-sm"
            >
              LAST 5 SETTLEMENTS
            </Link>
          </div>

          {transfersQuery.isLoading ? (
            <Skeleton className="h-64 w-full" />
          ) : transfersQuery.isError ? (
            <AlertBanner tone="error">Unable to load recent settlements.</AlertBanner>
          ) : recentFive.length === 0 ? (
            <EmptyState
              title="No settlements recorded yet"
              description="Send an instant Mars-to-Mars payment or queue an Earth settlement to populate this ledger."
              action={
                <Link
                  to="/transfers"
                  className="inline-flex rounded-sm border border-outline-variant bg-surface-container-high px-4 py-2 font-label text-label-sm text-on-surface hover:bg-surface-container-highest bom-focus"
                >
                  Open Transfers
                </Link>
              }
            />
          ) : (
            <TableContainer>
              <Table>
                <TableHead>
                  <tr>
                    <Th className="px-3.5 sm:px-5">MSD / Time</Th>
                    <Th className="px-3.5 sm:px-5">Corridor / Ref</Th>
                    <Th className="hidden sm:table-cell text-right">Amount</Th>
                  </tr>
                </TableHead>
                <TableBody>
                  {recentFive.map((tx) => {
                    const isOutgoing = Boolean(tx.fromAccountId && accountIds.has(tx.fromAccountId));
                    const isIncoming = !isOutgoing && Boolean(tx.toAccountId && accountIds.has(tx.toAccountId));
                    const signPrefix = isIncoming ? '+' : isOutgoing ? '-' : '';
                    return (
                      <Tr
                        key={tx.id}
                        tabIndex={0}
                        onClick={() => setSelectedTransfer(tx)}
                        onKeyDown={(e) => {
                          if (e.key === 'Enter' || e.key === ' ') {
                            e.preventDefault();
                            setSelectedTransfer(tx);
                          }
                        }}
                        className="cursor-pointer bom-focus"
                      >
                        <Td className="px-3.5 sm:px-5 font-mono text-mono-sm tabular-nums text-on-surface-variant whitespace-nowrap">
                          {formatMsdTimestamp(tx.msdValueDate, tx.createdAt)}
                        </Td>
                        <Td className="px-3.5 sm:px-5 font-body text-body-md sm:min-w-[160px]">
                          <div className="flex flex-col">
                            <span className="text-on-surface">
                              {tx.toEarthMasked ?? getDirectionLabel(tx.direction)}
                            </span>
                            <span className="font-mono text-[11px] text-on-surface-variant">
                              {tx.id.slice(0, 8).toUpperCase()} · {getTransferStatusLabel(tx.status)}
                            </span>
                            <span
                              className={`font-mono text-mono-sm tabular-nums sm:hidden ${
                                isIncoming ? 'text-success-text' : 'text-on-surface'
                              }`}
                            >
                              {signPrefix}
                              {formatMinor(tx.amountMinor, tx.currency)}
                            </span>
                          </div>
                        </Td>
                        <Td
                          className={`hidden sm:table-cell font-mono text-mono-md tabular-nums text-right whitespace-nowrap ${
                            isIncoming ? 'text-success-text' : 'text-on-surface'
                          }`}
                        >
                          {signPrefix}
                          {formatMinor(tx.amountMinor, tx.currency)}
                        </Td>
                      </Tr>
                    );
                  })}
                </TableBody>
              </Table>
            </TableContainer>
          )}
        </div>

        <div className="flex flex-col gap-4 lg:col-span-5 min-w-0">
          <h2 className="font-headline text-headline-md text-on-surface">Light-Delay Queue</h2>
          <Card className="flex flex-col gap-5">
            {transfersQuery.isLoading ? (
              <Skeleton className="h-32 w-full" />
            ) : inFlightQueue.length === 0 ? (
              <p className="font-body text-body-md text-on-surface-variant">
                No interplanetary settlements are currently queued or in transit.
              </p>
            ) : (
              inFlightQueue.map((tx, idx) => (
                <button
                  key={tx.id}
                  type="button"
                  onClick={() => setSelectedTransfer(tx)}
                  className={`flex flex-col gap-2 text-left cursor-pointer bom-focus rounded-sm ${
                    idx < inFlightQueue.length - 1 ? 'border-b border-outline-variant pb-4' : ''
                  }`}
                >
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <span className="font-title text-title-md text-on-surface">
                      {tx.toEarthMasked ?? `TX-${tx.id.slice(0, 6).toUpperCase()}`}
                    </span>
                    <Badge tone={getTransferStatusTone(tx.status)}>
                      {getTransferStatusLabel(tx.status)}
                    </Badge>
                  </div>
                  <p className="font-body text-body-md text-on-surface-variant">
                    {tx.eta
                      ? `ETA ${tx.eta.marsMtc} MTC (MSD ${tx.eta.marsMsd.toFixed(2)}) · ${tx.eta.confidence.replaceAll('_', ' ')}`
                      : 'Awaiting optical corridor telemetry update.'}
                  </p>
                  <span className="font-mono text-mono-md tabular-nums text-on-surface">
                    {formatMinor(tx.amountMinor, tx.currency)}
                  </span>
                </button>
              ))
            )}
          </Card>
        </div>
      </section>

      <OpenAccountModal open={openAccountModal} onClose={() => setOpenAccountModal(false)} />
      <TransferJourneyDrawer
        transfer={selectedTransfer}
        open={Boolean(selectedTransfer)}
        onClose={() => setSelectedTransfer(null)}
      />
    </div>
  );
}
