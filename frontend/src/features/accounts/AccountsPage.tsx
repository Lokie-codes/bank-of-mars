import { useState } from 'react';
import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Download, Plus } from 'lucide-react';
import { accountsApi } from '@/api/endpoints/accounts';
import { BomApiError } from '@/api/errors';
import { Card } from '@/components/ui/Card';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { AlertBanner } from '@/components/ui/AlertBanner';
import { EmptyState, Skeleton } from '@/components/ui/Misc';
import { FieldShell, Input, Select } from '@/components/ui/Field';
import { Modal } from '@/components/ui/Modal';
import { Table, TableBody, TableContainer, TableHead, Td, Th, Tr } from '@/components/ui/Table';
import { useToast } from '@/components/ui/Toast';
import { buildCsv, downloadCsv } from '@/lib/csvExport';
import { formatMinor } from '@/lib/money';
import { formatMsdTimestamp, formatUtcDateTime } from '@/lib/marsTime';
import type { FundingInstrument } from '@/api/types';
import { OpenAccountModal } from './OpenAccountModal';

export function AccountsPage() {
  const [openAccountModal, setOpenAccountModal] = useState(false);
  const [fundingModalOpen, setFundingModalOpen] = useState(false);
  const [selectedAccountId, setSelectedAccountId] = useState<string | null>(null);

  const [fiKind, setFiKind] = useState<FundingInstrument['kind']>('BANK_ACCOUNT');
  const [fiCurrency, setFiCurrency] = useState<FundingInstrument['currency']>('USD');
  const [fiToken, setFiToken] = useState('');

  const queryClient = useQueryClient();
  const toast = useToast();

  const accountsQuery = useQuery({
    queryKey: ['accounts'],
    queryFn: () => accountsApi.list({ limit: 50 }),
  });

  const accounts = accountsQuery.data?.items ?? [];
  const activeAccountId = selectedAccountId ?? accounts[0]?.id ?? null;
  const activeAccount = accounts.find((a) => a.id === activeAccountId) ?? null;

  const ledgerQuery = useInfiniteQuery({
    queryKey: ['ledger', activeAccountId],
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) =>
      accountsApi.getLedger(activeAccountId!, { cursor: pageParam, limit: 25 }),
    getNextPageParam: (lastPage) => (lastPage.hasMore ? (lastPage.nextCursor ?? undefined) : undefined),
    enabled: Boolean(activeAccountId),
  });

  const fundingQuery = useQuery({
    queryKey: ['funding-instruments'],
    queryFn: () => accountsApi.listFundingInstruments(),
  });

  const addFunding = useMutation({
    mutationFn: () =>
      accountsApi.createFundingInstrument({
        kind: fiKind,
        currency: fiCurrency,
        externalRefToken: fiToken.trim(),
      }),
    onSuccess: (created) => {
      toast.push({
        tone: 'success',
        title: 'Earth funding instrument added',
        description: created.maskedDisplay,
      });
      setFiToken('');
      setFundingModalOpen(false);
      void queryClient.invalidateQueries({ queryKey: ['funding-instruments'] });
    },
  });

  const ledgerEntries = ledgerQuery.data?.pages.flatMap((p) => p.items) ?? [];

  function handleExportCsv() {
    if (!activeAccount || ledgerEntries.length === 0) return;
    const csv = buildCsv(
      ['Sequence', 'MSD Date', 'Value Date (UTC)', 'Source Type', 'Side', 'Amount', 'Currency', 'Transfer ID', 'Created At'],
      ledgerEntries.map((entry) => [
        entry.sequence,
        entry.msdValueDate,
        entry.valueDate,
        entry.sourceType,
        entry.side,
        formatMinor(entry.amountMinor, entry.currency, { showCode: false }),
        entry.currency,
        entry.transferId ?? '',
        entry.createdAt,
      ]),
    );
    downloadCsv(`bom-statement-${activeAccount.accountNumber}.csv`, csv);
    toast.push({
      tone: 'success',
      title: 'Statement exported (CSV)',
      description: `${ledgerEntries.length} ledger rows downloaded.`,
    });
  }

  return (
    <div className="flex flex-col gap-8">
      <section className="flex flex-col gap-4">
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div>
            <h1 className="font-headline text-headline-md text-on-surface">Sovereign Accounts</h1>
            <p className="font-body text-body-md text-on-surface-variant">
              Double-entry liability accounts and immutable sequence-ordered ledger statements.
            </p>
          </div>
          <Button onClick={() => setOpenAccountModal(true)}>
            <Plus className="h-4 w-4" aria-hidden="true" />
            <span>Open Account</span>
          </Button>
        </div>

        {accountsQuery.isLoading ? (
          <div className="grid grid-cols-1 gap-6 md:grid-cols-3">
            <Skeleton className="h-36" />
            <Skeleton className="h-36" />
            <Skeleton className="h-36" />
          </div>
        ) : accountsQuery.isError ? (
          <AlertBanner
            tone="error"
            traceId={accountsQuery.error instanceof BomApiError ? accountsQuery.error.traceId : undefined}
          >
            Unable to load accounts.
          </AlertBanner>
        ) : accounts.length === 0 ? (
          <EmptyState
            title="No accounts opened yet"
            description="Open a primary MRS checking or savings reserve account to begin transacting."
            action={<Button onClick={() => setOpenAccountModal(true)}>Open Primary Account</Button>}
          />
        ) : (
          <div className="grid grid-cols-1 gap-4 md:grid-cols-3">
            {accounts.map((acc) => {
              const selected = acc.id === activeAccountId;
              return (
                <button
                  key={acc.id}
                  type="button"
                  onClick={() => setSelectedAccountId(acc.id)}
                  className={`flex h-full flex-col justify-between gap-4 rounded border p-6 text-left transition-colors duration-state-change cursor-pointer bom-focus ${
                    selected
                      ? 'bg-surface-container border-primary'
                      : 'bg-surface-low border-outline-variant hover:bg-surface-container'
                  }`}
                >
                  <div className="flex w-full items-start justify-between gap-3">
                    <div className="min-w-0">
                      <h2 className="font-title text-title-md text-on-surface">
                        {acc.type === 'CHECKING' ? 'Primary Checking' : 'Reserve Savings'}
                      </h2>
                      <p className="font-mono text-mono-sm text-on-surface-variant truncate">
                        {acc.accountNumber}
                      </p>
                    </div>
                    <Badge tone={acc.status === 'ACTIVE' ? 'success' : acc.status === 'FROZEN' ? 'warning' : 'neutral'}>
                      {acc.status}
                    </Badge>
                  </div>
                  <div className="flex flex-col gap-1">
                    <span className="font-mono text-mono-lg tabular-nums text-on-surface">
                      {formatMinor(acc.balanceMinor, acc.currency, { showCode: false })}
                    </span>
                    <span className="font-mono text-mono-sm text-on-surface-variant">
                      {acc.currency} · {acc.accountClass}
                    </span>
                  </div>
                </button>
              );
            })}
          </div>
        )}
      </section>

      {activeAccount ? (
        <section className="flex flex-col gap-4">
          <div className="flex flex-wrap items-center justify-between gap-4">
            <div>
              <h2 className="font-headline text-headline-md text-on-surface">
                Immutable Ledger — {activeAccount.accountNumber}
              </h2>
              <p className="font-mono text-mono-sm text-on-surface-variant">
                Client-side CSV export (signed PDF statements scheduled for Phase 2).
              </p>
            </div>
            <Button
              variant="secondary"
              size="sm"
              disabled={ledgerEntries.length === 0}
              onClick={handleExportCsv}
            >
              <Download className="h-3.5 w-3.5" aria-hidden="true" />
              <span>Export CSV Statement</span>
            </Button>
          </div>

          {ledgerQuery.isLoading ? (
            <Skeleton className="h-48 w-full" />
          ) : ledgerQuery.isError ? (
            <AlertBanner tone="error">Unable to load ledger entries.</AlertBanner>
          ) : ledgerEntries.length === 0 ? (
            <EmptyState
              title="No ledger postings yet"
              description="Once transfers or deposits post to this account, immutable double-entry records appear here in sequence order."
            />
          ) : (
            <>
              <TableContainer>
                <Table>
                  <TableHead>
                    <tr>
                      <Th>Seq</Th>
                      <Th>MSD / Time</Th>
                      <Th>Source</Th>
                      <Th>Side</Th>
                      <Th className="text-right">Amount</Th>
                    </tr>
                  </TableHead>
                  <TableBody>
                    {ledgerEntries.map((entry) => {
                      const isCredit = entry.side === 'CREDIT';
                      return (
                        <Tr key={entry.id}>
                          <Td className="font-mono text-mono-sm tabular-nums text-on-surface-variant whitespace-nowrap">
                            #{entry.sequence}
                          </Td>
                          <Td className="font-mono text-mono-sm tabular-nums text-on-surface-variant whitespace-nowrap">
                            {formatMsdTimestamp(entry.msdValueDate, entry.createdAt)}
                          </Td>
                          <Td className="font-body text-body-md">
                            <span>{entry.sourceType.replaceAll('_', ' ')}</span>
                            <span className="block font-mono text-[11px] text-on-surface-variant">
                              {formatUtcDateTime(entry.createdAt)}
                            </span>
                          </Td>
                          <Td>
                            <Badge tone={isCredit ? 'success' : 'neutral'}>{entry.side}</Badge>
                          </Td>
                          <Td
                            className={`font-mono text-mono-md tabular-nums text-right whitespace-nowrap ${
                              isCredit ? 'text-success-text' : 'text-on-surface'
                            }`}
                          >
                            {isCredit ? '+' : '-'}
                            {formatMinor(entry.amountMinor, entry.currency)}
                          </Td>
                        </Tr>
                      );
                    })}
                  </TableBody>
                </Table>
              </TableContainer>

              {ledgerQuery.hasNextPage ? (
                <div className="flex justify-center">
                  <Button
                    variant="secondary"
                    disabled={ledgerQuery.isFetchingNextPage}
                    onClick={() => ledgerQuery.fetchNextPage()}
                  >
                    {ledgerQuery.isFetchingNextPage ? 'Loading more…' : 'Load Older Entries'}
                  </Button>
                </div>
              ) : null}
            </>
          )}
        </section>
      ) : null}

      <section className="flex flex-col gap-4">
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div>
            <h2 className="font-headline text-headline-md text-on-surface">
              Earth Funding Instruments
            </h2>
            <p className="font-body text-body-md text-on-surface-variant">
              Tokenized USD and GBP sources used for Earth → Mars settlements.
            </p>
          </div>
          <Button variant="secondary" size="sm" onClick={() => setFundingModalOpen(true)}>
            <Plus className="h-3.5 w-3.5" aria-hidden="true" />
            <span>Add Funding Source</span>
          </Button>
        </div>

        {fundingQuery.isLoading ? (
          <Skeleton className="h-24 w-full" />
        ) : !fundingQuery.data?.items?.length ? (
          <EmptyState
            title="No Earth funding instruments linked"
            description="Register a tokenized Earth bank account, card token, or payroll source to fund Earth → Mars transfers."
          />
        ) : (
          <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
            {fundingQuery.data.items.map((fi) => (
              <Card key={fi.id} className="flex items-center justify-between gap-4">
                <div className="flex flex-col gap-1 min-w-0">
                  <span className="font-title text-title-md text-on-surface">
                    {fi.kind.replaceAll('_', ' ')}
                  </span>
                  <span className="font-mono text-mono-sm text-on-surface-variant truncate">
                    {fi.maskedDisplay} · {fi.currency}
                  </span>
                </div>
                <Badge tone={fi.status === 'ACTIVE' ? 'success' : 'neutral'}>{fi.status}</Badge>
              </Card>
            ))}
          </div>
        )}
      </section>

      <OpenAccountModal open={openAccountModal} onClose={() => setOpenAccountModal(false)} />

      <Modal
        open={fundingModalOpen}
        onClose={() => setFundingModalOpen(false)}
        title="Register Earth Funding Instrument"
        description="Provide a tokenized external reference (minimum 8 characters). Raw PANs and account numbers are never stored."
      >
        <div className="flex flex-col gap-4">
          {addFunding.isError ? (
            <AlertBanner
              tone="error"
              traceId={addFunding.error instanceof BomApiError ? addFunding.error.traceId : undefined}
            >
              {addFunding.error instanceof BomApiError
                ? addFunding.error.userMessage
                : 'Unable to register funding instrument.'}
            </AlertBanner>
          ) : null}

          <FieldShell label="Instrument kind" htmlFor="fi-kind">
            <Select
              id="fi-kind"
              value={fiKind}
              onChange={(e) => setFiKind(e.target.value as FundingInstrument['kind'])}
            >
              <option value="BANK_ACCOUNT">Earth Bank Account</option>
              <option value="CARD_TOKEN">Tokenized Card</option>
              <option value="PAYROLL_SOURCE">Payroll Source</option>
            </Select>
          </FieldShell>

          <FieldShell label="Currency" htmlFor="fi-currency">
            <Select
              id="fi-currency"
              value={fiCurrency}
              onChange={(e) => setFiCurrency(e.target.value as FundingInstrument['currency'])}
            >
              <option value="USD">USD (US Dollar)</option>
              <option value="GBP">GBP (British Pound)</option>
            </Select>
          </FieldShell>

          <FieldShell
            label="External reference token"
            htmlFor="fi-token"
            hint="Example: tok_earth_bank_zurich_9941"
          >
            <Input
              id="fi-token"
              mono
              value={fiToken}
              onChange={(e) => setFiToken(e.target.value)}
              placeholder="tok_earth_bank_0482"
            />
          </FieldShell>

          <div className="flex items-center justify-end gap-3 pt-2">
            <Button variant="secondary" onClick={() => setFundingModalOpen(false)}>
              Cancel
            </Button>
            <Button
              disabled={fiToken.trim().length < 8 || addFunding.isPending}
              onClick={() => addFunding.mutate()}
            >
              {addFunding.isPending ? 'Saving…' : 'Register Source'}
            </Button>
          </div>
        </div>
      </Modal>
    </div>
  );
}
