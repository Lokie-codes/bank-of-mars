import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { transfersApi } from '@/api/endpoints/transfers';
import type { Transfer, TransferJourney } from '@/api/types';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Drawer } from '@/components/ui/Drawer';
import { AlertBanner } from '@/components/ui/AlertBanner';
import { Skeleton } from '@/components/ui/Misc';
import { FieldShell, Textarea } from '@/components/ui/Field';
import { Modal } from '@/components/ui/Modal';
import { BomApiError } from '@/api/errors';
import { IdempotencyTracker } from '@/lib/idempotency';
import { formatMinor, formatFxRate } from '@/lib/money';
import { formatDurationCompact, formatUtcDateTime } from '@/lib/marsTime';
import { useToast } from '@/components/ui/Toast';
import {
  canCancelTransfer,
  getDirectionLabel,
  getTransferStatusLabel,
  getTransferStatusTone,
} from './statusMeta';

export function JourneyTimelineView({ journey }: { journey: TransferJourney }) {
  return (
    <div className="flex flex-col gap-6">
      <div className="grid grid-cols-2 gap-4 rounded border border-outline-variant bg-surface-container p-4">
        <div className="flex flex-col gap-1">
          <span className="font-label text-label-sm uppercase tracking-wider text-on-surface-variant">
            Status
          </span>
          <Badge tone={getTransferStatusTone(journey.status)} className="w-fit">
            {getTransferStatusLabel(journey.status)}
          </Badge>
        </div>
        <div className="flex flex-col gap-1">
          <span className="font-label text-label-sm uppercase tracking-wider text-on-surface-variant">
            Corridor
          </span>
          <span className="font-mono text-mono-sm text-on-surface">
            {getDirectionLabel(journey.direction)}
          </span>
        </div>
        <div className="flex flex-col gap-1">
          <span className="font-label text-label-sm uppercase tracking-wider text-on-surface-variant">
            One-Way Light Time
          </span>
          <span className="font-mono text-mono-sm tabular-nums text-on-surface">
            {formatDurationCompact(journey.lightTimeSeconds)}
          </span>
        </div>
        <div className="flex flex-col gap-1">
          <span className="font-label text-label-sm uppercase tracking-wider text-on-surface-variant">
            Queue Position
          </span>
          <span className="font-mono text-mono-sm tabular-nums text-on-surface">
            {journey.queuePosition !== null && journey.queuePosition !== undefined
              ? `#${journey.queuePosition}`
              : '—'}
          </span>
        </div>
      </div>

      {journey.eta ? (
        <div className="flex flex-col gap-2 rounded border border-outline-variant bg-surface-low p-4">
          <div className="flex items-center justify-between gap-2">
            <span className="font-label text-label-sm uppercase tracking-wider text-on-surface-variant">
              Estimated Settlement Window
            </span>
            <Badge
              tone={
                journey.eta.confidence === 'HIGH'
                  ? 'success'
                  : journey.eta.confidence === 'MORATORIUM_ESTIMATE'
                    ? 'error'
                    : 'warning'
              }
            >
              {journey.eta.confidence.replaceAll('_', ' ')}
            </Badge>
          </div>
          <span className="font-mono text-mono-md tabular-nums text-on-surface">
            {formatUtcDateTime(journey.eta.earthUtc)}
          </span>
          <span className="font-mono text-mono-sm tabular-nums text-on-surface-variant">
            MSD {journey.eta.marsMsd.toFixed(3)} · {journey.eta.marsMtc} MTC
          </span>
        </div>
      ) : null}

      <div className="flex flex-col gap-3">
        <h3 className="font-label text-label-sm uppercase tracking-wider text-on-surface-variant">
          Causal Event Log
        </h3>
        <ol className="flex flex-col gap-3 border-l border-outline-variant pl-4">
          {journey.events.map((ev, idx) => (
            <li key={`${ev.state}-${ev.observedAtUtc}-${idx}`} className="relative flex flex-col gap-1">
              <span
                aria-hidden="true"
                className="absolute -left-[21px] top-1.5 h-2.5 w-2.5 rounded-full border border-outline bg-surface-container-high"
              />
              <div className="flex flex-wrap items-center gap-2">
                <Badge tone={getTransferStatusTone(ev.state)}>
                  {getTransferStatusLabel(ev.state)}
                </Badge>
                <span className="font-mono text-mono-sm text-secondary">{ev.planet}</span>
              </div>
              <span className="font-mono text-mono-sm tabular-nums text-on-surface-variant">
                {formatUtcDateTime(ev.observedAtUtc)} · MSD {ev.observedAtMsd.toFixed(3)}
              </span>
              {ev.note ? (
                <p className="font-body text-body-md text-on-surface">{ev.note}</p>
              ) : null}
            </li>
          ))}
        </ol>
      </div>
    </div>
  );
}

export function TransferJourneyDrawer({
  transfer,
  open,
  onClose,
}: {
  transfer: Transfer | null;
  open: boolean;
  onClose: () => void;
}) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const [cancelOpen, setCancelOpen] = useState(false);
  const [reason, setReason] = useState('');
  const [cancelTracker] = useState(() => new IdempotencyTracker());

  const journeyQuery = useQuery({
    queryKey: ['transfer-journey', transfer?.id],
    queryFn: () => transfersApi.getJourney(transfer!.id),
    enabled: open && Boolean(transfer?.id),
    refetchInterval: open && transfer && !['SETTLED', 'CANCELLED', 'FAILED', 'REVERSED'].includes(transfer.status) ? 10_000 : false,
  });

  const cancelMutation = useMutation({
    mutationFn: () => {
      const payload = { reason: reason.trim() };
      return transfersApi.cancel(transfer!.id, payload, cancelTracker.keyFor({ id: transfer!.id, ...payload }));
    },
    onSuccess: () => {
      cancelTracker.reset();
      setReason('');
      setCancelOpen(false);
      toast.push({ tone: 'success', title: 'Settlement cancelled before dispatch' });
      void queryClient.invalidateQueries({ queryKey: ['transfers'] });
      void queryClient.invalidateQueries({ queryKey: ['accounts'] });
      void queryClient.invalidateQueries({ queryKey: ['transfer-journey', transfer?.id] });
    },
  });

  const cancellable = transfer ? canCancelTransfer(transfer.status, transfer.cancelWindowUntil) : false;

  return (
    <>
      <Drawer
        open={open}
        onClose={onClose}
        title={transfer ? `Settlement ${transfer.id.slice(0, 8).toUpperCase()}` : 'Settlement Journey'}
        subtitle={transfer ? `${getDirectionLabel(transfer.direction)} · MSD ${transfer.msdValueDate}` : undefined}
      >
        {!transfer ? null : (
          <div className="flex flex-col gap-6">
            <div className="flex flex-col gap-2 rounded border border-outline-variant bg-surface-container p-4">
              <span className="font-label text-label-sm uppercase tracking-wider text-on-surface-variant">
                Transfer Summary
              </span>
              <div className="flex flex-wrap items-baseline justify-between gap-2">
                <span className="font-mono text-mono-lg tabular-nums text-on-surface">
                  {formatMinor(transfer.amountMinor, transfer.currency)}
                </span>
                <span className="font-mono text-mono-sm text-on-surface-variant">
                  Fee: {formatMinor(transfer.feeMinor, transfer.currency)}
                </span>
              </div>
              {transfer.settlementAmountMinor != null && transfer.settlementCurrency ? (
                <span className="font-mono text-mono-sm tabular-nums text-secondary">
                  Net settlement: {formatMinor(transfer.settlementAmountMinor, transfer.settlementCurrency)}
                  {transfer.fxRate ? ` @ ${formatFxRate(transfer.fxRate, 4)}` : ''}
                </span>
              ) : null}
              {transfer.toEarthMasked ? (
                <span className="font-mono text-mono-sm text-on-surface-variant">
                  Earth dest: {transfer.toEarthMasked}
                </span>
              ) : null}
            </div>

            {transfer.failureCode ? (
              <AlertBanner tone="error" title="Settlement failure">
                Code: <span className="font-mono">{transfer.failureCode}</span>
              </AlertBanner>
            ) : null}

            {journeyQuery.isLoading ? (
              <div className="flex flex-col gap-3">
                <Skeleton className="h-24 w-full" />
                <Skeleton className="h-40 w-full" />
              </div>
            ) : journeyQuery.isError ? (
              <AlertBanner
                tone="error"
                traceId={journeyQuery.error instanceof BomApiError ? journeyQuery.error.traceId : undefined}
              >
                Unable to load causal timeline.
              </AlertBanner>
            ) : journeyQuery.data ? (
              <JourneyTimelineView journey={journeyQuery.data} />
            ) : null}

            {cancellable ? (
              <div className="border-t border-outline-variant pt-4 flex flex-col gap-2">
                <p className="font-mono text-mono-sm text-on-surface-variant">
                  Cancel window open until {formatUtcDateTime(transfer.cancelWindowUntil!)}
                </p>
                <Button variant="destructive" onClick={() => setCancelOpen(true)}>
                  Cancel Before Dispatch
                </Button>
              </div>
            ) : null}
          </div>
        )}
      </Drawer>

      <Modal
        open={cancelOpen}
        onClose={() => setCancelOpen(false)}
        title="Cancel Queued Settlement"
        description="Compensating ledger entries will restore held funds immediately. Provide an audit reason (10–500 characters)."
      >
        <div className="flex flex-col gap-4">
          {cancelMutation.isError ? (
            <AlertBanner
              tone="error"
              traceId={cancelMutation.error instanceof BomApiError ? cancelMutation.error.traceId : undefined}
            >
              {cancelMutation.error instanceof BomApiError
                ? cancelMutation.error.userMessage
                : 'Unable to cancel settlement.'}
            </AlertBanner>
          ) : null}
          <FieldShell label="Cancellation reason" htmlFor="cancel-reason" hint="Minimum 10 characters.">
            <Textarea
              id="cancel-reason"
              value={reason}
              onChange={(e) => setReason(e.target.value)}
              placeholder="Recipient requested updated routing details before Earth batch departure."
            />
          </FieldShell>
          <div className="flex items-center justify-end gap-3">
            <Button variant="secondary" onClick={() => setCancelOpen(false)}>
              Keep Queued
            </Button>
            <Button
              variant="destructive"
              disabled={reason.trim().length < 10 || cancelMutation.isPending}
              onClick={() => cancelMutation.mutate()}
            >
              {cancelMutation.isPending ? 'Cancelling…' : 'Confirm Cancel'}
            </Button>
          </div>
        </div>
      </Modal>
    </>
  );
}
