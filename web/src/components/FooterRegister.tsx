import type { RefObject } from 'react';
import {
  DEMO_DISCLOSURE_LABEL,
  formatMsd,
  type ScenarioId,
  type ScenarioSnapshot,
  type SharedClearingSnapshot,
} from '../domain';
import { SurveyMark } from './Marks';

export function FooterRegister({
  snapshot,
  scenarioId,
  clearing,
  onScenarioChange,
  onOpenXRay,
  xrayButtonRef,
}: {
  snapshot: ScenarioSnapshot;
  scenarioId: ScenarioId;
  clearing: SharedClearingSnapshot;
  onScenarioChange: (next: ScenarioId) => void;
  onOpenXRay: () => void;
  xrayButtonRef: RefObject<HTMLButtonElement | null>;
}) {
  const isMoratorium = snapshot.moratoriumActive;
  const hasBreak = clearing.openBreakCount > 0;
  const earthHhMm = snapshot.clock.utc.slice(11, 16);
  const galeHhMm = snapshot.clock.colonies.GALE.slice(0, 5);
  const formattedMsd = formatMsd(snapshot.clock.msdFloor).replace(' ', '\u00A0');

  const stateClass = hasBreak ? ' is-error' : isMoratorium ? ' is-moratorium' : '';

  return (
    <footer className="bottom-register">
      <div className="bottom-register-inner">
        <div className="reg-left">
          <span className="reg-clock mono">
            <strong>{earthHhMm}{'\u00A0'}GMT</strong> · {formattedMsd} · Gale{' '}
            <strong>{galeHhMm}{'\u00A0'}LMST</strong>
          </span>

          <span className={`reg-link-state mark-inline${stateClass}`} aria-live="polite">
            <SurveyMark
              kind={hasBreak ? 'error' : isMoratorium ? 'moratorium' : 'link-up'}
              size={10}
            />
            <strong>
              {hasBreak
                ? `Break detected · ${clearing.openBreakCount} open`
                : isMoratorium
                  ? `Moratorium · lifts ${snapshot.moratoriumEndDisplay}`
                  : 'Link up · 0 breaks'}
            </strong>
          </span>

          <div className="reg-scenarios" role="group" aria-label="Illustrative scenario">
            <button
              type="button"
              className="scen-btn"
              aria-pressed={scenarioId === 'clear2026'}
              onClick={() => onScenarioChange('clear2026')}
            >
              Clear 2026
            </button>
            <button
              type="button"
              className="scen-btn is-conj"
              aria-pressed={scenarioId === 'conj2028'}
              onClick={() => onScenarioChange('conj2028')}
            >
              Conjunction 2028
            </button>
          </div>
        </div>

        <div className="reg-right">
          <span className="reg-disclosure">{DEMO_DISCLOSURE_LABEL}</span>
          <button
            ref={xrayButtonRef}
            type="button"
            className="xray-trigger"
            onClick={onOpenXRay}
            aria-haspopup="dialog"
          >
            <span>Ledger X-Ray</span>
            <span className="xray-plus" aria-hidden="true">
              +
            </span>
          </button>
        </div>
      </div>
    </footer>
  );
}
