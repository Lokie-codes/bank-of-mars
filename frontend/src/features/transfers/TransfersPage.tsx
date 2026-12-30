import { useEffect, useMemo, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { RefreshCw, Send } from 'lucide-react';
import { accountsApi } from '@/api/endpoints/accounts';
import { transfersApi } from '@/api/endpoints/transfers';
import { BomApiError } from '@/api/errors';
import type { Currency, Transfer, TransferDirection, TransferQuote, TransferStatus } from '@/api/types';
import { Card } from '@/components/ui/Card';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { AlertBanner } from '@/components/ui/AlertBanner';
import { EmptyState, Skeleton, Tabs } from '@/components/ui/Misc';
import { FieldShell, Input, Select } from '@/components/ui/Field';
import { Modal } from '@/components/ui/Modal';
import { Table, TableBody, TableContainer, TableHead, Td, Th, Tr } from '@/components/ui/Table';
import { useToast } from '@/components/ui/Toast';
import { IdempotencyTracker } from '@/lib/idempotency';
import { formatFxRate, formatMinor, minorToApiNumber, parseToMinor } from '@/lib/money';
import { formatDurationCompact, formatUtcDateTime } from '@/lib/marsTime';
import { useEarthLinkStatus } from '@/features/telemetry/hooks';
import { TransferJourneyDrawer } from './TransferJourneyDrawer';
import {
  getDirectionLabel,
  getTransferStatusLabel,
  getTransferStatusTone,
  isTerminalStatus,
} from './statusMeta';

type DirectionMode = TransferDirection;

export function TransfersPage() {
  const queryClient = useQueryClient();
  const toast = useToast();
  const link = useEarthLinkStatus();

  const [mode, setMode] = useState<DirectionMode>('MARS_TO_EARTH');
  const [fromAccountId, setFromAccountId] = useState('');
  const [toAccountId, setToAccountId] = useState('');
  const [toEarthToken, setToEarthToken] = useState('CH93-0076-2011-6238-5295-7');
  const [fromFundingId, setFromFundingId] = useState('');
  const [earthTargetCurrency, setEarthTargetCurrency] = useState<'USD' | 'GBP'>('USD');
  const [e2mSourceCurrency, setE2mSourceCurrency] = useState<'USD' | 'GBP'>('USD');
  const [amountInput, setAmountInput] = useState('2500.00');
  const [note, setNote] = useState('');

  const [quote, setQuote] = useState<TransferQuote | null>(null);
  const [quoteLoading, setQuoteLoading] = useState(false);
  const [quoteError, setQuoteError] = useState<BomApiError | null>(null);
  const [quoteExpired, setQuoteExpired] = useState(false);
  const [quoteVersion, setQuoteVersion] = useState(0);

  const [confirmOpen, setConfirmOpen] = useState(false);
  const [submitError, setSubmitError] = useState<BomApiError | null>(null);
  const [statusFilter, setStatusFilter] = useState<TransferStatus | ''>('');
  const [selectedTransfer, setSelectedTransfer] = useState<Transfer | null>(null);

  const trackerRef = useRef(new IdempotencyTracker());

  const accountsQuery = useQuery({
    queryKey: ['accounts'],
    queryFn: () => accountsApi.list({ limit: 50 }),
  });

  const fundingQuery = useQuery({
    queryKey: ['funding-instruments'],
    queryFn: () => accountsApi.listFundingInstruments(),
  });

  const transitQuery = useInfiniteQuery({
    queryKey: ['transfers', 'transit', statusFilter],
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) =>
      transfersApi.list({
        cursor: pageParam,
        limit: 20,
        status: statusFilter || undefined,
      }),
    getNextPageParam: (lastPage) => (lastPage.hasMore ? (lastPage.nextCursor ?? undefined) : undefined),
    refetchInterval: (q) =>
      q.state.data?.pages.some((p) => p.items.some((t) => !isTerminalStatus(t.status)))
        ? 10_000
        : false,
  });

  const accounts = useMemo(() => accountsQuery.data?.items ?? [], [accountsQuery.data?.items]);
  const fundingInstruments = useMemo(
    () => fundingQuery.data?.items ?? [],
    [fundingQuery.data?.items],
  );
  const uniAccounts = useMemo(
    () => accounts.filter((a) => a.currency === 'UNI' && a.status === 'ACTIVE'),
    [accounts],
  );

  useEffect(() => {
    if (!fromAccountId && uniAccounts[0]) {
      setFromAccountId(uniAccounts[0].id);
    }
    if (!toAccountId && uniAccounts[0]) {
      setToAccountId(uniAccounts[1]?.id ?? uniAccounts[0].id);
    }
  }, [fromAccountId, toAccountId, uniAccounts]);

  useEffect(() => {
    if (!fromFundingId && fundingInstruments[0]) {
      setFromFundingId(fundingInstruments[0].id);
      if (fundingInstruments[0].currency === 'GBP' || fundingInstruments[0].currency === 'USD') {
        setE2mSourceCurrency(fundingInstruments[0].currency);
      }
    }
  }, [fromFundingId, fundingInstruments]);

  const parsedMinor = useMemo(() => parseToMinor(amountInput), [amountInput]);
  const selectedSourceAccount = accounts.find((a) => a.id === fromAccountId) ?? null;

  const quoteCurrencies = useMemo<{ source: Currency; target: Currency }>(() => {
    if (mode === 'MARS_TO_MARS') return { source: 'UNI', target: 'UNI' };
    if (mode === 'MARS_TO_EARTH') return { source: 'UNI', target: earthTargetCurrency };
    return { source: e2mSourceCurrency, target: 'UNI' };
  }, [mode, earthTargetCurrency, e2mSourceCurrency]);

  // Debounced live quote fetch for authoritative fees, FX rate, cut-off rollover & ETA
  useEffect(() => {
    setQuoteExpired(false);
    if (!parsedMinor || parsedMinor < 1n) {
      setQuote(null);
      setQuoteError(null);
      return;
    }

    let active = true;
    const timer = window.setTimeout(async () => {
      setQuoteLoading(true);
      setQuoteError(null);
      try {
        const res = await transfersApi.quote({
          direction: mode,
          sourceCurrency: quoteCurrencies.source,
          targetCurrency: quoteCurrencies.target,
          amountMinor: minorToApiNumber(parsedMinor),
        });
        if (!active) return;
        setQuote(res);
      } catch (err) {
        if (!active) return;
        setQuote(null);
        setQuoteError(
          err instanceof BomApiError
            ? err
            : new BomApiError({ status: 0, code: 'DEPENDENCY_UNAVAILABLE' }),
        );
      } finally {
        if (active) setQuoteLoading(false);
      }
    }, 350);

    return () => {
      active = false;
      window.clearTimeout(timer);
    };
  }, [mode, parsedMinor, quoteCurrencies.source, quoteCurrencies.target, quoteVersion]);

  // Track quote expiry live
  useEffect(() => {
    if (!quote?.expiresAt) return;
    const msLeft = Date.parse(quote.expiresAt) - Date.now();
    if (msLeft <= 0) {
      setQuoteExpired(true);
      return;
    }
    const id = window.setTimeout(() => setQuoteExpired(true), msLeft);
    return () => window.clearTimeout(id);
  }, [quote]);

  // Rotate idempotency intent key whenever user changes core form params
  const intentFingerprint = useMemo(
    () => ({
      mode,
      fromAccountId,
      toAccountId,
      toEarthToken: toEarthToken.trim(),
      fromFundingId,
      amountMinor: parsedMinor ? parsedMinor.toString() : '',
      quoteId: quote?.quoteId ?? '',
      note: note.trim(),
    }),
    [mode, fromAccountId, toAccountId, toEarthToken, fromFundingId, parsedMinor, quote?.quoteId, note],
  );

  const submitMutation = useMutation({
    mutationFn: async () => {
      if (!parsedMinor || parsedMinor < 1n) {
        throw new BomApiError({ status: 400, code: 'VALIDATION_FAILED', message: 'Enter a valid positive amount.' });
      }
      const key = trackerRef.current.keyFor(intentFingerprint);
      const amount = minorToApiNumber(parsedMinor);
      const trimmedNote = note.trim() || undefined;

      if (mode === 'MARS_TO_MARS') {
        return transfersApi.createInternal(
          {
            fromAccountId,
            toAccountId: toAccountId.trim(),
            amountMinor: amount,
            currency: 'UNI',
            note: trimmedNote,
          },
          key,
        );
      }
      if (!quote) {
        throw new BomApiError({ status: 422, code: 'QUOTE_EXPIRED' });
      }
      if (mode === 'MARS_TO_EARTH') {
        return transfersApi.createMarsToEarth(
          {
            fromAccountId,
            toEarthAccountToken: toEarthToken.trim(),
            quoteId: quote.quoteId,
            amountMinor: amount,
            currency: 'UNI',
            note: trimmedNote,
          },
          key,
        );
      }
      return transfersApi.createEarthToMars(
        {
          fromFundingInstrumentId: fromFundingId,
          toAccountId,
          quoteId: quote.quoteId,
          amountMinor: amount,
          currency: e2mSourceCurrency,
          note: trimmedNote,
        },
        key,
      );
    },
    onSuccess: (created) => {
      trackerRef.current.reset();
      setConfirmOpen(false);
      setSubmitError(null);
      setNote('');
      toast.push({
        tone: 'success',
        title:
          created.direction === 'MARS_TO_MARS'
            ? 'Local transfer settled'
            : 'Interplanetary settlement queued',
        description: `Ref ${created.id.slice(0, 8).toUpperCase()} · ${getTransferStatusLabel(created.status)}`,
      });
      setSelectedTransfer(created);
      void queryClient.invalidateQueries({ queryKey: ['accounts'] });
      void queryClient.invalidateQueries({ queryKey: ['transfers'] });
      setQuoteVersion((v) => v + 1);
    },
    onError: (err) => {
      if (err instanceof BomApiError) {
        setSubmitError(err);
        if (err.code === 'QUOTE_EXPIRED') {
          setQuoteExpired(true);
          setConfirmOpen(false);
        }
        // Keep exact idempotency key on IDEMPOTENCY_IN_PROGRESS / 5xx so retry is safe
        if (err.status >= 400 && err.status < 500 && err.code !== 'IDEMPOTENCY_IN_PROGRESS') {
          trackerRef.current.reset();
        }
      } else {
        setSubmitError(new BomApiError({ status: 0, code: 'DEPENDENCY_UNAVAILABLE' }));
      }
    },
  });

  const canReview = useMemo(() => {
    if (!parsedMinor || parsedMinor < 1n) return false;
    if (mode === 'MARS_TO_MARS') return Boolean(fromAccountId && toAccountId.trim());
    if (!quote || quoteExpired || quoteLoading) return false;
    if (mode === 'MARS_TO_EARTH') return Boolean(fromAccountId && toEarthToken.trim().length >= 8);
    return Boolean(fromFundingId && toAccountId);
  }, [parsedMinor, mode, fromAccountId, toAccountId, quote, quoteExpired, quoteLoading, toEarthToken, fromFundingId]);

  const transitItems = transitQuery.data?.pages.flatMap((p) => p.items) ?? [];

  return (
    <div className="flex flex-col gap-8">
      {/* Orbital FX Strip — asymmetric 12-col prevents awkward wrapping */}
      <Card className="grid grid-cols-1 gap-6 md:grid-cols-12">
        <div className="flex flex-col gap-1 md:col-span-5">
          <span className="font-label text-label-sm uppercase tracking-wider text-on-surface-variant">
            Spot Reference Rate
          </span>
          <span className="font-mono text-[22px] sm:text-mono-lg tabular-nums text-on-surface whitespace-nowrap">
            {quote
              ? `1.0000 ${quote.sourceCurrency} = ${formatFxRate(quote.fxRate, 4)} ${quote.targetCurrency}`
              : mode === 'MARS_TO_MARS'
                ? '1.0000 UNI = 1.0000 UNI'
                : '1.0000 UNI = 1.0000 USD'}
          </span>
          {quote ? (
            <span className="font-mono text-mono-sm text-on-surface-variant" title={`Exact rate: ${quote.fxRate}`}>
              Quote locked until {formatUtcDateTime(quote.expiresAt)}
            </span>
          ) : null}
        </div>

        <div className="flex flex-col gap-1 md:col-span-4">
          <span className="font-label text-label-sm uppercase tracking-wider text-on-surface-variant">
            Active Laser Corridor
          </span>
          <span
            className={`font-mono text-mono-md tabular-nums whitespace-nowrap ${
              link.data?.status === 'MORATORIUM'
                ? 'text-error'
                : link.data?.status === 'DEGRADED'
                  ? 'text-warning-text'
                  : 'text-success-text'
            }`}
          >
            {link.data
              ? `${link.data.status} · ${formatDurationCompact(link.data.oneWayLightTimeSeconds)} OWLT`
              : 'SYNCING CORRIDOR…'}
          </span>
          {link.data ? (
            <span className="font-mono text-mono-sm text-on-surface-variant">
              Distance: {link.data.distanceKm.toLocaleString('en-US')} km
            </span>
          ) : null}
        </div>

        <div className="flex flex-col gap-1 md:col-span-3">
          <span className="font-label text-label-sm uppercase tracking-wider text-on-surface-variant">
            Settlement Policy
          </span>
          <span className="font-mono text-mono-md tabular-nums text-on-surface whitespace-nowrap">
            {mode === 'MARS_TO_MARS' ? 'INSTANT ACID' : 'ASYNC 202 QUEUE'}
          </span>
          <span className="font-mono text-mono-sm text-on-surface-variant">
            Idempotent UUID guarded
          </span>
        </div>
      </Card>

      {/* Asymmetric 6/6 Form + Transit Log so all 3 transit columns fit cleanly without horizontal clipping */}
      <section className="grid grid-cols-1 items-start gap-6 xl:grid-cols-12">
        <Card className="flex flex-col gap-6 xl:col-span-7">
          <div className="flex flex-col gap-3">
            <div>
              <h1 className="font-headline text-headline-md text-on-surface">
                Initiate Settlement
              </h1>
              <p className="font-body text-body-md text-on-surface-variant">
                {mode === 'MARS_TO_MARS'
                  ? 'Local Martian transfers settle atomically in a single ACID transaction, even during solar conjunction.'
                  : 'FX rate and relay fee are quoted server-side prior to optical transmission.'}
              </p>
            </div>

            <Tabs
              ariaLabel="Transfer corridor"
              value={mode}
              onChange={(next) => {
                setMode(next);
                setSubmitError(null);
                trackerRef.current.reset();
              }}
              options={[
                { id: 'MARS_TO_EARTH', label: 'Mars → Earth', badge: 'ASYNC' },
                { id: 'EARTH_TO_MARS', label: 'Earth → Mars', badge: 'ASYNC' },
                { id: 'MARS_TO_MARS', label: 'Mars → Mars', badge: 'INSTANT' },
              ]}
            />
          </div>

          {quoteExpired ? (
            <AlertBanner
              tone="warning"
              title="FX quote expired"
              action={
                <Button variant="secondary" size="sm" onClick={() => setQuoteVersion((v) => v + 1)}>
                  <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>Refresh Quote</span>
                </Button>
              }
            >
              Request a fresh rate lock before transmitting this settlement.
            </AlertBanner>
          ) : null}

          {quote?.conjunctionActive && mode !== 'MARS_TO_MARS' ? (
            <AlertBanner tone="warning" title="Conjunction window active">
              This transfer will enter the store-and-forward queue and transmit automatically when the uplink reopens.
            </AlertBanner>
          ) : null}

          {quote?.afterCutoff && mode !== 'MARS_TO_MARS' ? (
            <AlertBanner tone="info" title="Post 18:00 MTC cut-off rollover">
              Value date advances to MSD {quote.msdValueDate} ({quote.valueDate} UTC).
            </AlertBanner>
          ) : null}

          {submitError ? (
            <AlertBanner tone="error" traceId={submitError.traceId}>
              {submitError.userMessage}
            </AlertBanner>
          ) : null}

          <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
            <FieldShell
              label={`Debit Amount (${quoteCurrencies.source})`}
              htmlFor="tx-amount"
              hint={
                mode !== 'EARTH_TO_MARS' && selectedSourceAccount
                  ? `Available: ${formatMinor(selectedSourceAccount.balanceMinor, selectedSourceAccount.currency)}`
                  : 'Exact 2-decimal precision'
              }
              error={amountInput && !parsedMinor ? 'Use digits with up to 2 decimal places.' : undefined}
            >
              <Input
                id="tx-amount"
                mono
                inputMode="decimal"
                value={amountInput}
                onChange={(e) => setAmountInput(e.target.value)}
                placeholder="2500.00"
              />
            </FieldShell>

            <FieldShell
              label={`Recipient Receives (${quoteCurrencies.target})`}
              htmlFor="tx-receive"
              hint={
                quoteLoading
                  ? 'Fetching authoritative quote…'
                  : quote
                    ? quote.sourceCurrency === quote.targetCurrency ||
                      (quote.fxRate === '1.00000000' && quote.settlementMinor === quote.amountMinor)
                      ? `Plus ${formatMinor(quote.feeMinor, quote.sourceCurrency)} relay fee`
                      : `Includes ${formatMinor(quote.feeMinor, quote.sourceCurrency)} relay fee`
                    : quoteError
                      ? quoteError.userMessage
                      : 'Calculated from live server quote'
              }
            >
              <Input
                id="tx-receive"
                mono
                readOnly
                readOnlyTone
                value={
                  quote
                    ? formatMinor(quote.settlementMinor, quote.targetCurrency, { showCode: false })
                    : '—'
                }
              />
            </FieldShell>
          </div>

          {mode === 'MARS_TO_EARTH' ? (
            <div className="grid grid-cols-1 gap-4 md:grid-cols-3">
              <FieldShell label="Source UNI Account" htmlFor="tx-m2e-from" className="md:col-span-2">
                <Select
                  id="tx-m2e-from"
                  value={fromAccountId}
                  onChange={(e) => setFromAccountId(e.target.value)}
                >
                  {uniAccounts.map((acc) => (
                    <option key={acc.id} value={acc.id}>
                      {acc.accountNumber} ({formatMinor(acc.balanceMinor, acc.currency)})
                    </option>
                  ))}
                </Select>
              </FieldShell>
              <FieldShell label="Target Currency" htmlFor="tx-m2e-curr">
                <Select
                  id="tx-m2e-curr"
                  value={earthTargetCurrency}
                  onChange={(e) => setEarthTargetCurrency(e.target.value as 'USD' | 'GBP')}
                >
                  <option value="USD">USD</option>
                  <option value="GBP">GBP</option>
                </Select>
              </FieldShell>
            </div>
          ) : null}

          {mode === 'MARS_TO_EARTH' ? (
            <FieldShell
              label="Earth Routing IBAN / Relay Token"
              htmlFor="tx-earth-token"
              hint="Minimum 8 characters. Masked on ledger and public tracking views."
            >
              <Input
                id="tx-earth-token"
                mono
                value={toEarthToken}
                onChange={(e) => setToEarthToken(e.target.value)}
              />
            </FieldShell>
          ) : null}

          {mode === 'EARTH_TO_MARS' ? (
            <>
              {fundingInstruments.length === 0 ? (
                <AlertBanner
                  tone="info"
                  action={
                    <Link
                      to="/accounts"
                      className="font-mono text-mono-sm text-primary hover:underline bom-focus rounded-sm"
                    >
                      Add Source →
                    </Link>
                  }
                >
                  Link an Earth funding instrument under Accounts &amp; Funding before sending Earth → Mars.
                </AlertBanner>
              ) : (
                <div className="grid grid-cols-1 gap-4 md:grid-cols-3">
                  <FieldShell label="Earth Funding Source" htmlFor="tx-e2m-fi" className="md:col-span-2">
                    <Select
                      id="tx-e2m-fi"
                      value={fromFundingId}
                      onChange={(e) => {
                        setFromFundingId(e.target.value);
                        const match = fundingInstruments.find((f) => f.id === e.target.value);
                        if (match) setE2mSourceCurrency(match.currency);
                      }}
                    >
                      {fundingInstruments.map((fi) => (
                        <option key={fi.id} value={fi.id}>
                          {fi.kind.replaceAll('_', ' ')} · {fi.maskedDisplay} ({fi.currency})
                        </option>
                      ))}
                    </Select>
                  </FieldShell>
                  <FieldShell label="Credit Account" htmlFor="tx-e2m-to">
                    <Select
                      id="tx-e2m-to"
                      value={toAccountId}
                      onChange={(e) => setToAccountId(e.target.value)}
                    >
                      {uniAccounts.map((acc) => (
                        <option key={acc.id} value={acc.id}>
                          {acc.accountNumber}
                        </option>
                      ))}
                    </Select>
                  </FieldShell>
                </div>
              )}
            </>
          ) : null}

          {mode === 'MARS_TO_MARS' ? (
            <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
              <FieldShell label="From Account (UNI)" htmlFor="tx-m2m-from">
                <Select
                  id="tx-m2m-from"
                  value={fromAccountId}
                  onChange={(e) => setFromAccountId(e.target.value)}
                >
                  {uniAccounts.map((acc) => (
                    <option key={acc.id} value={acc.id}>
                      {acc.accountNumber} ({formatMinor(acc.balanceMinor, acc.currency)})
                    </option>
                  ))}
                </Select>
              </FieldShell>
              <FieldShell
                label="Recipient Account UUID"
                htmlFor="tx-m2m-to"
                hint="Own savings UUID or counterparty Mars account UUID."
              >
                <Input
                  id="tx-m2m-to"
                  mono
                  value={toAccountId}
                  onChange={(e) => setToAccountId(e.target.value)}
                  placeholder="00000000-0000-0000-0000-000000000000"
                />
              </FieldShell>
            </div>
          ) : null}

          <FieldShell label="Reference note (optional)" htmlFor="tx-note">
            <Input
              id="tx-note"
              maxLength={280}
              value={note}
              onChange={(e) => setNote(e.target.value)}
              placeholder="Oxygen habitat quarterly settlement"
            />
          </FieldShell>

          <div className="flex flex-wrap items-center justify-between gap-4 border-t border-outline-variant pt-4">
            <span className="font-mono text-mono-sm tabular-nums text-on-surface-variant">
              {mode === 'MARS_TO_MARS'
                ? 'EST. FINALITY: IMMEDIATE (< 1S)'
                : link.data
                  ? `EST. ROUND-TRIP ACK: +${formatDurationCompact(link.data.roundTripSeconds)}`
                  : 'EST. ROUND-TRIP ACK: SYNCING…'}
            </span>
            <Button disabled={!canReview} onClick={() => setConfirmOpen(true)}>
              <Send className="h-4 w-4" aria-hidden="true" />
              <span>{mode === 'MARS_TO_MARS' ? 'Review Instant Transfer' : 'Transmit Settlement'}</span>
            </Button>
          </div>
        </Card>

        {/* Optical Transit Log */}
        <div className="flex flex-col gap-4 xl:col-span-5 min-w-0">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 className="font-headline text-headline-md text-on-surface">Optical Transit Log</h2>
            <select
              aria-label="Filter transfers by status"
              value={statusFilter}
              onChange={(e) => setStatusFilter(e.target.value as TransferStatus | '')}
              className="rounded-sm border border-outline-variant bg-surface-container px-2.5 py-1 font-mono text-mono-sm text-on-surface bom-focus cursor-pointer"
            >
              <option value="">ALL STATES</option>
              <option value="QUEUED_FOR_EARTH">QUEUED</option>
              <option value="IN_TRANSIT">IN TRANSIT</option>
              <option value="RETRYING">RETRYING</option>
              <option value="SETTLED">SETTLED</option>
              <option value="DEAD_LETTER">DEAD LETTER</option>
              <option value="CANCELLED">CANCELLED</option>
            </select>
          </div>

          {transitQuery.isLoading ? (
            <Skeleton className="h-56 w-full" />
          ) : transitQuery.isError ? (
            <AlertBanner tone="error">Unable to load transfer history.</AlertBanner>
          ) : transitItems.length === 0 ? (
            <EmptyState
              title="No matching settlements"
              description="Submitted local and interplanetary transfers appear here with live journey telemetry."
            />
          ) : (
            <>
              <TableContainer>
                <Table>
                  <TableHead>
                    <tr>
                      <Th className="px-3.5">Ref / MSD</Th>
                      <Th className="px-3.5">Status</Th>
                      <Th className="px-3.5 text-right">Amount</Th>
                    </tr>
                  </TableHead>
                  <TableBody>
                    {transitItems.map((tx) => (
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
                        <Td className="px-3.5 font-mono text-mono-sm tabular-nums whitespace-nowrap">
                          <span>{tx.id.slice(0, 8).toUpperCase()}</span>
                          <span className="block text-[11px] text-on-surface-variant">
                            MSD {tx.msdValueDate} · {tx.direction === 'MARS_TO_MARS' ? 'M2M' : tx.direction === 'MARS_TO_EARTH' ? 'M→E' : 'E→M'}
                          </span>
                        </Td>
                        <Td className="px-3.5">
                          <Badge tone={getTransferStatusTone(tx.status)}>
                            {getTransferStatusLabel(tx.status)}
                          </Badge>
                        </Td>
                        <Td className="px-3.5 font-mono text-mono-sm tabular-nums text-right whitespace-nowrap">
                          {formatMinor(tx.amountMinor, tx.currency, { showCode: false })}
                          <span className="block text-[11px] text-on-surface-variant">
                            {tx.currency}
                          </span>
                        </Td>
                      </Tr>
                    ))}
                  </TableBody>
                </Table>
              </TableContainer>

              {transitQuery.hasNextPage ? (
                <Button
                  variant="secondary"
                  size="sm"
                  disabled={transitQuery.isFetchingNextPage}
                  onClick={() => transitQuery.fetchNextPage()}
                >
                  {transitQuery.isFetchingNextPage ? 'Loading…' : 'Load More Transfers'}
                </Button>
              ) : null}
            </>
          )}
        </div>
      </section>

      <Modal
        open={confirmOpen}
        onClose={() => setConfirmOpen(false)}
        title="Confirm Settlement Transmission"
        description="Verify exact debit, fee, and corridor details. An idempotent UUID key protects against duplicate charges on network retries."
      >
        <div className="flex flex-col gap-4">
          <div className="flex flex-col gap-2 rounded border border-outline-variant bg-surface-container p-4 font-mono text-mono-sm">
            <div className="flex justify-between gap-4">
              <span className="text-on-surface-variant">CORRIDOR</span>
              <span className="text-on-surface">{getDirectionLabel(mode)}</span>
            </div>
            <div className="flex justify-between gap-4">
              <span className="text-on-surface-variant">DEBIT</span>
              <span className="text-on-surface">
                {parsedMinor ? formatMinor(parsedMinor, quoteCurrencies.source) : '—'}
              </span>
            </div>
            {quote ? (
              <>
                <div className="flex justify-between gap-4">
                  <span className="text-on-surface-variant">FEE</span>
                  <span className="text-on-surface">
                    {formatMinor(quote.feeMinor, quote.sourceCurrency)}
                  </span>
                </div>
                <div className="flex justify-between gap-4">
                  <span className="text-on-surface-variant">RECIPIENT NET</span>
                  <span className="text-secondary">
                    {formatMinor(quote.settlementMinor, quote.targetCurrency)}
                  </span>
                </div>
                <div className="flex justify-between gap-4">
                  <span className="text-on-surface-variant">RATE</span>
                  <span className="text-on-surface">{formatFxRate(quote.fxRate, 4)}</span>
                </div>
              </>
            ) : null}
          </div>

          <div className="flex items-center justify-end gap-3">
            <Button variant="secondary" onClick={() => setConfirmOpen(false)}>
              Back
            </Button>
            <Button disabled={submitMutation.isPending} onClick={() => submitMutation.mutate()}>
              {submitMutation.isPending ? 'Transmitting…' : 'Confirm & Transmit'}
            </Button>
          </div>
        </div>
      </Modal>

      <TransferJourneyDrawer
        transfer={selectedTransfer}
        open={Boolean(selectedTransfer)}
        onClose={() => setSelectedTransfer(null)}
      />
    </div>
  );
}
