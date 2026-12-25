import {
  DEMO_DISCLOSURE_LABEL,
  formatMoney,
  formatMsd,
  type ActiveTransferMeta,
  type ControllerSnapshot,
  type ScenarioSnapshot,
} from '../domain';
import { SurveyMark } from './Marks';

/**
 * Sanitized, PII-minimised read-only recipient tracking view (`#/track/:shareToken`).
 * Omits sender bank details, account numbers, and internal ops/admin controls.
 */
export function TrackView({
  shareToken,
  snapshot,
  activeTransfer,
  controllerState,
  onReturnJourney,
}: {
  shareToken: string;
  snapshot: ScenarioSnapshot;
  activeTransfer: ActiveTransferMeta;
  controllerState: ControllerSnapshot;
  onReturnJourney: () => void;
}) {
  const isM2M = activeTransfer.direction === 'MARS_TO_MARS';
  const isMoratorium = snapshot.moratoriumActive && !isM2M;
  const visibleStatus = isM2M ? 'SETTLED' : controllerState.visibleStatus;

  const statusMark =
    visibleStatus === 'DEAD_LETTER'
      ? 'error'
      : isMoratorium
        ? 'moratorium'
        : visibleStatus === 'SETTLED'
          ? 'settled'
          : visibleStatus === 'QUEUED_FOR_EARTH'
            ? 'queued'
            : 'dispatched';

  return (
    <section className="page-section" aria-labelledby="track-page-title">
      <div className="page-head">
        <div>
          <h1 id="track-page-title" className="page-title">
            Transfer tracking
          </h1>
          <p className="field-hint" style={{ marginTop: 10, overflowWrap: 'anywhere' }}>
            Reference: <span className="mono">{shareToken}</span>
          </p>
        </div>
        <p className="page-lead">
          Read-only view for <strong>{activeTransfer.recipientName}</strong> ·{' '}
          {activeTransfer.recipientLocation}. Personal banking details and account numbers are
          omitted.
        </p>
      </div>

      <div className="status-summary-row">
        <div className="status-cell">
          <span className="status-cell-label">Recipient</span>
          <strong className="status-cell-value" style={{ fontSize: 20 }}>
            {activeTransfer.recipientName}
          </strong>
          <span className="status-cell-sub">{activeTransfer.recipientLocation}</span>
        </div>
        <div className="status-cell">
          <span className="status-cell-label">Amount</span>
          <strong className="status-cell-value mono" style={{ fontSize: 20 }}>
            {activeTransfer.direction === 'MARS_TO_EARTH' && activeTransfer.payoutGbpMinor !== null
              ? formatMoney(activeTransfer.payoutGbpMinor, 'GBP')
              : activeTransfer.principalFormatted}
          </strong>
          <span className="status-cell-sub">
            {activeTransfer.direction === 'MARS_TO_MARS'
              ? 'Local Mars settlement'
              : `${snapshot.owltRoundedLabel.replace(/ /g, '\u00A0')}\u00A0OWLT`}
          </span>
        </div>
        <div className="status-cell">
          <span className="status-cell-label">Status</span>
          <strong
            className={`status-cell-value mark-inline${
              visibleStatus === 'DEAD_LETTER'
                ? ' is-error'
                : isMoratorium
                  ? ' is-ochre'
                  : ''
            }`}
            style={{ fontSize: 20 }}
          >
            <SurveyMark kind={statusMark} size={13} />
            <span>{visibleStatus}</span>
          </strong>
          <span className="status-cell-sub">
            {isMoratorium
              ? `Queued until ${snapshot.moratoriumEndDisplay}`
              : isM2M
                ? 'Instant local finality'
                : `${activeTransfer.direction === 'MARS_TO_EARTH' ? 'Mars' : 'Earth'}-observed causal state`}
          </span>
        </div>
        <div className="status-cell">
          <span className="status-cell-label">Value date</span>
          <strong className="status-cell-value mono" style={{ fontSize: 20 }}>
            {formatMsd(activeTransfer.msdValueDate).replace(' ', '\u00A0')}
          </strong>
          <span className="status-cell-sub">{activeTransfer.scenarioDateLabel}</span>
        </div>
      </div>

      <div>
        <h2 className="section-heading">Journey timeline</h2>
        <ol className="track-timeline" aria-label="Tracked transfer milestones">
          {activeTransfer.timelineSteps.map((step) => (
            <li
              key={step.id}
              className={`track-step${step.isMars ? ' is-mars' : ''}`}
            >
              <SurveyMark kind={step.markKind} size={12} color={step.isMars ? '#D47152' : undefined} />
              <div className="track-step-body">
                <div className="track-step-head">
                  <strong>{step.label}</strong>
                  <span className="mono">{step.utc}</span>
                </div>
                <p className="field-hint">{step.mobileSub}</p>
              </div>
            </li>
          ))}
        </ol>
      </div>

      {activeTransfer.note && (
        <div className="callout-strip is-earth">
          <strong className="field-label" style={{ display: 'block', marginBottom: 4 }}>
            Note from sender
          </strong>
          <p dir="auto" style={{ overflowWrap: 'anywhere' }}>
            {activeTransfer.note}
          </p>
        </div>
      )}

      <div style={{ display: 'flex', alignItems: 'center', gap: 20, flexWrap: 'wrap' }}>
        <button type="button" className="btn-secondary" onClick={onReturnJourney}>
          Return to Journey
        </button>
        <span className="field-hint">{DEMO_DISCLOSURE_LABEL}</span>
      </div>
    </section>
  );
}
