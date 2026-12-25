import { useCallback, useEffect, useId, useMemo, useRef, useState } from 'react';
import {
  CONJUNCTION_CALENDAR_COPY,
  GLOSSARY_BY_KEY,
  JOURNEY_COPY,
  buildCrossingBounds,
  clampElapsedSeconds,
  deriveCausalViewAtElapsed,
  formatCount,
  formatMoney,
  formatMoneyWithA11y,
  formatMsd,
  getNextMilestoneSeconds,
  type ActiveTransferMeta,
  type ControllerSnapshot,
  type ScenarioSnapshot,
} from '../domain';
import type { CancelReasonCode } from '../types/banking';
import { SurveyMark } from './Marks';
import { AstronautRelay, HeliocentricOrrery, type OrbitalPhase } from './OrbitalScene';

const REPLAY_WALL_DURATION_MS = 3_400;

const CANCEL_REASONS: readonly { readonly value: CancelReasonCode; readonly label: string }[] = [
  { value: 'WRONG_RECIPIENT', label: 'Wrong recipient' },
  { value: 'WRONG_AMOUNT', label: 'Wrong amount' },
  { value: 'CHANGED_MIND', label: 'Changed mind' },
  { value: 'DUPLICATE', label: 'Duplicate transfer' },
  { value: 'OTHER', label: 'Other reason' },
];

function formatUtcDateLabel(iso: string | null | undefined): string {
  if (!iso) return '18 May 2030 UTC';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso;
  return `${d.toLocaleDateString('en-GB', {
    day: '2-digit',
    month: 'short',
    year: 'numeric',
    timeZone: 'UTC',
  })} UTC`;
}

function prefersReducedMotion(): boolean {
  if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') {
    return false;
  }
  return window.matchMedia('(prefers-reduced-motion: reduce)').matches;
}

export function JourneyView({
  snapshot,
  controllerState,
  activeTransfer,
  deadLetterNotice,
  replayNonce,
  onReplay,
  onPausePlayback,
  onCancel,
  onTriggerDeadLetter,
  onApproveDlqRetry,
  onReset,
  onNavigateSend,
  onOpenTrack,
  onOpenGlossary,
}: {
  snapshot: ScenarioSnapshot;
  controllerState: ControllerSnapshot;
  activeTransfer: ActiveTransferMeta;
  deadLetterNotice: string | null;
  replayNonce: number;
  onReplay: () => void;
  onPausePlayback: () => void;
  onCancel: (reasonCode: CancelReasonCode, note?: string) => void;
  onTriggerDeadLetter: () => void;
  onApproveDlqRetry: (params: { approvalId: string; makerId: string; checkerId: string }) => {
    ok: boolean;
    error?: string;
  };
  onReset: () => void;
  onNavigateSend: () => void;
  onOpenTrack: (shareToken: string) => void;
  onOpenGlossary?: (anchorId: string) => void;
}) {
  const [cancelReason, setCancelReason] = useState<CancelReasonCode>('CHANGED_MIND');
  const [cancelNote, setCancelNote] = useState('');
  const [copyState, setCopyState] = useState<'idle' | 'copied' | 'fallback'>('idle');
  const [makerId, setMakerId] = useState('ops-maya-1');
  const [checkerId, setCheckerId] = useState('ops-dev-2');
  const [dlqError, setDlqError] = useState<string | null>(null);

  const [elapsedSec, setElapsedSec] = useState(0);
  const [isPlaying, setIsPlaying] = useState(false);
  const [isDragging, setIsDragging] = useState(false);
  const [m2mPulseKey, setM2mPulseKey] = useState(0);

  const dlqSubmittingRef = useRef(false);
  const rafRef = useRef<number | null>(null);
  const lastFrameRef = useRef<number | null>(null);
  const lastHandledNonceRef = useRef(replayNonce);
  const otherInputRef = useRef<HTMLInputElement>(null);
  const shareInputRef = useRef<HTMLInputElement>(null);
  const cancelErrorId = useId();
  const otherLabelId = useId();
  const scrubberId = useId();

  const bounds = useMemo(
    () => buildCrossingBounds(snapshot.clock.utc, snapshot.owltRoundedSeconds, activeTransfer),
    [activeTransfer, snapshot.clock.utc, snapshot.owltRoundedSeconds],
  );

  const internalStatus = controllerState.machine.status;
  const isM2M = activeTransfer.direction === 'MARS_TO_MARS';
  const isM2E = activeTransfer.direction === 'MARS_TO_EARTH';
  const isMoratorium = snapshot.moratoriumActive && !isM2M;
  const isDeadLetter = internalStatus === 'DEAD_LETTER';
  const isCancelled = internalStatus === 'CANCELLED';
  const canCancel = !isM2M && internalStatus === 'QUEUED_FOR_EARTH';

  const stopRaf = useCallback(() => {
    if (rafRef.current !== null) {
      window.cancelAnimationFrame(rafRef.current);
      rafRef.current = null;
    }
    lastFrameRef.current = null;
  }, []);

  // Reset cancel & scrub state whenever transfer or scenario changes (F40).
  useEffect(() => {
    stopRaf();
    setCancelReason('CHANGED_MIND');
    setCancelNote('');
    setCopyState('idle');
    setDlqError(null);
    setIsPlaying(false);
    setIsDragging(false);
    setElapsedSec(0);
    dlqSubmittingRef.current = false;
  }, [activeTransfer.id, snapshot.id, stopRaf]);

  // Freeze playback immediately on DEAD_LETTER or CANCELLED (zero race guarantee).
  useEffect(() => {
    if (isDeadLetter) {
      stopRaf();
      setIsPlaying(false);
      setIsDragging(false);
      setElapsedSec((prev) => (prev >= bounds.ackSec ? prev : bounds.ackSec));
    } else if (isCancelled || internalStatus === 'INITIATED') {
      stopRaf();
      setIsPlaying(false);
      setIsDragging(false);
      if (internalStatus === 'INITIATED') {
        setElapsedSec(0);
      }
    }
  }, [bounds.ackSec, internalStatus, isCancelled, isDeadLetter, stopRaf]);

  // Respond cleanly when App triggers Replay or commits a new crossing.
  useEffect(() => {
    if (replayNonce === lastHandledNonceRef.current) return;
    lastHandledNonceRef.current = replayNonce;
    stopRaf();

    if (isM2M) {
      setM2mPulseKey((k) => k + 1);
      return;
    }
    if (isMoratorium || isDeadLetter) {
      return;
    }
    if (prefersReducedMotion()) {
      setElapsedSec(bounds.totalSec);
      setIsPlaying(false);
      return;
    }
    setElapsedSec(0);
    setIsPlaying(true);
  }, [bounds.totalSec, isDeadLetter, isM2M, isMoratorium, replayNonce, stopRaf]);

  // GPU-friendly rAF loop driving elapsed seconds from 0 -> totalSec across REPLAY_WALL_DURATION_MS.
  useEffect(() => {
    if (!isPlaying || isDragging || isM2M || isMoratorium || isDeadLetter || isCancelled) {
      stopRaf();
      return;
    }

    const rateSecPerMs = bounds.totalSec / REPLAY_WALL_DURATION_MS;

    const tick = (now: number) => {
      if (lastFrameRef.current === null) {
        lastFrameRef.current = now;
      }
      const deltaMs = Math.min(100, now - lastFrameRef.current);
      lastFrameRef.current = now;

      setElapsedSec((prev) => {
        const next = clampElapsedSeconds(prev + deltaMs * rateSecPerMs, bounds.totalSec);
        if (next >= bounds.totalSec) {
          stopRaf();
          setIsPlaying(false);
          return bounds.totalSec;
        }
        return next;
      });

      rafRef.current = window.requestAnimationFrame(tick);
    };

    rafRef.current = window.requestAnimationFrame(tick);
    return stopRaf;
  }, [bounds.totalSec, isCancelled, isDeadLetter, isDragging, isM2M, isMoratorium, isPlaying, stopRaf]);

  // Auto-pause when tab becomes hidden.
  useEffect(() => {
    const onVisibility = () => {
      if (document.visibilityState === 'hidden' && isPlaying) {
        stopRaf();
        setIsPlaying(false);
        onPausePlayback();
      }
    };
    document.addEventListener('visibilitychange', onVisibility);
    return () => document.removeEventListener('visibilitychange', onVisibility);
  }, [isPlaying, onPausePlayback, stopRaf]);

  // Clean up stuck pointer drag state on blur / pointercancel.
  useEffect(() => {
    if (!isDragging) return;
    const endDrag = () => setIsDragging(false);
    window.addEventListener('blur', endDrag);
    window.addEventListener('pointerup', endDrag);
    window.addEventListener('pointercancel', endDrag);
    return () => {
      window.removeEventListener('blur', endDrag);
      window.removeEventListener('pointerup', endDrag);
      window.removeEventListener('pointercancel', endDrag);
    };
  }, [isDragging]);

  // Focus invalid OTHER detail input when validation fails (F23).
  useEffect(() => {
    if (
      controllerState.lastRejection &&
      cancelReason === 'OTHER' &&
      cancelNote.trim().length === 0
    ) {
      otherInputRef.current?.focus();
    }
  }, [cancelNote, cancelReason, controllerState.lastRejection]);

  const causal = useMemo(
    () =>
      deriveCausalViewAtElapsed({
        elapsedSec,
        bounds,
        direction: activeTransfer.direction,
        status: internalStatus,
        isActive: isPlaying || isDragging || controllerState.active,
      }),
    [
      activeTransfer.direction,
      bounds,
      controllerState.active,
      elapsedSec,
      internalStatus,
      isDragging,
      isPlaying,
    ],
  );

  const amountDisplay = formatMoneyWithA11y(activeTransfer.amountMrsMinor, 'MRS');
  const trackUrl =
    typeof window !== 'undefined'
      ? `${window.location.origin}${window.location.pathname}#/track/${encodeURIComponent(activeTransfer.shareToken)}`
      : `#/track/${encodeURIComponent(activeTransfer.shareToken)}`;

  const showReplayBanner =
    isM2M ||
    isPlaying ||
    elapsedSec > 0 ||
    isDeadLetter ||
    isCancelled ||
    internalStatus === 'SETTLED' ||
    internalStatus === 'RETRYING' ||
    controllerState.machine.breakDetected !== null;

  const stepQueued = activeTransfer.timelineSteps[0];
  const stepDispatched = activeTransfer.timelineSteps[1];
  const stepReceived = activeTransfer.timelineSteps[2];
  const stepAck = activeTransfer.timelineSteps[3];
  const stepSettled = activeTransfer.timelineSteps[activeTransfer.timelineSteps.length - 1];

  const outLeft = bounds.milestones[1]?.pct ?? 39.6;
  const outWidth = Math.max(1, (bounds.milestones[2]?.pct ?? 68.9) - outLeft);
  const procLeft = bounds.milestones[2]?.pct ?? 68.9;
  const procWidth = Math.max(0.8, (bounds.milestones[3]?.pct ?? 70.7) - procLeft);
  const retLeft = bounds.milestones[3]?.pct ?? 70.7;
  const retWidth = Math.max(1, 100 - retLeft);

  const otherInvalid =
    cancelReason === 'OTHER' &&
    Boolean(controllerState.lastRejection) &&
    cancelNote.trim().length === 0;

  function handlePauseResume() {
    if (isDeadLetter || isMoratorium || isM2M) return;
    if (isPlaying) {
      stopRaf();
      setIsPlaying(false);
      onPausePlayback();
      return;
    }
    if (prefersReducedMotion()) {
      const next = getNextMilestoneSeconds(elapsedSec, bounds);
      setElapsedSec(next >= bounds.totalSec ? 0 : next);
      onPausePlayback();
      return;
    }
    if (elapsedSec >= bounds.totalSec || isCancelled) {
      onReplay();
      return;
    }
    onPausePlayback();
    setIsPlaying(true);
  }

  function handleStepMilestone() {
    if (isDeadLetter || isMoratorium || isM2M) return;
    stopRaf();
    setIsPlaying(false);
    onPausePlayback();
    const nextSec = getNextMilestoneSeconds(elapsedSec, bounds);
    setElapsedSec(nextSec >= bounds.totalSec && elapsedSec >= bounds.totalSec ? 0 : nextSec);
  }

  function handleJumpMilestone(targetSec: number) {
    if (isDeadLetter || isMoratorium || isM2M) return;
    stopRaf();
    setIsPlaying(false);
    onPausePlayback();
    setElapsedSec(clampElapsedSeconds(targetSec, bounds.totalSec));
  }

  function handleScrubInput(nextVal: number) {
    if (isDeadLetter || isMoratorium || isM2M) return;
    stopRaf();
    setIsPlaying(false);
    onPausePlayback();
    setElapsedSec(clampElapsedSeconds(nextVal, bounds.totalSec));
  }

  async function handleCopyLink() {
    try {
      await navigator.clipboard.writeText(trackUrl);
      setCopyState('copied');
      window.setTimeout(() => setCopyState('idle'), 2400);
    } catch {
      setCopyState('fallback');
      shareInputRef.current?.focus();
      shareInputRef.current?.select();
    }
  }

  function handleApproveRetry() {
    if (dlqSubmittingRef.current) return;
    dlqSubmittingRef.current = true;
    const result = onApproveDlqRetry({
      approvalId: `apr-dlq-${Date.now().toString(36)}`,
      makerId: makerId.trim(),
      checkerId: checkerId.trim(),
    });
    if (!result.ok) {
      setDlqError(result.error ?? JOURNEY_COPY.dlqMissingCheckerError);
    } else {
      setDlqError(null);
      setElapsedSec(0);
    }
    dlqSubmittingRef.current = false;
  }

  const originPlanetShort = isM2E ? 'Mars' : 'Earth';
  const remotePlanetShort = isM2E ? 'Earth' : 'Mars';

  const owltNoBreak = snapshot.owltRoundedLabel.replace(/ /g, '\u00A0');
  const sepNoBreak = `SEP\u00A0${snapshot.sepAngleDeg.toFixed(1)}°`;
  const msdNoBreak = formatMsd(activeTransfer.msdValueDate).replace(' ', '\u00A0');

  const orbitalPhase: OrbitalPhase = isM2M
    ? 'SETTLED'
    : isMoratorium
      ? 'QUEUED'
      : (() => {
          switch (causal.phase) {
            case 'idle':
              return 'IDLE';
            case 'pre-dispatch':
              return 'QUEUED';
            case 'outbound-light':
              return 'OUTBOUND';
            case 'remote-processing':
              return 'MARS_COMMIT';
            case 'return-light':
              return 'RETURN_ACK';
            case 'settled':
              return 'SETTLED';
            case 'cancelled':
              return 'CANCELLED';
            case 'dead-letter':
              return 'DEAD_LETTER';
          }
        })();

  const orbitalProgress =
    orbitalPhase === 'OUTBOUND'
      ? causal.outboundRatio
      : orbitalPhase === 'RETURN_ACK' || orbitalPhase === 'DEAD_LETTER'
        ? causal.returnRatio
        : orbitalPhase === 'MARS_COMMIT' || orbitalPhase === 'SETTLED'
          ? 1
          : 0;

  const isAfterMilestone = (sec: number) => {
    if (elapsedSec === 0 && !isPlaying && internalStatus === 'INITIATED') return true;
    return causal.elapsedSec >= sec;
  };

  return (
    <>
      <section className="journey-stage" aria-labelledby="journey-hero-title">
        <div className="hero-band">
          <div>
            <h1
              id="journey-hero-title"
              className="hero-amount tabular"
              aria-label={amountDisplay.ariaLabel}
            >
              {amountDisplay.text}
            </h1>
            <p className="hero-route">{activeTransfer.routeLabel}</p>
          </div>

          <div className="hero-aside">
            {isM2M ? (
              <p className="hero-summary">
                <strong>201 Instant ACID · &lt;{'\u00A0'}200{'\u00A0'}ms.</strong> Settled directly inside the Mars
                core ledger for <strong>{activeTransfer.recipientName}</strong> (
                {activeTransfer.recipientLocation}) with zero FX fee.
                {snapshot.moratoriumActive
                  ? ` Earth uplink remains in moratorium until ${snapshot.moratoriumEndDisplay} — local Mars banking is unaffected.`
                  : ''}
              </p>
            ) : isMoratorium ? (
              <p className="hero-summary">
                Solar conjunction holds cross-planet uplinks until{' '}
                <strong>{snapshot.moratoriumEndDisplay}</strong> ({sepNoBreak}).{' '}
                <strong>{formatCount(snapshot.queueDepth)}</strong> queued items clear in{' '}
                <strong>~5 min ({formatCount(snapshot.estimatedDrainSeconds)}{'\u00A0'}s)</strong> at 50/s after
                lift. Local Mars transfers run at full speed.
              </p>
            ) : isM2E ? (
              <p className="hero-summary">
                <strong>{activeTransfer.totalDebitFormatted}</strong> total debit (
                {activeTransfer.principalFormatted} + {activeTransfer.feeFormatted} fee) converting
                to <strong>{formatMoney(activeTransfer.payoutGbpMinor ?? 0n, 'GBP')}</strong>{' '}
                indicative UK payout. Confirmed on Mars once Earth’s signed acknowledgement
                returns.
              </p>
            ) : (
              <p className="hero-summary">
                <strong>{activeTransfer.sourceFormatted}</strong> bridged through{' '}
                <strong>{activeTransfer.usdFormatted}</strong> principal (
                {activeTransfer.usdTotalFormatted} incl. fee) and settled asynchronously across two
                independent PostgreSQL ledgers. Confirmed on Earth once the return acknowledgement
                arrives.
              </p>
            )}

            <div className="hero-actions">
              <button
                type="button"
                className="btn-primary"
                onClick={onReplay}
                disabled={isMoratorium}
              >
                {isM2M
                  ? 'Replay local settlement'
                  : isPlaying
                    ? 'Restart crossing'
                    : 'Replay crossing'}
              </button>
              <button type="button" className="btn-secondary" onClick={onNavigateSend}>
                {activeTransfer.ctaLabel}
              </button>
            </div>

            <div className="hero-replay-slot">
              {isMoratorium && !showReplayBanner && (
                <p className="field-hint" style={{ color: 'var(--ochre-text)' }}>
                  Cross-planet uplinks paused until{' '}
                  <span className="mono">{snapshot.moratoriumEndDisplay}</span>.
                </p>
              )}
              {showReplayBanner && (
                <p
                  className={`hero-replay-status${isDeadLetter ? ' is-error' : isMoratorium ? ' is-moratorium' : ''}`}
                  aria-live={isDeadLetter ? 'assertive' : 'polite'}
                >
                  <SurveyMark
                    kind={
                      isDeadLetter
                        ? 'error'
                        : isM2M || causal.originStatus === 'SETTLED'
                          ? 'settled'
                          : isCancelled
                            ? 'queued'
                            : 'dispatched'
                    }
                    size={11}
                  />
                  <span>
                    {isM2M ? (
                      <>
                        Mars core ledger: <strong className="mono">SETTLED</strong> (local ACID commit)
                      </>
                    ) : (
                      <>
                        {originPlanetShort}: <strong className="mono">{causal.originHeadline}</strong>
                        {controllerState.machine.breakDetected ? (
                          <>
                            {' '}· <span className="mono">BREAK_DETECTED ({controllerState.machine.breakDetected})</span>
                          </>
                        ) : null}
                      </>
                    )}
                  </span>
                </p>
              )}
            </div>
          </div>
        </div>

        <section className="axis-section" aria-labelledby="axis-caption">
          <h2 id="axis-caption" className="sr-only">
            {isM2M
              ? 'Local Mars instant settlement timeline'
              : isMoratorium
                ? 'Solar conjunction moratorium schedule'
                : 'Proportional elapsed light-time timeline'}
          </h2>

          <div className="axis-head mono">
            <span>
              {isM2M
                ? `INSTANT LOCAL SETTLEMENT · ${activeTransfer.scenarioDateLabel}`
                : isMoratorium
                  ? `14-SOL UPLINK MORATORIUM · ${snapshot.moratoriumStartUtc?.slice(0, 10) ?? '2028-03-21'} UTC`
                  : `PROPORTIONAL ELAPSED TIME · ${activeTransfer.scenarioDateLabel}`}
            </span>
            <span>
              {isM2M ? (
                <>
                  <strong>Single Mars PostgreSQL ACID commit</strong> · 0.00 fee ·{' '}
                  <strong>&lt;{'\u00A0'}200{'\u00A0'}ms</strong>
                </>
              ) : (
                <>
                  <strong>{snapshot.distanceDisplayEnGb}</strong> · {owltNoBreak}{'\u00A0'}OWLT ·{' '}
                  <strong className={isMoratorium ? 'is-ochre' : undefined}>{sepNoBreak}</strong>{' '}
                  ·{' '}
                  {isMoratorium
                    ? `LIFT ${snapshot.moratoriumEndDisplay}`
                    : `${snapshot.sampleTransfer.totalSubmitToSettledLabel.split(' ')[0]} ${snapshot.sampleTransfer.totalSubmitToSettledLabel.split(' ')[1]} END-TO-END`}
                </>
              )}
            </span>
          </div>

          {isM2M ? (
            <>
              <div className="axis-track-wrap">
                <div className="axis-track">
                  <div className="axis-baseline" />
                  <div
                    key={m2mPulseKey}
                    className={`axis-span-mars-local${m2mPulseKey > 0 ? ' is-pulsing' : ''}`}
                  />
                  <span
                    className="axis-span-label is-ret mono"
                    style={{ left: '0%', width: '100%' }}
                  >
                    Direct local commit inside Mars core DB · unaffected by Earth link state
                  </span>
                  <div className="axis-node" style={{ left: '0%' }} aria-hidden="true">
                    <SurveyMark kind="queued" size={12} color="#D47152" />
                  </div>
                  <div className="axis-node is-end" style={{ left: '100%' }} aria-hidden="true">
                    <SurveyMark kind="settled" size={13} color="#D47152" />
                  </div>
                  <div className="axis-stem down" style={{ left: '0%' }} />
                  <div className="axis-stem down" style={{ left: '100%' }} />
                  <div className="axis-label bot p0 is-mars">
                    <strong>Initiated</strong>
                    <span className="meta mono">{stepQueued?.utc}</span>
                    <span className="meta">Sorted FOR UPDATE lock</span>
                  </div>
                  <div className="axis-label bot p4 is-mars">
                    <strong>Settled</strong>
                    <span className="meta mono">{stepSettled?.utc}</span>
                    <span className="meta">
                      {activeTransfer.recipientName}, {activeTransfer.recipientLocation}
                    </span>
                  </div>
                </div>
              </div>

              <ol className="axis-vertical" aria-label="Local Mars transfer timeline">
                {activeTransfer.timelineSteps.map((step) => (
                  <li key={step.id} className="v-step is-mars">
                    <span className="v-step-mark">
                      <SurveyMark kind={step.markKind} size={12} color="#D47152" />
                    </span>
                    <div className="v-step-head">
                      <span>{step.label}</span>
                      <span className="mono">{step.utc}</span>
                    </div>
                    <p className="v-step-meta">{step.mobileSub}</p>
                  </li>
                ))}
              </ol>
            </>
          ) : !isMoratorium ? (
            <>
              <div className="axis-track-wrap">
                <div className="axis-track">
                  <div className="axis-baseline" />

                  {/* Static dim rails + GPU-composited scaleX progress fills */}
                  <div
                    className="axis-rail-out"
                    style={{ left: `${outLeft}%`, width: `${outWidth}%` }}
                  />
                  <div
                    className="axis-span-out"
                    style={{
                      left: `${outLeft}%`,
                      width: `${outWidth}%`,
                      transform: `scaleX(${
                        elapsedSec === 0 && !isPlaying && internalStatus === 'INITIATED'
                          ? 1
                          : causal.outboundRatio
                      })`,
                    }}
                  />

                  <div
                    className="axis-rail-proc"
                    style={{ left: `${procLeft}%`, width: `${procWidth}%` }}
                  />
                  <div
                    className="axis-span-mars-proc"
                    style={{
                      left: `${procLeft}%`,
                      width: `${procWidth}%`,
                      transform: `scaleX(${
                        elapsedSec === 0 && !isPlaying && internalStatus === 'INITIATED'
                          ? 1
                          : causal.processingRatio
                      })`,
                    }}
                  />

                  <div
                    className="axis-rail-ret"
                    style={{ left: `${retLeft}%`, width: `${retWidth}%` }}
                  />
                  <div
                    className="axis-span-ret"
                    style={{
                      left: `${retLeft}%`,
                      width: `${retWidth}%`,
                      transform: `scaleX(${
                        elapsedSec === 0 && !isPlaying && internalStatus === 'INITIATED'
                          ? 1
                          : causal.returnRatio
                      })`,
                    }}
                  />

                  <span
                    className="axis-span-label is-pre mono"
                    style={{ left: '0%', width: `${outLeft}%` }}
                  >
                    11m 00s cancel window
                  </span>
                  <span
                    className="axis-span-label is-out mono"
                    style={{ left: `${outLeft}%`, width: `${outWidth}%` }}
                  >
                    {snapshot.owltRoundedLabel} outbound light
                  </span>
                  <span
                    className="axis-span-label is-ret mono"
                    style={{ left: `${retLeft}%`, width: `${retWidth}%` }}
                  >
                    {snapshot.owltRoundedLabel} return light
                  </span>

                  {/* Full-width transform rail clipped cleanly inside track bounds */}
                  <div className="signal-packet-clip" aria-hidden="true">
                    <div className="signal-packet-track">
                      <div
                        className="signal-packet-rail"
                        style={{
                          transform: `translate3d(${causal.progressRatio * 100}%, 0, 0)`,
                          opacity: causal.isPacketVisible ? 1 : 0,
                        }}
                      >
                        <div className="signal-packet">
                          <SurveyMark
                            kind={
                              isDeadLetter
                                ? 'error'
                                : causal.phase === 'remote-processing' ||
                                    causal.phase === 'return-light'
                                  ? 'credited'
                                  : 'link-up'
                            }
                            size={14}
                          />
                        </div>
                      </div>
                    </div>
                  </div>

                  {bounds.milestones.map((m, idx) => {
                    const step = activeTransfer.timelineSteps[idx];
                    const nodeColor =
                      m.id === 'ack' && isDeadLetter
                        ? '#E56B70'
                        : step?.isMars && step.markKind === 'credited'
                          ? '#D47152'
                          : undefined;
                    return (
                      <div key={m.id}>
                        <button
                          type="button"
                          className={`axis-node-btn${step?.isEnd ? ' is-end' : ''}`}
                          style={{ left: `${m.pct}%` }}
                          onClick={() => handleJumpMilestone(m.elapsedSec)}
                          disabled={isDeadLetter}
                          aria-label={`Jump to ${m.label} at ${m.utc}`}
                          title={`${m.label} · ${m.utc}`}
                        >
                          <SurveyMark
                            kind={m.id === 'ack' && isDeadLetter ? 'error' : (step?.markKind ?? 'queued')}
                            size={m.id === 'queued' ? 12 : 13}
                            color={nodeColor}
                          />
                        </button>
                        <div
                          className={`axis-stem${step?.isTop ? ' up' : ' down'}`}
                          style={{ left: `${m.pct}%` }}
                        />
                      </div>
                    );
                  })}

                  {stepAck && (
                    <div
                      className={`axis-label top p3${stepAck.isMars ? ' is-mars' : ''}${isAfterMilestone(bounds.ackSec) ? '' : ' is-pending'}`}
                      style={{
                        left: `${bounds.milestones[3]?.pct ?? 70.7}%`,
                        transform: 'translateX(-8%)',
                        textAlign: 'left',
                      }}
                    >
                      <strong>
                        {stepAck.label} ·{' '}
                        <span
                          className="mono"
                          style={{
                            display: 'inline',
                            color: stepAck.isMars ? 'var(--mars-text)' : 'var(--earth-text)',
                          }}
                        >
                          {stepAck.utc}
                        </span>
                      </strong>
                      <span className="meta">{stepAck.sub}</span>
                    </div>
                  )}

                  {stepQueued && (
                    <div className="axis-label bot p0">
                      <strong>{stepQueued.label}</strong>
                      <span className="meta mono">{stepQueued.utc}</span>
                      <span className="meta">{stepQueued.sub}</span>
                    </div>
                  )}
                  {stepDispatched && (
                    <div
                      className={`axis-label bot p1${stepDispatched.isMars ? ' is-mars' : ''}${isAfterMilestone(bounds.dispatchSec) ? '' : ' is-pending'}`}
                      style={{ left: `${bounds.milestones[1]?.pct ?? 39.6}%` }}
                    >
                      <strong>{stepDispatched.label}</strong>
                      <span className="meta mono">{stepDispatched.utc}</span>
                      <span className="meta">{stepDispatched.sub}</span>
                    </div>
                  )}
                  {stepReceived && (
                    <div
                      className={`axis-label bot p2${stepReceived.isMars ? ' is-mars' : ''}${isAfterMilestone(bounds.receiveSec) ? '' : ' is-pending'}`}
                      style={{ left: `${bounds.milestones[2]?.pct ?? 68.9}%` }}
                    >
                      <strong>{stepReceived.label}</strong>
                      <span className="meta mono">{stepReceived.utc}</span>
                      <span className="meta">{stepReceived.sub}</span>
                    </div>
                  )}
                  {stepSettled && (
                    <div
                      className={`axis-label bot p4${isDeadLetter || !isAfterMilestone(bounds.totalSec) ? ' is-pending' : ''}`}
                    >
                      <strong>{stepSettled.label}</strong>
                      <span className="meta mono">{stepSettled.utc}</span>
                      <span className="meta">{stepSettled.sub}</span>
                    </div>
                  )}
                </div>
              </div>

              <ol className="axis-vertical" aria-label="Transfer timeline">
                {activeTransfer.timelineSteps.map((step, idx) => {
                  const m = bounds.milestones[idx];
                  return (
                    <li key={step.id} className={`v-step${step.isMars ? ' is-mars' : ''}`}>
                      <span className="v-step-mark">
                        <SurveyMark
                          kind={step.id === 'ack' && isDeadLetter ? 'error' : step.markKind}
                          size={12}
                          color={
                            step.id === 'ack' && isDeadLetter
                              ? '#E56B70'
                              : step.isMars
                                ? '#D47152'
                                : undefined
                          }
                        />
                      </span>
                      <button
                        type="button"
                        className="v-step-btn"
                        disabled={isDeadLetter}
                        onClick={() => m && handleJumpMilestone(m.elapsedSec)}
                      >
                        <div className="v-step-head">
                          <span>{step.label}</span>
                          <span className="mono">{step.utc}</span>
                        </div>
                        <p className="v-step-meta">{step.mobileSub}</p>
                      </button>
                    </li>
                  );
                })}
              </ol>

              {/* Quiet tucked hairline scrubber & dual-planet causal readout */}
              <div className="scrubber-bar">
                <div className="scrubber-controls">
                  <button
                    type="button"
                    className="scrubber-btn"
                    onClick={handlePauseResume}
                    disabled={isDeadLetter}
                  >
                    {isPlaying
                      ? 'Pause'
                      : elapsedSec > 0 && elapsedSec < bounds.totalSec && !isCancelled
                        ? 'Resume'
                        : 'Play'}
                  </button>
                  <button
                    type="button"
                    className="scrubber-btn"
                    onClick={handleStepMilestone}
                    disabled={isDeadLetter}
                  >
                    Step
                  </button>
                </div>

                <div className="scrubber-track-cell">
                  <label htmlFor={scrubberId} className="sr-only">
                    Scrub elapsed transfer time in seconds
                  </label>
                  <input
                    id={scrubberId}
                    type="range"
                    className="axis-scrubber"
                    min={0}
                    max={bounds.totalSec}
                    step={1}
                    value={Math.round(causal.elapsedSec)}
                    disabled={isDeadLetter}
                    aria-valuetext={`${causal.elapsedLabel} (${causal.utcClock}) — ${originPlanetShort}: ${causal.originHeadline}; ${remotePlanetShort}: ${causal.remoteHeadline}`}
                    onPointerDown={() => {
                      stopRaf();
                      setIsPlaying(false);
                      setIsDragging(true);
                      onPausePlayback();
                    }}
                    onPointerUp={() => setIsDragging(false)}
                    onPointerCancel={() => setIsDragging(false)}
                    onLostPointerCapture={() => setIsDragging(false)}
                    onChange={(e) => handleScrubInput(Number(e.target.value))}
                  />
                </div>

                <div className="scrubber-readout mono">
                  <span className="scrubber-time">
                    {causal.elapsedLabel} / {causal.totalLabel} · <strong>{causal.utcClock}</strong>
                  </span>
                  <span className="scrubber-origin">
                    {originPlanetShort}: {causal.originHeadline}
                  </span>
                  <span className="scrubber-remote">
                    {remotePlanetShort}: {causal.remoteHeadline}
                  </span>
                </div>
              </div>
            </>
          ) : (
            <>
              <div className="axis-track-wrap">
                <div className="axis-track">
                  <div className="axis-baseline" />
                  <div className="axis-span-moratorium" />
                  <div className="axis-span-drain" />

                  <span className="axis-span-label is-moratorium mono">
                    14 sols (1,242,853 s) · {snapshot.queueDepth.toLocaleString('en-GB')} queued ·
                    uplinks paused
                  </span>

                  <div className="axis-node" style={{ left: '0%' }} aria-hidden="true">
                    <SurveyMark kind="moratorium" size={14} color="#D9A441" />
                  </div>
                  <div className="axis-node" style={{ left: '96%' }} aria-hidden="true">
                    <SurveyMark kind="dispatched" size={13} color="#5DA3CF" />
                  </div>
                  <div className="axis-node is-end" style={{ left: '100%' }} aria-hidden="true">
                    <SurveyMark kind="settled" size={13} />
                  </div>

                  <div className="axis-stem down" style={{ left: '0%' }} />
                  <div className="axis-stem down" style={{ left: '96%' }} />
                  <div className="axis-stem up" style={{ left: '100%' }} />

                  <div className="axis-label top p4">
                    <strong>Drain complete</strong>
                    <span className="meta mono">{snapshot.drainSummaryLabel}</span>
                  </div>
                  <div className="axis-label bot p0 is-ochre">
                    <strong>Moratorium starts</strong>
                    <span className="meta mono">21 Mar 2028 UTC</span>
                    <span className="meta">Local Mars M2M stays live</span>
                  </div>
                  <div
                    className="axis-label bot"
                    style={{ left: '96%', transform: 'translateX(-88%)', textAlign: 'right' }}
                  >
                    <strong>Estimated lift &amp; T+0 rescreen</strong>
                    <span className="meta mono">{snapshot.moratoriumEndDisplay}</span>
                    <span className="meta">Weighted drain at 50 tx/s</span>
                  </div>
                </div>
              </div>

              <ol className="axis-vertical is-moratorium" aria-label="Conjunction moratorium timeline">
                <li className="v-step is-ochre">
                  <span className="v-step-mark">
                    <SurveyMark kind="moratorium" size={13} color="#D9A441" />
                  </span>
                  <div className="v-step-head">
                    <span>Moratorium starts</span>
                    <span className="mono">21 Mar 2028 UTC</span>
                  </div>
                  <p className="v-step-meta">
                    SEP drops to {snapshot.sepAngleDeg.toFixed(1)}°. Local Mars M2M stays instant.
                  </p>
                </li>
                <li className="v-step is-ochre">
                  <span className="v-step-mark">
                    <SurveyMark kind="queued" size={12} color="#D9A441" />
                  </span>
                  <div className="v-step-head">
                    <span>Queue holds safely</span>
                    <span className="mono">{snapshot.queueDepth.toLocaleString('en-GB')}</span>
                  </div>
                  <p className="v-step-meta">
                    14 sols (1,242,853 s) buffered cleanly in Earth &amp; Mars clearing queues.
                  </p>
                </li>
                <li className="v-step">
                  <span className="v-step-mark">
                    <SurveyMark kind="settled" size={12} />
                  </span>
                  <div className="v-step-head">
                    <span>Lift &amp; drain</span>
                    <span className="mono">{snapshot.moratoriumEndDisplay}</span>
                  </div>
                  <p className="v-step-meta">
                    T0_PRE_DRAIN_RESCREEN runs before {snapshot.drainSummaryLabel} at 50 tx/s.
                  </p>
                </li>
              </ol>
            </>
          )}

          <div className="axis-foot mono">
            <span>
              {isM2M ? (
                <>
                  Settlement: <strong>201 Instant ACID</strong> ·{' '}
                  {snapshot.moratoriumActive
                    ? 'Earth link moratorium does not affect local Mars banking'
                    : 'Zero Earth clearing legs touched'}
                </>
              ) : isMoratorium ? (
                <>
                  Window: <strong>14 sols</strong> · Reconciliation{' '}
                  <strong className="is-ochre">IN_FLIGHT_ONLY</strong> (lag 14 sols · drain
                  expanded for legibility)
                </>
              ) : (
                <>
                  Scale: 100% = <strong>{bounds.totalSec.toLocaleString('en-GB')} s</strong> (202
                  Accepted async)
                </>
              )}
            </span>
            <span>
              {snapshot.moratoriumActive ? (
                <>
                  Active moratorium · lifts <strong>{snapshot.moratoriumEndDisplay}</strong> · Next
                  conjunction{' '}
                  <strong>
                    {formatUtcDateLabel(snapshot.publicStatus.nextConjunctionStartAt)}
                  </strong>
                </>
              ) : (
                <>
                  Cut-off <strong>18:00:00{'\u00A0'}MTC</strong> · Next conjunction{' '}
                  <strong>21 Mar 2028 UTC</strong> (lift ~04 Apr 2028 UTC)
                </>
              )}
            </span>
          </div>
        </section>
      </section>

      <section className="orbital-band" aria-labelledby="orbital-band-title">
        <div className="orbital-section-head">
          <h2 id="orbital-band-title" className="section-heading">
            Heliocentric alignment &amp; surface relay
          </h2>
          <p className="field-hint" style={{ display: 'inline-flex', flexWrap: 'wrap', alignItems: 'baseline', gap: '4px 12px' }}>
            <span className="mono">{snapshot.distanceDisplayEnGb}</span>
            {onOpenGlossary ? (
              <>
                <button
                  type="button"
                  className="btn-quiet mono"
                  onClick={() => onOpenGlossary(GLOSSARY_BY_KEY.OWLT.anchorId)}
                >
                  {owltNoBreak}{'\u00A0'}OWLT
                </button>
                <button
                  type="button"
                  className="btn-quiet mono"
                  onClick={() => onOpenGlossary(GLOSSARY_BY_KEY.SEP.anchorId)}
                >
                  {sepNoBreak}
                </button>
              </>
            ) : (
              <>
                <span className="mono">{owltNoBreak}{'\u00A0'}OWLT</span>
                <span className="mono">{sepNoBreak}</span>
              </>
            )}
          </p>
        </div>

        <div className="orbital-grid is-balanced">
          <div className="orbital-panel">
            <HeliocentricOrrery
              scenarioId={snapshot.id}
              phase={orbitalPhase}
              progress={orbitalProgress}
              direction={activeTransfer.direction}
            />
          </div>
          <div className="astronaut-anchor">
            <AstronautRelay
              scenarioId={snapshot.id}
              phase={orbitalPhase}
              direction={activeTransfer.direction}
            />
          </div>
        </div>
      </section>

      <section className="journey-controls-band" aria-labelledby="journey-controls-heading">
        <div>
          <h2 id="journey-controls-heading" className="section-heading">
            Crossing controls &amp; tracking link
          </h2>
          <div className="control-grid">
            <div className="control-row">
              <div className="cancel-controls-pair">
                <label htmlFor="cancel-reason-select" className="sr-only">
                  Cancellation reason
                </label>
                <select
                  id="cancel-reason-select"
                  className="inline-select"
                  value={cancelReason}
                  onChange={(e) => setCancelReason(e.target.value as CancelReasonCode)}
                  disabled={!canCancel}
                >
                  {CANCEL_REASONS.map((reason) => (
                    <option key={reason.value} value={reason.value}>
                      {reason.label}
                    </option>
                  ))}
                </select>
                <button
                  type="button"
                  className="btn-secondary"
                  disabled={!canCancel}
                  onClick={() => onCancel(cancelReason, cancelNote)}
                >
                  Cancel transfer
                </button>
              </div>

              {cancelReason === 'OTHER' && canCancel && (
                <div className="other-reason-field">
                  <label id={otherLabelId} htmlFor="cancel-other-input" className="field-label">
                    Reason detail (required for Other)
                  </label>
                  <input
                    ref={otherInputRef}
                    id="cancel-other-input"
                    type="text"
                    dir="auto"
                    className="text-input"
                    placeholder="Enter reason"
                    aria-invalid={otherInvalid}
                    aria-describedby={otherInvalid ? cancelErrorId : undefined}
                    value={cancelNote}
                    onChange={(e) => setCancelNote(e.target.value)}
                  />
                </div>
              )}

              <span className="field-hint">
                {isM2M
                  ? 'Local M2M commits immediately — reversals require operations review.'
                  : canCancel
                    ? `Pre-dispatch window open (${stepQueued?.utc ?? '17:04:00Z'}–${stepDispatched?.utc ?? '17:15:00Z'}).`
                    : internalStatus === 'CANCELLED'
                      ? 'Cancelled before batch left origin; funds refunded.'
                      : `Available only while queued prior to ${stepDispatched?.utc ?? '17:15:00Z'} dispatch.`}
              </span>
            </div>

            {controllerState.lastRejection && (
              <p
                id={cancelErrorId}
                className="callout-strip is-crimson"
                role="alert"
                aria-live="assertive"
                style={{ marginTop: 0 }}
              >
                {controllerState.lastRejection}
              </p>
            )}

            <div className="control-row">
              <button
                type="button"
                className="btn-quiet is-danger"
                onClick={onTriggerDeadLetter}
                disabled={isDeadLetter || isM2M || isMoratorium}
              >
                <SurveyMark kind="error" size={11} />
                <span>Simulate DEAD_LETTER</span>
              </button>
              <button type="button" className="btn-quiet" onClick={onReset}>
                Reset crossing
              </button>
              {isMoratorium && (
                <span className="field-hint">{JOURNEY_COPY.moratoriumNoDlqHint}</span>
              )}
              {isM2M && <span className="field-hint">{JOURNEY_COPY.m2mUnavailableDlqHint}</span>}
            </div>

            {isDeadLetter && (
              <div className="dlq-recovery-box">
                <p className="field-label">{JOURNEY_COPY.dlqHeading}</p>
                <div className="dlq-inputs-row">
                  <div className="dlq-field">
                    <label htmlFor="dlq-maker-input" className="field-hint">
                      Maker ID
                    </label>
                    <input
                      id="dlq-maker-input"
                      type="text"
                      className="text-input mono"
                      value={makerId}
                      onChange={(e) => {
                        setMakerId(e.target.value);
                        setDlqError(null);
                      }}
                    />
                  </div>
                  <div className="dlq-field">
                    <label htmlFor="dlq-checker-input" className="field-hint">
                      Checker ID
                    </label>
                    <input
                      id="dlq-checker-input"
                      type="text"
                      className="text-input mono"
                      value={checkerId}
                      onChange={(e) => {
                        setCheckerId(e.target.value);
                        setDlqError(null);
                      }}
                    />
                  </div>
                  <button type="button" className="btn-secondary" onClick={handleApproveRetry}>
                    {JOURNEY_COPY.dlqButton}
                  </button>
                </div>
                {dlqError && (
                  <p className="field-hint" role="alert" style={{ color: 'var(--crimson-text)' }}>
                    {dlqError}
                  </p>
                )}
              </div>
            )}

            <div>
              <label
                htmlFor="share-link-input"
                className="field-label"
                style={{ display: 'block', marginBottom: 8 }}
              >
                Read-only recipient tracking link
              </label>
              <div className="share-box">
                <input
                  ref={shareInputRef}
                  id="share-link-input"
                  type="text"
                  readOnly
                  className="share-url-input mono"
                  value={trackUrl}
                  onFocus={(e) => e.currentTarget.select()}
                />
                <div style={{ display: 'flex', gap: 14, flexShrink: 0, alignItems: 'center' }}>
                  <button type="button" className="btn-quiet" onClick={handleCopyLink}>
                    {copyState === 'copied' ? 'Copied' : 'Copy link'}
                  </button>
                  <button
                    type="button"
                    className="btn-quiet"
                    onClick={() => onOpenTrack(activeTransfer.shareToken)}
                  >
                    Open view
                  </button>
                </div>
              </div>
              {copyState === 'fallback' && (
                <p
                  className="field-hint"
                  role="status"
                  style={{ color: 'var(--ochre-text)', marginTop: 6 }}
                >
                  Clipboard unavailable — select and copy the link manually.
                </p>
              )}
              <p className="field-hint" style={{ marginTop: 6 }}>
                {JOURNEY_COPY.sharePrivacyNotePrefix} Value date:{' '}
                {onOpenGlossary ? (
                  <button
                    type="button"
                    className="btn-quiet mono"
                    onClick={() => onOpenGlossary(GLOSSARY_BY_KEY.MSD.anchorId)}
                  >
                    {msdNoBreak}
                  </button>
                ) : (
                  <span className="mono">{msdNoBreak}</span>
                )}
                {activeTransfer.afterCutoff ? ' (post-18:00\u00A0MTC rollover)' : ''} · Transfer{' '}
                <span className="mono">{formatMoney(activeTransfer.amountMrsMinor, 'MRS')}</span>.
              </p>
            </div>
          </div>
        </div>

        <div>
          <h2 className="section-heading">
            {isM2M
              ? 'Why Mars-local transfers settle instantly'
              : isMoratorium
                ? 'Why the crossing waits for the moratorium lift'
                : `Why ${isM2E ? 'Mars' : 'Earth'} waits for the return wave`}
          </h2>
          {isM2M ? (
            <p className="causality-note">
              Both sender and recipient accounts live inside the same Mars PostgreSQL 16 database.
              Locking both rows in sorted UUID order lets the ledger debit, credit, and commit in a
              single ACID transaction without crossing interplanetary space — even during a 14-sol
              solar conjunction.
            </p>
          ) : isMoratorium ? (
            <p className="causality-note">
              During solar conjunction the Sun–Earth–Mars angle falls to{' '}
              <strong>{snapshot.sepAngleDeg.toFixed(1)}°</strong>, forcing a 14-sol uplink command
              moratorium starting <span className="mono">21 Mar 2028 UTC</span>. Rather than drop
              or guess delivery, instructions stay durably queued until{' '}
              <strong>{snapshot.moratoriumEndDisplay}</strong>, pass T+0 sanctions rescreening, and
              clear in <strong>~5 min ({snapshot.estimatedDrainSeconds} s)</strong> at 50 tx/s.
            </p>
          ) : (
            <p className="causality-note">
              {activeTransfer.recipientName}’s account ({activeTransfer.recipientLocation}) is
              credited at <span className="mono">{stepReceived?.utc}</span> —{' '}
              <strong>{snapshot.owltRoundedLabel}</strong> after dispatch. Because the signed
              acknowledgement also travels at light speed, {originPlanetShort} keeps
              showing <span className="mono">IN_TRANSIT</span> from{' '}
              <span className="mono">{stepDispatched?.utc}</span> until{' '}
              <span className="mono">{stepSettled?.utc}</span>. Reporting receipt earlier would
              claim information moved faster than light.
            </p>
          )}

          {deadLetterNotice && !isDeadLetter && (
            <p className="callout-strip is-earth" role="status" aria-live="polite">
              {deadLetterNotice}
            </p>
          )}

          {isDeadLetter && (
            <div className="callout-strip is-crimson" role="alert" aria-live="assertive">
              <strong className="mark-inline">
                <SurveyMark kind="error" size={12} />
                DEAD_LETTER — ACK dropped
              </strong>
              <p style={{ marginTop: 6 }}>
                {deadLetterNotice ?? JOURNEY_COPY.dlqNoticeFallback}{' '}
                Funds stay visible in gross clearing pending four-eyes{' '}
                {onOpenGlossary ? (
                  <button
                    type="button"
                    className="btn-quiet mono"
                    onClick={() => onOpenGlossary(GLOSSARY_BY_KEY.DLQ.anchorId)}
                  >
                    DLQ_RETRY
                  </button>
                ) : (
                  <span className="mono">DLQ_RETRY</span>
                )}{' '}
                approval above.
              </p>
            </div>
          )}

          {isMoratorium && snapshot.ephemerisCalendarNote && (
            <div className="callout-strip is-ochre" role="status" aria-live="polite">
              <strong className="mark-inline">
                <SurveyMark kind="moratorium" size={12} />
                {CONJUNCTION_CALENDAR_COPY.heading}
              </strong>
              <p style={{ marginTop: 6 }}>{snapshot.ephemerisCalendarNote}</p>
            </div>
          )}
        </div>
      </section>
    </>
  );
}
