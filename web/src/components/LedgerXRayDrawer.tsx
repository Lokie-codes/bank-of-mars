import { useEffect, useMemo, useRef, useState } from 'react';
import {
  BREAK_AMOUNT_MINOR,
  BREAK_RECOVERY_GUIDANCE,
  ERROR_COPY_MAP,
  INTERPLANETARY_FEE_MINOR,
  SEED_GBP_TO_USD_RATE,
  XRAY_META_NOTES,
  buildE2MJournals,
  buildM2EInitiateJournal,
  buildM2MJournal,
  buildSuspenseBreakJournal,
  calculateSourceForTargetMrs,
  formatErrorMessage,
  formatMoney,
  formatMsdExact,
  verifyJournalBatch,
  type ActiveTransferMeta,
  type ControllerSnapshot,
  type JournalPosting,
  type ScenarioId,
  type ScenarioSnapshot,
  type SharedClearingSnapshot,
} from '../domain';
import type { ErrorCode, TransferDirection } from '../types/banking';
import { CloseIcon, SurveyMark } from './Marks';

const QUICK_ERRORS: readonly ErrorCode[] = [
  'QUOTE_EXPIRED',
  'INSUFFICIENT_FUNDS',
  'IDEMPOTENCY_CONFLICT',
  'IDEMPOTENCY_IN_PROGRESS',
  'ILLEGAL_STATE_TRANSITION',
  'ACCOUNT_LOCKED',
  'DEPENDENCY_UNAVAILABLE',
];

const ALL_ERROR_CODES = Object.keys(ERROR_COPY_MAP) as ErrorCode[];

export function LedgerXRayDrawer({
  open,
  onClose,
  returnFocusRef,
  snapshot,
  scenarioId,
  clearing,
  onScenarioChange,
  controllerState,
  activeTransfer,
  activeDirection,
  retryingActive,
  onToggleRetrying,
  onSimulateDeadLetter,
  onToggleBreakDetected,
  onResetCrossing,
}: {
  open: boolean;
  onClose: () => void;
  returnFocusRef: React.RefObject<HTMLButtonElement | null>;
  snapshot: ScenarioSnapshot;
  scenarioId: ScenarioId;
  clearing: SharedClearingSnapshot;
  onScenarioChange: (next: ScenarioId) => void;
  controllerState: ControllerSnapshot;
  activeTransfer: ActiveTransferMeta;
  activeDirection: TransferDirection;
  retryingActive: boolean;
  onToggleRetrying: () => void;
  onSimulateDeadLetter: () => void;
  onToggleBreakDetected: () => void;
  onResetCrossing: () => void;
}) {
  const sheetRef = useRef<HTMLDivElement>(null);
  const closeBtnRef = useRef<HTMLButtonElement>(null);
  const onCloseRef = useRef(onClose);
  const wasOpenRef = useRef(false);
  const [selectedErrorCode, setSelectedErrorCode] = useState<ErrorCode | null>(null);

  onCloseRef.current = onClose;

  const breakActive = clearing.openBreakCount > 0;
  const currentStatus = controllerState.machine.status;
  const canToggleRetrying =
    currentStatus === 'IN_TRANSIT' || currentStatus === 'RETRYING' || retryingActive;

  // Focus transitions run strictly on open false->true and true->false (never on replay ticks).
  useEffect(() => {
    if (open && !wasOpenRef.current) {
      closeBtnRef.current?.focus();
    } else if (!open && wasOpenRef.current) {
      returnFocusRef.current?.focus();
    }
    wasOpenRef.current = open;
  }, [open, returnFocusRef]);

  // Body scroll lock while open (F14).
  useEffect(() => {
    if (!open) return;
    const prevOverflow = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    return () => {
      document.body.style.overflow = prevOverflow;
    };
  }, [open]);

  // Keyboard trap + Esc close.
  useEffect(() => {
    if (!open) return;

    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault();
        onCloseRef.current();
        return;
      }

      if (event.key === 'Tab' && sheetRef.current) {
        const focusable = sheetRef.current.querySelectorAll<HTMLElement>(
          'button:not([disabled]), [href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])',
        );
        if (focusable.length === 0) return;
        const first = focusable[0]!;
        const last = focusable[focusable.length - 1]!;
        if (event.shiftKey && document.activeElement === first) {
          event.preventDefault();
          last.focus();
        } else if (!event.shiftKey && document.activeElement === last) {
          event.preventDefault();
          first.focus();
        }
      }
    };

    window.addEventListener('keydown', handleKeyDown);
    return () => {
      window.removeEventListener('keydown', handleKeyDown);
    };
  }, [open]);

  const journals = useMemo((): JournalPosting[] => {
    const meta = {
      transferId: activeTransfer.id,
      msdValueDate: activeTransfer.msdValueDate,
      earthValueDate: snapshot.clock.earthValueDate,
    };
    const list: JournalPosting[] = [];

    if (activeDirection === 'MARS_TO_MARS') {
      list.push(
        buildM2MJournal({
          ...meta,
          journalId: 'xray-m2m',
          fromAccountNumber: 'MRS-GALE-0001-000014',
          toAccountNumber: activeTransfer.recipientAccountNumber,
          amountMinor: activeTransfer.amountMrsMinor,
          feeMinor: 0n,
        }),
      );
    } else if (activeDirection === 'MARS_TO_EARTH') {
      list.push(
        buildM2EInitiateJournal({
          ...meta,
          journalId: 'xray-m2e',
          fromAccountNumber: 'MRS-GALE-0001-000001',
          amountMinor: activeTransfer.amountMrsMinor,
          feeMinor: INTERPLANETARY_FEE_MINOR,
        }),
      );
    } else {
      const totalGbp = calculateSourceForTargetMrs(
        activeTransfer.amountMrsMinor + INTERPLANETARY_FEE_MINOR,
        'GBP',
        SEED_GBP_TO_USD_RATE,
      ).sourceMinor;
      const e2m = buildE2MJournals({
        ...meta,
        journalId: 'xray-e2m',
        toAccountNumber: activeTransfer.recipientAccountNumber,
        amountMrsMinor: activeTransfer.amountMrsMinor,
        feeMrsMinor: INTERPLANETARY_FEE_MINOR,
        sourceGbpMinor: totalGbp,
      });
      list.push(
        e2m.earthCollectionJournal,
        e2m.marsClearingInJournal,
        e2m.marsCustomerCreditJournal,
      );
    }

    if (breakActive) {
      list.push(
        buildSuspenseBreakJournal({
          ...meta,
          journalId: 'xray-suspense-break',
          clearingAccount: clearing.breakClearingAccount,
          deltaMinor: BREAK_AMOUNT_MINOR,
          reason: `MISSING_LEG pending ACK on ${clearing.breakClearingAccount}`,
        }),
      );
    }

    return list;
  }, [activeDirection, activeTransfer, breakActive, clearing.breakClearingAccount, snapshot]);

  const batchCheck = useMemo(() => verifyJournalBatch(journals), [journals]);

  if (!open) return null;

  const selectedError = selectedErrorCode ? ERROR_COPY_MAP[selectedErrorCode] : null;
  const breakGuidance = controllerState.machine.breakDetected
    ? BREAK_RECOVERY_GUIDANCE[controllerState.machine.breakDetected]
    : null;

  return (
    <div
      className="drawer-backdrop"
      role="presentation"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) {
          onClose();
        }
      }}
    >
      <div
        ref={sheetRef}
        className="drawer-sheet"
        role="dialog"
        aria-modal="true"
        aria-labelledby="xray-dialog-title"
      >
        <div className="drawer-head">
          <div>
            <h2 id="xray-dialog-title" className="drawer-title">
              Engineering / Ledger X-Ray
            </h2>
            <p className="field-hint" style={{ marginTop: 4 }}>
              <span className="mono">ΣDR = ΣCR</span> verified · {batchCheck.journalCount} journals
              · <span className="mono">{snapshot.id}</span>
            </p>
          </div>
          <button
            ref={closeBtnRef}
            type="button"
            className="drawer-close"
            onClick={onClose}
            aria-label="Close Ledger X-Ray"
          >
            <CloseIcon />
          </button>
        </div>

        <div className="drawer-body">
          <section className="drawer-section" aria-labelledby="xray-controls-title">
            <h3 id="xray-controls-title" className="drawer-section-title">
              Scenario and edge-state controls
            </h3>

            <div className="xray-control-groups">
              <div className="xray-control-row" data-row="scenario">
                <span className="xray-control-label">Scenario</span>
                <div className="edge-buttons" role="group" aria-label="Switch scenario">
                  <button
                    type="button"
                    className="edge-btn is-neutral"
                    aria-pressed={scenarioId === 'clear2026'}
                    onClick={() => onScenarioChange('clear2026')}
                  >
                    Clear 2026
                  </button>
                  <button
                    type="button"
                    className="edge-btn is-neutral"
                    aria-pressed={scenarioId === 'conj2028'}
                    onClick={() => onScenarioChange('conj2028')}
                  >
                    Conjunction 2028
                  </button>
                </div>
              </div>
              <div className="xray-control-row" data-row="fault">
                <span className="xray-control-label">Simulate fault</span>
                <div className="edge-buttons" role="group" aria-label="Edge-state controls">
                  <button
                    type="button"
                    className="edge-btn is-caution"
                    aria-pressed={retryingActive || currentStatus === 'RETRYING'}
                    disabled={!canToggleRetrying}
                    onClick={onToggleRetrying}
                  >
                    {retryingActive ? 'Exit RETRYING' : 'RETRYING'}
                  </button>
                  <button
                    type="button"
                    className="edge-btn is-fault"
                    aria-pressed={currentStatus === 'DEAD_LETTER'}
                    disabled={snapshot.moratoriumActive || activeDirection === 'MARS_TO_MARS'}
                    onClick={onSimulateDeadLetter}
                  >
                    DEAD_LETTER
                  </button>
                  <button
                    type="button"
                    className="edge-btn is-fault"
                    aria-pressed={breakActive}
                    onClick={onToggleBreakDetected}
                  >
                    BREAK_DETECTED
                  </button>
                  <button
                    type="button"
                    className="edge-btn is-neutral"
                    onClick={onResetCrossing}
                  >
                    Reset
                  </button>
                </div>
              </div>
            </div>

            {!canToggleRetrying && (
              <p className="field-hint">
                <span className="mono">RETRYING</span> applies only while a transfer is{' '}
                <span className="mono">IN_TRANSIT</span> (current state:{' '}
                <span className="mono">{currentStatus}</span>
                {currentStatus === 'DEAD_LETTER'
                  ? ' — use four-eyes DLQ_RETRY on Journey'
                  : ''}
                ).
              </p>
            )}

            {breakGuidance && (
              <div className="callout-strip is-crimson" role="alert" aria-live="assertive">
                <strong className="mark-inline">
                  <SurveyMark kind="error" size={12} />
                  <span>
                    {breakGuidance.taxonomy} · {breakGuidance.severity} · SLA{' '}
                    {breakGuidance.slaHours}h
                  </span>
                </strong>
                <p style={{ marginTop: 4 }}>{breakGuidance.summaryEnGb}</p>
              </div>
            )}

            <div className="xray-error-preview">
              <p className="field-hint">
                Preview <span className="mono">ErrorResponse.error.code</span> recovery states
                (16 exact <span className="mono">en-GB</span> messages):
              </p>
              <div className="edge-buttons">
                {QUICK_ERRORS.map((code) => (
                  <button
                    key={code}
                    type="button"
                    className="edge-btn is-error-preview"
                    aria-pressed={selectedErrorCode === code}
                    onClick={() =>
                      setSelectedErrorCode((prev) => (prev === code ? null : code))
                    }
                  >
                    {code}
                  </button>
                ))}
              </div>
              <label htmlFor="all-error-codes" className="sr-only">
                Select any of the 16 API error codes
              </label>
              <select
                id="all-error-codes"
                className="inline-select"
                value={selectedErrorCode ?? ''}
                onChange={(e) =>
                  setSelectedErrorCode((e.target.value || null) as ErrorCode | null)
                }
              >
                <option value="">Inspect any of the 16 ErrorResponse codes…</option>
                {ALL_ERROR_CODES.map((code) => (
                  <option key={code} value={code}>
                    {code} (HTTP{' '}
                    {Array.isArray(ERROR_COPY_MAP[code].httpStatus)
                      ? ERROR_COPY_MAP[code].httpStatus.join('/')
                      : ERROR_COPY_MAP[code].httpStatus}
                    )
                  </option>
                ))}
              </select>

              {selectedError && (
                <div
                  className={`callout-strip${
                    selectedError.ariaLive === 'polite' ? ' is-earth' : ' is-crimson'
                  }`}
                  role={selectedError.ariaLive === 'polite' ? 'status' : 'alert'}
                  aria-live={selectedError.ariaLive}
                >
                  <p style={{ fontSize: 11.5, marginBottom: 4 }}>
                    <span className="mono">
                      {selectedError.code} · HTTP{' '}
                      {Array.isArray(selectedError.httpStatus)
                        ? selectedError.httpStatus.join('/')
                        : selectedError.httpStatus}{' '}
                      · aria-live=&quot;{selectedError.ariaLive}&quot; · preserve key:{' '}
                      {selectedError.preserveIdempotencyKey ? 'yes' : 'no'}
                    </span>
                  </p>
                  <p>
                    {formatErrorMessage(selectedError.code, {
                      retryAfterSeconds: 45,
                      shortfallAmount: '51.50',
                      traceId: 'demo-trace-54382',
                    })}
                  </p>
                  <p className="field-hint" style={{ marginTop: 6 }}>
                    Primary recovery action: <strong>{selectedError.primaryActionLabel}</strong>
                  </p>
                </div>
              )}
            </div>
          </section>

          <section className="drawer-section" aria-labelledby="xray-telemetry-title">
            <h3 id="xray-telemetry-title" className="drawer-section-title">
              Telemetry, clocks &amp; API state
            </h3>
            <div className="telemetry-strip mono">
              <div className="telemetry-cell">
                <span className="telemetry-label">Distance</span>
                <span className="telemetry-val">{snapshot.distanceDisplayEnGb}</span>
              </div>
              <div className="telemetry-cell">
                <span className="telemetry-label">OWLT (exact / rounded)</span>
                <span className="telemetry-val">
                  {snapshot.owltExactLabel} / {snapshot.owltRoundedLabel}
                </span>
              </div>
              <div className="telemetry-cell">
                <span className="telemetry-label">SEP / FSPL swing</span>
                <span className="telemetry-val">
                  {snapshot.sepAngleDeg.toFixed(1)}° / 17.26 dB
                </span>
              </div>
              <div className="telemetry-cell">
                <span className="telemetry-label">MSD / MTC exact</span>
                <span className="telemetry-val">
                  {formatMsdExact(snapshot.clock.msd).replace(' ', '\u00A0')} /{' '}
                  {snapshot.clock.mtcExact}
                </span>
              </div>
              <div className="telemetry-cell">
                <span className="telemetry-label">Gale / Hellas / Olympus</span>
                <span className="telemetry-val">
                  {snapshot.clock.colonies.GALE.slice(0, 5)} /{' '}
                  {snapshot.clock.colonies.HELLAS.slice(0, 5)} /{' '}
                  {snapshot.clock.colonies.OLYMPUS.slice(0, 5)}
                </span>
              </div>
              <div className="telemetry-cell">
                <span className="telemetry-label">Recipient account</span>
                <span className="telemetry-val">{activeTransfer.recipientAccountNumber}</span>
              </div>
              <div className="telemetry-cell">
                <span className="telemetry-label">Internal state</span>
                <span className="telemetry-val">{currentStatus}</span>
              </div>
              <div className="telemetry-cell">
                <span className="telemetry-label">Origin-visible state</span>
                <span className="telemetry-val">{controllerState.visibleStatus}</span>
              </div>
              <div className="telemetry-cell">
                <span className="telemetry-label">API response</span>
                <span className="telemetry-val">
                  {activeDirection === 'MARS_TO_MARS' ? '201 Created' : '202 Accepted'}
                </span>
              </div>
            </div>
            <p className="field-hint" style={{ overflowWrap: 'anywhere' }}>
              Idempotency key:{' '}
              <span className="mono">9b4d1e72-8c04-4e2b-9f1a-000000054382</span> (≥30d TTL) · trace:{' '}
              <span className="mono">demo-trace-54382</span> · pendingTimers:{' '}
              <span className="mono">{controllerState.pendingTimerCount}</span> · cert:{' '}
              <span className="mono">{clearing.certificateHash}</span>
            </p>
          </section>

          <section className="drawer-section" aria-labelledby="xray-ledger-title">
            <h3 id="xray-ledger-title" className="drawer-section-title">
              Balanced double-entry journals (ΣDR = ΣCR)
            </h3>

            {journals.map((journal) => (
              <div key={journal.journalId} className="journal-block">
                <div className="journal-meta">
                  <span>
                    <strong>{journal.planet}</strong> · {journal.sourceType} ·{' '}
                    <span className="mono">{journal.journalId}</span>
                  </span>
                  <span className="mono" style={{ color: 'var(--earth-text)' }}>
                    {journal.totalsByCurrency
                      .map(
                        (t) =>
                          `${t.currency} DR=${formatMoney(t.totalDebitMinor, t.currency)} CR=${formatMoney(t.totalCreditMinor, t.currency)}`,
                      )
                      .join(' · ')}
                  </span>
                </div>
                <p className="field-hint" style={{ marginBottom: 8 }}>
                  {journal.description}
                </p>

                <div className="table-scroll">
                  <table className="data-table">
                    <thead>
                      <tr>
                        <th scope="col">Account</th>
                        <th scope="col">Class / Normal</th>
                        <th scope="col">Side</th>
                        <th scope="col" className="num">
                          Amount
                        </th>
                      </tr>
                    </thead>
                    <tbody>
                      {journal.legs.map((leg, idx) => (
                        <tr key={`${journal.journalId}-${leg.accountNumber}-${idx}`}>
                          <td className="mono">{leg.accountNumber}</td>
                          <td className="mono">
                            {leg.accountClass} / {leg.normalSide}
                          </td>
                          <td
                            className="mono"
                            style={{
                              color:
                                leg.side === 'DEBIT'
                                  ? 'var(--earth-text)'
                                  : 'var(--mars-text)',
                            }}
                          >
                            {leg.side}
                          </td>
                          <td className="num mono">
                            {formatMoney(leg.amountMinor, leg.currency)}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </div>
            ))}

            <p className="field-hint" style={{ overflowWrap: 'anywhere' }}>
              Shared gross clearing (matches Status):{' '}
              <span className="mono">
                OUT={formatMoney(clearing.clearingOutMinor, 'MRS')} · IN=
                {formatMoney(clearing.clearingInMinor, 'MRS')} · SUSPENSE=
                {formatMoney(clearing.suspenseMinor, 'MRS')} · DLQ={clearing.dlqDepth}
              </span>{' '}
              (netting prohibited).
            </p>
          </section>

          <section className="drawer-section" aria-labelledby="xray-notes-title">
            <h3 id="xray-notes-title" className="drawer-section-title">
              Engineering &amp; specification notes
            </h3>
            <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
              <p className="field-hint">{XRAY_META_NOTES.storageNote}</p>
              <p className="field-hint">{XRAY_META_NOTES.apiProposalNote}</p>
              <p className="field-hint">{XRAY_META_NOTES.databaseSplitNote}</p>
              <p className="field-hint">{XRAY_META_NOTES.scopeDecisionNote}</p>
              <p className="field-hint">{XRAY_META_NOTES.ephemerisNote}</p>
              <p className="field-hint">{XRAY_META_NOTES.currencySpecNote}</p>
              <p className="field-hint">{XRAY_META_NOTES.idempotencyNote}</p>
              <p className="field-hint">{XRAY_META_NOTES.nettingNote}</p>
              <p className="field-hint">{XRAY_META_NOTES.rescreenNote}</p>
              <p className="field-hint">{XRAY_META_NOTES.demoProvenanceNote}</p>
            </div>
          </section>
        </div>
      </div>
    </div>
  );
}
