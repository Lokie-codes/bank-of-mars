import { useEffect, useId, useMemo, useRef, useState } from 'react';
import {
  INTERPLANETARY_FEE_MINOR,
  SEED_GBP_TO_USD_RATE,
  SEND_BRIDGE_BY_DIRECTION,
  SEND_COPY,
  SEND_LEAD_BY_DIRECTION,
  SEND_RECIPIENT_HINT_BY_DIRECTION,
  SEND_RECIPIENT_LABEL_BY_DIRECTION,
  buildActiveTransferMeta,
  buildShareToken,
  calculateFxQuote,
  calculateSourceForTargetMrs,
  evaluateDispatchGuard,
  formatMoney,
  formatMoneySpeech,
  formatMsd,
  getRecipientsForDirection,
  getScenarioCutoffReference,
  getValueDateCutoff,
  parseMajorToMinor,
  type ActiveTransferMeta,
  type ScenarioSnapshot,
} from '../domain';
import type { PayeeMatchStatus, TransferDirection } from '../types/banking';
import { SurveyMark } from './Marks';

const PRESETS = ['50.00', '150.00', '500.00', '1000.00'] as const;

function defaultNoteForContext(
  snapshotId: string,
  direction: TransferDirection,
  recipientId: string,
): string {
  if (snapshotId === 'clear2026' && direction === 'EARTH_TO_MARS' && recipientId === 'maya-exact') {
    return 'Happy birthday — see you next sol';
  }
  return '';
}

export function SendView({
  snapshot,
  onCommitTransfer,
}: {
  snapshot: ScenarioSnapshot;
  onCommitTransfer: (meta: ActiveTransferMeta, direction: TransferDirection) => void;
}) {
  const [direction, setDirection] = useState<TransferDirection>('EARTH_TO_MARS');
  const [amountInput, setAmountInput] = useState('150.00');
  const [recipientId, setRecipientId] = useState(
    () => getRecipientsForDirection('EARTH_TO_MARS')[0]!.id,
  );
  const [simulateAfterCutoff, setSimulateAfterCutoff] = useState(false);
  const [noMatchOverride, setNoMatchOverride] = useState(false);
  const [partialAck, setPartialAck] = useState(false);
  const [unavailableAck, setUnavailableAck] = useState(false);
  const [step, setStep] = useState<'edit' | 'review'>('edit');
  const [note, setNote] = useState(() =>
    defaultNoteForContext(snapshot.id, 'EARTH_TO_MARS', 'maya-exact'),
  );
  const committingRef = useRef(false);

  const alertId = useId();
  const amountErrorId = useId();

  const recipients = useMemo(() => getRecipientsForDirection(direction), [direction]);
  const selectedRecipient = recipients.find((r) => r.id === recipientId) ?? recipients[0]!;

  // Reset contextual default note cleanly when switching scenario to conj2028
  useEffect(() => {
    setNote((prev) => {
      if (
        prev === 'Happy birthday — see you next sol' &&
        (snapshot.id !== 'clear2026' || direction !== 'EARTH_TO_MARS' || selectedRecipient.id !== 'maya-exact')
      ) {
        return '';
      }
      return prev;
    });
  }, [direction, selectedRecipient.id, snapshot.id]);

  // Reset double-submit guard when leaving review
  useEffect(() => {
    if (step === 'edit') {
      committingRef.current = false;
    }
  }, [step]);

  // During active moratorium, remote directory CoP cannot be reached on cross-planet sends
  const effectiveMatchStatus: PayeeMatchStatus =
    snapshot.moratoriumActive && direction !== 'MARS_TO_MARS'
      ? 'UNAVAILABLE'
      : selectedRecipient.matchStatus;

  const parsedMrsMinor = useMemo(() => {
    try {
      const m = parseMajorToMinor(amountInput);
      return m > 0n ? m : null;
    } catch {
      return null;
    }
  }, [amountInput]);

  const feeMrsMinor = direction === 'MARS_TO_MARS' ? 0n : INTERPLANETARY_FEE_MINOR;

  const quoteMath = useMemo(() => {
    if (parsedMrsMinor === null) return null;
    if (direction === 'EARTH_TO_MARS') {
      const gbpTotal = calculateSourceForTargetMrs(
        parsedMrsMinor + feeMrsMinor,
        'GBP',
        SEED_GBP_TO_USD_RATE,
      ).sourceMinor;
      return {
        primaryLabel: 'Recipient receives',
        primaryValue: formatMoney(parsedMrsMinor, 'MRS'),
        primarySpeech: formatMoneySpeech(parsedMrsMinor, 'MRS'),
        debitLabel: 'Total GBP debit (incl. fee)',
        debitValue: formatMoney(gbpTotal, 'GBP'),
        bridgeValue: SEND_BRIDGE_BY_DIRECTION.EARTH_TO_MARS.replace('USD (1.27)', 'USD\u00A0(1.27)').replace('MRS (1.00)', 'MRS\u00A0(1.00)'),
      };
    }
    if (direction === 'MARS_TO_EARTH') {
      const fx = calculateFxQuote({
        direction: 'MARS_TO_EARTH',
        sourceCurrency: 'MRS',
        targetCurrency: 'GBP',
        amountMinor: parsedMrsMinor,
        feeMinor: feeMrsMinor,
        gbpToUsdRate: SEED_GBP_TO_USD_RATE,
      });
      return {
        primaryLabel: 'Recipient receives (indicative)',
        primaryValue: formatMoney(fx.settlementMinor, 'GBP'),
        primarySpeech: formatMoneySpeech(fx.settlementMinor, 'GBP'),
        debitLabel: 'Total MRS debit (incl. fee)',
        debitValue: formatMoney(parsedMrsMinor + feeMrsMinor, 'MRS'),
        bridgeValue: SEND_BRIDGE_BY_DIRECTION.MARS_TO_EARTH.replace('MRS (1.00)', 'MRS\u00A0(1.00)').replace('USD (0.78740157)', 'USD\u00A0(0.78740157)'),
      };
    }
    return {
      primaryLabel: 'Recipient receives',
      primaryValue: formatMoney(parsedMrsMinor, 'MRS'),
      primarySpeech: formatMoneySpeech(parsedMrsMinor, 'MRS'),
      debitLabel: 'Total MRS debit',
      debitValue: formatMoney(parsedMrsMinor, 'MRS'),
      bridgeValue: SEND_BRIDGE_BY_DIRECTION.MARS_TO_MARS,
    };
  }, [direction, feeMrsMinor, parsedMrsMinor]);

  const cutoffRef = useMemo(() => getScenarioCutoffReference(snapshot), [snapshot]);

  const cutoffInfo = useMemo(
    () =>
      getValueDateCutoff(
        simulateAfterCutoff ? cutoffRef.exactUtcIso : snapshot.clock.utc,
      ),
    [cutoffRef.exactUtcIso, simulateAfterCutoff, snapshot.clock.utc],
  );

  const guard = evaluateDispatchGuard({
    payeeMatchStatus: effectiveMatchStatus,
    explicitNoMatchOverride: noMatchOverride,
    explicitPartialMatchAck: partialAck,
    explicitUnavailableOverride: unavailableAck,
  });

  useEffect(() => {
    if (step !== 'review') return;
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault();
        setStep('edit');
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [step]);

  function resetAcksForChange() {
    setNoMatchOverride(false);
    setPartialAck(false);
    setUnavailableAck(false);
    setStep('edit');
  }

  function handleDirectionChange(nextDir: TransferDirection) {
    const nextList = getRecipientsForDirection(nextDir);
    const nextRecipientId = nextList[0]!.id;
    setDirection(nextDir);
    setRecipientId(nextRecipientId);
    setNote(defaultNoteForContext(snapshot.id, nextDir, nextRecipientId));
    resetAcksForChange();
  }

  function handleCommit() {
    if (committingRef.current || !parsedMrsMinor || !guard.allowed) return;
    committingRef.current = true;

    const meta = buildActiveTransferMeta({
      id: `demo-tx-${Date.now().toString(36)}`,
      shareToken: buildShareToken(direction, cutoffInfo.msdValueDate),
      snapshot,
      direction,
      amountMrsMinor: parsedMrsMinor,
      recipientName: selectedRecipient.name,
      recipientLocation: selectedRecipient.location,
      recipientAccountNumber: selectedRecipient.accountNumber,
      msdValueDate: cutoffInfo.msdValueDate,
      afterCutoff: cutoffInfo.afterCutoff,
      payeeMatchStatus: effectiveMatchStatus,
      note: note.trim(),
    });
    onCommitTransfer(meta, direction);
  }

  const canReview = parsedMrsMinor !== null && guard.allowed;

  const leadCopy = SEND_LEAD_BY_DIRECTION[direction];

  return (
    <section className="page-section" aria-labelledby="send-page-title">
      <div className="page-head">
        <h1 id="send-page-title" className="page-title">
          Send money
        </h1>
        <p className="page-lead">{leadCopy}</p>
      </div>

      <div className="send-layout">
        <div>
          <div className="corridor-tabs" role="group" aria-label="Transfer corridor">
            {(
              [
                { id: 'EARTH_TO_MARS', label: 'Earth → Mars (E2M)', shortLabel: 'E2M' },
                { id: 'MARS_TO_MARS', label: 'Mars local (M2M)', shortLabel: 'M2M' },
                { id: 'MARS_TO_EARTH', label: 'Mars → Earth (M2E)', shortLabel: 'M2E' },
              ] as const
            ).map((item) => (
              <button
                key={item.id}
                type="button"
                className="corridor-btn"
                aria-pressed={direction === item.id}
                onClick={() => handleDirectionChange(item.id)}
              >
                <span className="corridor-full">{item.label}</span>
                <span className="corridor-short">{item.shortLabel}</span>
              </button>
            ))}
          </div>

          <div className="field-group">
            <label htmlFor="send-amount-input" className="field-label">
              {SEND_COPY.amountLabel}
            </label>
            <div className="amount-input-row">
              <span className="amount-prefix mono" aria-hidden="true">
                MRS
              </span>
              <input
                id="send-amount-input"
                type="text"
                inputMode="decimal"
                className="amount-input tabular"
                value={amountInput}
                onChange={(e) => {
                  setAmountInput(e.target.value);
                  setStep('edit');
                }}
                aria-invalid={parsedMrsMinor === null}
                aria-describedby={parsedMrsMinor === null ? amountErrorId : undefined}
              />
            </div>
            <p className="field-hint">{SEND_COPY.amountHint}</p>
            {parsedMrsMinor === null && (
              <p id={amountErrorId} className="callout-strip is-crimson" role="alert">
                {SEND_COPY.amountError}
              </p>
            )}
            <div className="preset-row" aria-label="Quick amount presets">
              {PRESETS.map((preset) => {
                const presetMinor = parseMajorToMinor(preset);
                const whole = Number(presetMinor / 100n).toLocaleString('en-GB');
                return (
                  <button
                    key={preset}
                    type="button"
                    className="preset-btn"
                    aria-pressed={parsedMrsMinor === presetMinor}
                    onClick={() => {
                      setAmountInput(preset);
                      setStep('edit');
                    }}
                  >
                    MRS {whole}
                  </button>
                );
              })}
            </div>
          </div>

          <div className="field-group">
            <label htmlFor="send-recipient" className="field-label">
              {SEND_RECIPIENT_LABEL_BY_DIRECTION[direction]}
            </label>
            <select
              id="send-recipient"
              className="inline-select"
              value={selectedRecipient.id}
              onChange={(e) => {
                setRecipientId(e.target.value);
                setNote(defaultNoteForContext(snapshot.id, direction, e.target.value));
                resetAcksForChange();
              }}
              aria-describedby={alertId}
            >
              {recipients.map((r) => (
                <option key={r.id} value={r.id}>
                  {r.name} · {r.location} ({r.accountNumber})
                </option>
              ))}
            </select>
            <p className="field-hint">{SEND_RECIPIENT_HINT_BY_DIRECTION[direction]}</p>

            <div
              id={alertId}
              className={`callout-strip${
                effectiveMatchStatus === 'NO_MATCH'
                  ? ' is-crimson'
                  : effectiveMatchStatus === 'UNAVAILABLE' ||
                      effectiveMatchStatus === 'PARTIAL_MATCH'
                    ? ' is-ochre'
                    : ' is-earth'
              }`}
              role={effectiveMatchStatus === 'EXACT_MATCH' ? 'status' : 'alert'}
              aria-live={effectiveMatchStatus === 'EXACT_MATCH' ? 'polite' : 'assertive'}
            >
              <strong className="mark-inline">
                <SurveyMark
                  kind={
                    effectiveMatchStatus === 'NO_MATCH'
                      ? 'error'
                      : effectiveMatchStatus === 'UNAVAILABLE' ||
                          effectiveMatchStatus === 'PARTIAL_MATCH'
                        ? 'moratorium'
                        : 'settled'
                  }
                  size={12}
                  color={effectiveMatchStatus === 'EXACT_MATCH' ? '#5DA3CF' : undefined}
                />
                <span>CoP status: {effectiveMatchStatus}</span>
              </strong>
              <p style={{ marginTop: 6, overflowWrap: 'anywhere' }}>
                {effectiveMatchStatus === 'UNAVAILABLE'
                  ? SEND_COPY.copUnavailableSummary
                  : selectedRecipient.hint}
              </p>

              {effectiveMatchStatus === 'NO_MATCH' && (
                <label className="check-label is-danger">
                  <input
                    type="checkbox"
                    checked={noMatchOverride}
                    onChange={(e) => setNoMatchOverride(e.target.checked)}
                  />
                  <span>{SEND_COPY.copNoMatchOverrideLabel}</span>
                </label>
              )}

              {effectiveMatchStatus === 'PARTIAL_MATCH' && (
                <label className="check-label">
                  <input
                    type="checkbox"
                    checked={partialAck}
                    onChange={(e) => setPartialAck(e.target.checked)}
                  />
                  <span>{SEND_COPY.copPartialAckLabel}</span>
                </label>
              )}

              {effectiveMatchStatus === 'UNAVAILABLE' && (
                <label className="check-label">
                  <input
                    type="checkbox"
                    checked={unavailableAck}
                    onChange={(e) => setUnavailableAck(e.target.checked)}
                  />
                  <span>{SEND_COPY.copUnavailableAckLabel}</span>
                </label>
              )}
            </div>
          </div>

          <div className="field-group">
            <label htmlFor="send-note" className="field-label">
              {SEND_COPY.noteLabel}
            </label>
            <input
              id="send-note"
              type="text"
              dir="auto"
              className="text-input"
              maxLength={280}
              placeholder={SEND_COPY.notePlaceholder}
              value={note}
              onChange={(e) => setNote(e.target.value)}
            />
            <p className="field-hint">{SEND_COPY.noteHint}</p>
            <label className="check-label">
              <input
                type="checkbox"
                checked={simulateAfterCutoff}
                onChange={(e) => setSimulateAfterCutoff(e.target.checked)}
              />
              <span>
                Simulate {cutoffRef.dateLabel}{' '}
                <span className="mono">18:00:00.000{'\u00A0'}MTC</span> cut-off (
                <span className="mono">
                  {formatMsd(cutoffRef.preMsd).replace(' ', '\u00A0')} →{' '}
                  {formatMsd(cutoffRef.postMsd).replace(' ', '\u00A0')}
                </span>
                )
              </span>
            </label>
          </div>
        </div>

        <aside className="quote-sheet" aria-label="Quote summary">
          <h2 className="section-heading" style={{ marginBottom: 0 }}>
            {step === 'review' ? 'Confirm & arm transfer' : 'Live quote snapshot'}
          </h2>

          <dl className="dl-ledger">
            <div className="dl-row is-total">
              <dt>{quoteMath?.primaryLabel ?? 'Recipient receives'}</dt>
              <dd className="mono" aria-label={quoteMath?.primarySpeech}>
                {quoteMath?.primaryValue ?? '—'}
              </dd>
            </div>
            {quoteMath && (
              <>
                <div className="dl-row">
                  <dt>{quoteMath.debitLabel}</dt>
                  <dd className="mono">{quoteMath.debitValue}</dd>
                </div>
                <div className="dl-row">
                  <dt>FX bridge (seed rate)</dt>
                  <dd className="mono">{quoteMath.bridgeValue}</dd>
                </div>
              </>
            )}
            <div className="dl-row">
              <dt>Transfer fee</dt>
              <dd className="mono">
                {feeMrsMinor === 0n ? 'MRS\u00A00.00 (local)' : formatMoney(feeMrsMinor, 'MRS')}
              </dd>
            </div>
            <div className="dl-row">
              <dt>Settlement mode</dt>
              <dd className="mono">
                {direction === 'MARS_TO_MARS' ? '201 Instant ACID' : '202 Accepted async'}
              </dd>
            </div>
            <div className="dl-row">
              <dt>Value date (Mars)</dt>
              <dd className="mono">
                {formatMsd(cutoffInfo.msdValueDate).replace(' ', '\u00A0')}
                {cutoffInfo.afterCutoff ? ' (next sol)' : ''}
              </dd>
            </div>
            <div className="dl-row">
              <dt>Cut-off rule</dt>
              <dd className="mono">
                {cutoffInfo.mtcExact}{'\u00A0'}MTC · {cutoffInfo.afterCutoff ? 'POST' : 'PRE'}
                {'\u2011'}18:00
              </dd>
            </div>
            <div className="dl-row">
              <dt>ETA</dt>
              <dd className="mono">
                {direction === 'MARS_TO_MARS'
                  ? '<\u00A0200\u00A0ms local'
                  : snapshot.moratoriumActive
                    ? `After ${snapshot.moratoriumEndDisplay} + drain`
                    : `${snapshot.owltRoundedLabel.replace(/ /g, '\u00A0')}\u00A0OWLT (±5 min)`}
              </dd>
            </div>
          </dl>

          {cutoffInfo.afterCutoff && (
            <p className="callout-strip is-ochre" role="status">
              {SEND_COPY.cutoffRolloverNotice}
            </p>
          )}

          {step === 'edit' ? (
            <button
              type="button"
              className="btn-primary"
              disabled={!canReview}
              aria-describedby={effectiveMatchStatus === 'NO_MATCH' ? alertId : undefined}
              onClick={() => setStep('review')}
            >
              {effectiveMatchStatus === 'NO_MATCH' && !noMatchOverride
                ? 'Locked — override required'
                : 'Review transfer'}
            </button>
          ) : (
            <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              <button
                type="button"
                className="btn-primary"
                disabled={!canReview}
                onClick={handleCommit}
              >
                {direction === 'MARS_TO_MARS'
                  ? 'Commit local transfer'
                  : 'Queue & open Journey'}
              </button>
              <button type="button" className="btn-secondary" onClick={() => setStep('edit')}>
                Back to edit (Esc)
              </button>
            </div>
          )}

          <p className="field-hint">{SEND_COPY.quoteFootnote}</p>
        </aside>
      </div>
    </section>
  );
}
