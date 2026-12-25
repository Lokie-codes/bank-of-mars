import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  TransferPreviewController,
  buildActiveTransferMeta,
  buildHashPath,
  buildSharedClearingSnapshot,
  createScenarioSnapshot,
  parseHashRoute,
  transitionTransferState,
  type ActiveTransferMeta,
  type AppRoute,
  type ControllerSnapshot,
  type ScenarioId,
} from './domain';
import type { CancelReasonCode, TransferDirection } from './types/banking';
import { ArchitectureView } from './components/ArchitectureView';
import { FooterRegister } from './components/FooterRegister';
import { Header } from './components/Header';
import { JourneyView } from './components/JourneyView';
import { LedgerXRayDrawer } from './components/LedgerXRayDrawer';
import { SendView } from './components/SendView';
import { StatusView } from './components/StatusView';
import { TrackView } from './components/TrackView';

function buildDefaultTransfer(scenarioId: ScenarioId): ActiveTransferMeta {
  const snap = createScenarioSnapshot(scenarioId);
  return buildActiveTransferMeta({
    snapshot: snap,
    direction: 'EARTH_TO_MARS',
    amountMrsMinor: BigInt(snap.sampleTransfer.amountMrsMinor),
    note: scenarioId === 'clear2026' ? 'Happy birthday — see you next sol' : '',
  });
}

const WAVE_TIMINGS = {
  dispatchDelayMs: 900,
  receiverCommitDelayMs: 2_100,
  settleAckDelayMs: 3_400,
};

export function App() {
  const initialHash = useMemo(
    () => (typeof window !== 'undefined' ? parseHashRoute(window.location.hash) : { route: 'journey' as AppRoute, shareToken: null }),
    [],
  );

  const [route, setRoute] = useState<AppRoute>(initialHash.route);
  const [trackedToken, setTrackedToken] = useState<string | null>(initialHash.shareToken);
  const [scenarioId, setScenarioId] = useState<ScenarioId>('clear2026');
  const [xrayOpen, setXrayOpen] = useState(false);
  const [activeDirection, setActiveDirection] = useState<TransferDirection>('EARTH_TO_MARS');
  const [activeTransfer, setActiveTransfer] = useState<ActiveTransferMeta>(() =>
    buildDefaultTransfer('clear2026'),
  );
  const [breakDetected, setBreakDetected] = useState(false);
  const [retryingOverlay, setRetryingOverlay] = useState(false);
  const [deadLetterNotice, setDeadLetterNotice] = useState<string | null>(null);
  const [replayNonce, setReplayNonce] = useState(0);
  const [pendingGlossaryAnchor, setPendingGlossaryAnchor] = useState<string | null>(null);

  const mainRef = useRef<HTMLElement | null>(null);
  const xrayButtonRef = useRef<HTMLButtonElement | null>(null);
  const pendingGlossaryAnchorRef = useRef<string | null>(null);
  const controllerRef = useRef<TransferPreviewController | null>(null);

  if (controllerRef.current === null) {
    controllerRef.current = new TransferPreviewController({ direction: 'EARTH_TO_MARS' });
  }

  const [controllerSnapshot, setControllerSnapshot] = useState<ControllerSnapshot>(() =>
    controllerRef.current!.getState(),
  );

  useEffect(() => {
    const controller = controllerRef.current!;
    const unsubscribe = controller.subscribe((next) => {
      setControllerSnapshot(next);
    });
    return () => {
      unsubscribe();
      controller.dispose();
    };
  }, []);

  // Sync hash routing for Back/Forward/refresh and deep-linked `#/track/:shareToken` (F13, F31).
  useEffect(() => {
    const applyHash = () => {
      const parsed = parseHashRoute(window.location.hash);
      setRoute(parsed.route);
      setTrackedToken(parsed.shareToken);
      if (parsed.route === 'architecture' && pendingGlossaryAnchorRef.current) {
        return;
      }
      window.scrollTo({ top: 0, behavior: 'auto' });
      mainRef.current?.focus({ preventScroll: true });
    };
    window.addEventListener('hashchange', applyHash);
    window.addEventListener('popstate', applyHash);
    return () => {
      window.removeEventListener('hashchange', applyHash);
      window.removeEventListener('popstate', applyHash);
    };
  }, []);

  const navigate = useCallback((nextRoute: AppRoute, shareToken?: string | null) => {
    const targetHash = buildHashPath(nextRoute, shareToken);
    pendingGlossaryAnchorRef.current = null;
    setPendingGlossaryAnchor(null);
    if (typeof window !== 'undefined' && window.location.hash !== targetHash) {
      window.location.hash = targetHash;
    }
    setRoute(nextRoute);
    setTrackedToken(nextRoute === 'track' ? (shareToken ?? null) : null);
    if (typeof window !== 'undefined') {
      window.scrollTo({ top: 0, behavior: 'auto' });
    }
    mainRef.current?.focus({ preventScroll: true });
  }, []);

  const handleOpenGlossary = useCallback((anchorId: string) => {
    pendingGlossaryAnchorRef.current = anchorId;
    const targetHash = buildHashPath('architecture');
    if (typeof window !== 'undefined' && window.location.hash !== targetHash) {
      window.location.hash = targetHash;
    }
    setTrackedToken(null);
    setRoute('architecture');
    setPendingGlossaryAnchor(anchorId);
  }, []);

  useEffect(() => {
    if (route !== 'architecture' || !pendingGlossaryAnchor) return;
    const anchor = pendingGlossaryAnchor;
    setPendingGlossaryAnchor(null);
    const frame = window.requestAnimationFrame(() => {
      const target = document.getElementById(anchor);
      if (target) {
        target.scrollIntoView({ behavior: 'auto', block: 'center' });
      }
      pendingGlossaryAnchorRef.current = null;
    });
    return () => window.cancelAnimationFrame(frame);
  }, [pendingGlossaryAnchor, route]);

  const handleCloseXRay = useCallback(() => {
    setXrayOpen(false);
  }, []);

  const snapshot = useMemo(() => createScenarioSnapshot(scenarioId), [scenarioId]);

  const effectiveControllerState: ControllerSnapshot = useMemo(() => {
    let machine = controllerSnapshot.machine;
    if (retryingOverlay && machine.status === 'IN_TRANSIT') {
      const next = transitionTransferState(
        { ...machine, status: 'IN_TRANSIT', attempts: 1 },
        { type: 'RETRY', error: 'Transient DSN pass loss' },
      );
      if (next.ok) {
        machine = next.state;
      }
    }
    if (breakDetected) {
      machine = { ...machine, breakDetected: 'MISSING_LEG' };
    }
    return {
      ...controllerSnapshot,
      machine,
      visibleStatus:
        retryingOverlay && machine.status === 'RETRYING'
          ? 'RETRYING'
          : controllerSnapshot.visibleStatus,
    };
  }, [breakDetected, controllerSnapshot, retryingOverlay]);

  const clearing = useMemo(
    () =>
      buildSharedClearingSnapshot({
        snapshot,
        activeDirection,
        breakDetected,
        deadLetterCount: effectiveControllerState.machine.status === 'DEAD_LETTER' ? 1 : 0,
      }),
    [activeDirection, breakDetected, effectiveControllerState.machine.status, snapshot],
  );

  function handleScenarioChange(next: ScenarioId) {
    setScenarioId(next);
    setRetryingOverlay(false);
    setDeadLetterNotice(null);
    controllerRef.current?.reset();
    setActiveDirection('EARTH_TO_MARS');
    setActiveTransfer(buildDefaultTransfer(next));
  }

  function handleReplay() {
    setRetryingOverlay(false);
    setDeadLetterNotice(null);
    controllerRef.current?.start({
      direction: activeDirection,
      payeeMatchStatus: 'EXACT_MATCH',
      timings: WAVE_TIMINGS,
    });
    setReplayNonce((n) => n + 1);
  }

  function handlePauseTimers() {
    controllerRef.current?.pauseTimers();
  }

  function handleCancel(reasonCode: CancelReasonCode, note?: string) {
    setRetryingOverlay(false);
    setDeadLetterNotice(null);
    controllerRef.current?.cancel(reasonCode, note);
  }

  function handleDeadLetter() {
    setRetryingOverlay(false);
    const controller = controllerRef.current;
    if (!controller || snapshot.moratoriumActive || activeDirection === 'MARS_TO_MARS') return;
    const status = controller.getState().machine.status;
    const restartedFromTerminal =
      status === 'INITIATED' || status === 'SETTLED' || status === 'CANCELLED';
    if (restartedFromTerminal) {
      controller.start({
        direction: activeDirection,
        payeeMatchStatus: 'EXACT_MATCH',
        timings: WAVE_TIMINGS,
      });
      setDeadLetterNotice(
        'Started a new crossing and simulated a dropped ACK. Pending wave timers cancelled immediately.',
      );
    } else {
      setDeadLetterNotice(
        'Simulated dropped ACK mid-flight. Pending wave timers cancelled immediately.',
      );
    }
    controller.triggerDeadLetter('Correspondent ACK dropped in flight');
  }

  function handleApproveDlqRetry(params: {
    approvalId: string;
    makerId: string;
    checkerId: string;
  }): { ok: boolean; error?: string } {
    const controller = controllerRef.current;
    if (!controller) return { ok: false, error: 'Controller unavailable.' };
    const snap = controller.requeueAfterApproval(params);
    if (snap.machine.status === 'QUEUED_FOR_EARTH') {
      setDeadLetterNotice(
        `Approved four-eyes DLQ_RETRY (${params.makerId} → ${params.checkerId}). Transfer returned to QUEUED_FOR_EARTH.`,
      );
      return { ok: true };
    }
    return {
      ok: false,
      error: snap.lastRejection ?? 'Four-eyes rule violated: checker must differ from maker.',
    };
  }

  function handleToggleRetrying() {
    const status = controllerRef.current?.getState().machine.status;
    if (status === 'IN_TRANSIT') {
      setRetryingOverlay((prev) => !prev);
    }
  }

  function handleReset() {
    setRetryingOverlay(false);
    setBreakDetected(false);
    setDeadLetterNotice(null);
    controllerRef.current?.reset();
  }

  function handleCommitTransfer(meta: ActiveTransferMeta, direction: TransferDirection) {
    setRetryingOverlay(false);
    setDeadLetterNotice(null);
    setActiveTransfer(meta);
    setActiveDirection(direction);
    navigate('journey');
    if (scenarioId === 'clear2026' || direction === 'MARS_TO_MARS') {
      controllerRef.current?.start({
        direction,
        payeeMatchStatus: 'EXACT_MATCH',
        timings: WAVE_TIMINGS,
      });
      setReplayNonce((n) => n + 1);
    } else {
      controllerRef.current?.reset();
    }
  }

  return (
    <div className={`shell${route === 'journey' ? ' has-mars-wash' : ''}`}>
      <div
        className="shell-bg"
        inert={xrayOpen || undefined}
        aria-hidden={xrayOpen || undefined}
      >
        <a className="skip-link" href="#main-content">
          Skip to content
        </a>

        <Header activeRoute={route} onNavigate={(r) => navigate(r)} />

        <main ref={mainRef} id="main-content" className="main-area" tabIndex={-1}>
          {route === 'journey' && (
            <JourneyView
              snapshot={snapshot}
              controllerState={effectiveControllerState}
              activeTransfer={activeTransfer}
              deadLetterNotice={deadLetterNotice}
              replayNonce={replayNonce}
              onReplay={handleReplay}
              onPausePlayback={handlePauseTimers}
              onCancel={handleCancel}
              onTriggerDeadLetter={handleDeadLetter}
              onApproveDlqRetry={handleApproveDlqRetry}
              onReset={handleReset}
              onNavigateSend={() => navigate('send')}
              onOpenTrack={(token) => navigate('track', token)}
              onOpenGlossary={handleOpenGlossary}
            />
          )}

          {route === 'send' && (
            <SendView snapshot={snapshot} onCommitTransfer={handleCommitTransfer} />
          )}

          {route === 'status' && (
            <StatusView
              snapshot={snapshot}
              clearing={clearing}
              onOpenGlossary={handleOpenGlossary}
            />
          )}

          {route === 'architecture' && <ArchitectureView />}

          {route === 'track' && (
            <TrackView
              shareToken={trackedToken ?? activeTransfer.shareToken}
              snapshot={snapshot}
              activeTransfer={activeTransfer}
              controllerState={effectiveControllerState}
              onReturnJourney={() => navigate('journey')}
            />
          )}
        </main>

        <FooterRegister
          snapshot={snapshot}
          scenarioId={scenarioId}
          clearing={clearing}
          onScenarioChange={handleScenarioChange}
          onOpenXRay={() => setXrayOpen(true)}
          xrayButtonRef={xrayButtonRef}
        />
      </div>

      <LedgerXRayDrawer
        open={xrayOpen}
        onClose={handleCloseXRay}
        returnFocusRef={xrayButtonRef}
        snapshot={snapshot}
        scenarioId={scenarioId}
        clearing={clearing}
        onScenarioChange={handleScenarioChange}
        controllerState={effectiveControllerState}
        activeTransfer={activeTransfer}
        activeDirection={activeDirection}
        retryingActive={retryingOverlay}
        onToggleRetrying={handleToggleRetrying}
        onSimulateDeadLetter={handleDeadLetter}
        onToggleBreakDetected={() => setBreakDetected((prev) => !prev)}
        onResetCrossing={handleReset}
      />
    </div>
  );
}
