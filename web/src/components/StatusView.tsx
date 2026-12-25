import { useState } from 'react';
import {
  CONJUNCTION_CALENDAR_COPY,
  GLOSSARY_BY_KEY,
  STATUS_COPY,
  formatCount,
  formatMoney,
  formatMsd,
  type ScenarioSnapshot,
  type SharedClearingSnapshot,
} from '../domain';
import { SurveyMark } from './Marks';
import { AstronautRelay, HeliocentricOrrery } from './OrbitalScene';

export function StatusView({
  snapshot,
  clearing,
  onOpenGlossary,
}: {
  snapshot: ScenarioSnapshot;
  clearing: SharedClearingSnapshot;
  onOpenGlossary?: (anchorId: string) => void;
}) {
  const [asTable, setAsTable] = useState(false);
  const isMoratorium = snapshot.moratoriumActive;
  const recon = snapshot.publicStatus.reconciliation;
  const hasBreak = clearing.openBreakCount > 0;
  const sepNoBreak = `SEP\u00A0${snapshot.sepAngleDeg.toFixed(1)}°`;
  const owltNoBreak = snapshot.owltRoundedLabel.replace(/ /g, '\u00A0');
  const reconMsd = formatMsd(recon.asOfMarsMsd).replace(' ', '\u00A0');

  return (
    <section className="page-section" aria-labelledby="status-page-title">
      <div className="page-head">
        <h1 id="status-page-title" className="page-title">
          Network status
        </h1>
        <p className="page-lead">
          {STATUS_COPY.pageLeadPrefix} (<span className="mono">GET /status</span>). Values below
          reflect seeded scenario <span className="mono">{snapshot.id}</span> and distinguish live
          Mars-local banking from Earth-link availability.
        </p>
      </div>

      <div className="status-summary-row">
        <div className="status-cell">
          <span className="status-cell-label">Earth–Mars link</span>
          <strong className={`status-cell-value mark-inline${isMoratorium ? ' is-ochre' : ''}`}>
            <SurveyMark kind={isMoratorium ? 'moratorium' : 'link-up'} size={14} />
            <span>{isMoratorium ? 'MORATORIUM' : 'LINK UP'}</span>
          </strong>
          <span className="status-cell-sub mono">
            {sepNoBreak} · {owltNoBreak}{'\u00A0'}OWLT
          </span>
        </div>

        <div className="status-cell">
          <span className="status-cell-label">Mars-local core banking</span>
          <strong className="status-cell-value mark-inline">
            <SurveyMark kind="settled" size={13} />
            <span>UP (seeded)</span>
          </strong>
          <span className="status-cell-sub">Local M2M remains instant during blackout</span>
        </div>

        <div className="status-cell">
          <span className="status-cell-label">Settlement queue</span>
          <strong className="status-cell-value mono">
            {formatCount(snapshot.queueDepth)}
          </strong>
          <span className="status-cell-sub">
            {isMoratorium
              ? `DLQ: ${clearing.dlqDepth} · ${snapshot.drainSummaryLabel}`
              : `DLQ: ${clearing.dlqDepth} · 11-min batch window`}
          </span>
        </div>

        <div className="status-cell">
          <span className="status-cell-label">Reconciliation proof</span>
          <strong
            className={`status-cell-value mark-inline${
              hasBreak ? ' is-error' : isMoratorium ? ' is-ochre' : ''
            }`}
          >
            <SurveyMark
              kind={hasBreak ? 'error' : isMoratorium ? 'moratorium' : 'link-up'}
              size={13}
            />
            <span>{clearing.reconciliationStatus}</span>
          </strong>
          <span className="status-cell-sub mono">
            lag {recon.lagSols} sols · {snapshot.publicStatus.sloWindow}
          </span>
        </div>
      </div>

      {isMoratorium && (
        <div className="callout-strip is-ochre" role="status" aria-live="polite">
          <strong className="mark-inline">
            <SurveyMark kind="moratorium" size={12} />
            <span>Solar conjunction moratorium active until {snapshot.moratoriumEndDisplay}</span>
          </strong>
          <p style={{ marginTop: 6 }}>
            Cross-planet reconciliation pauses at{' '}
            {onOpenGlossary ? (
              <button
                type="button"
                className="btn-quiet mono"
                onClick={() => onOpenGlossary(GLOSSARY_BY_KEY.IN_FLIGHT_ONLY.anchorId)}
              >
                IN_FLIGHT_ONLY
              </button>
            ) : (
              <span className="mono">IN_FLIGHT_ONLY</span>
            )}{' '}
            while the Sun–Earth–Mars angle sits below ~2°. Last clean snapshot:{' '}
            <span className="mono">
              {snapshot.publicStatus.lastCleanReconciliationAtUtc ?? '2028-03-20T23:59:59Z'}
            </span>
            . Mars-local payments and ledger triggers keep running normally.
          </p>
        </div>
      )}

      {hasBreak && (
        <div className="callout-strip is-crimson" role="alert" aria-live="assertive">
          <strong className="mark-inline">
            <SurveyMark kind="error" size={12} />
            <span>BREAK_DETECTED · Treasury sweeps paused</span>
          </strong>
          <p style={{ marginTop: 6 }}>
            An illustrative <span className="mono">MISSING_LEG</span> discrepancy of{' '}
            <span className="mono">{formatMoney(clearing.suspenseMinor, 'MRS')}</span> from{' '}
            <span className="mono">{clearing.breakClearingAccount}</span> is parked in{' '}
            <span className="mono">SUSPENSE</span> with a 4-hour escalation SLA. Write-offs require
            four-eyes approval.
          </p>
        </div>
      )}

      <div className="clearing-section">
        <div className="clearing-head" style={{ marginBottom: 16 }}>
          <div>
            <h2 className="section-heading" style={{ marginBottom: 4 }}>
              Gross bilateral clearing exposure
            </h2>
            <p className="field-hint">
              <strong>Netting prohibited</strong> — {STATUS_COPY.clearingSubtitle}{' '}
              {onOpenGlossary && (
                <button
                  type="button"
                  className="btn-quiet"
                  onClick={() => onOpenGlossary(GLOSSARY_BY_KEY.GROSS_CLEARING.anchorId)}
                >
                  Glossary
                </button>
              )}
            </p>
          </div>
          <button
            type="button"
            className="btn-secondary"
            aria-pressed={asTable}
            onClick={() => setAsTable((prev) => !prev)}
          >
            {asTable ? 'View as chart' : 'View as table'}
          </button>
        </div>

        {!asTable ? (
          <div className="clearing-bars">
            <div className="clearing-bar-row">
              <span className="mono">EARTH_CLEARING_OUT</span>
              <div className="clearing-track" aria-hidden="true">
                <div
                  className="clearing-fill-out"
                  style={{ width: `${clearing.outBarPct}%` }}
                />
              </div>
              <span className="mono clearing-amount">
                {formatMoney(clearing.clearingOutMinor, 'MRS')}
              </span>
            </div>

            <div className="clearing-bar-row">
              <span className="mono">EARTH_CLEARING_IN</span>
              <div className="clearing-track" aria-hidden="true">
                <div
                  className="clearing-fill-in"
                  style={{ width: `${clearing.inBarPct}%` }}
                />
              </div>
              <span className="mono clearing-amount">
                {formatMoney(clearing.clearingInMinor, 'MRS')}
              </span>
            </div>

            <div className="clearing-bar-row">
              <span className="mono">SUSPENSE (unreconciled)</span>
              <div className="clearing-track" aria-hidden="true">
                <div
                  className={`clearing-fill-suspense${clearing.suspenseNotToScale ? ' is-hairline-tick' : ''}`}
                  style={
                    clearing.suspenseNotToScale
                      ? undefined
                      : { width: `${clearing.suspenseBarPct}%` }
                  }
                />
              </div>
              <span
                className="mono clearing-amount"
                style={{
                  color: clearing.suspenseMinor > 0n ? 'var(--crimson-text)' : undefined,
                }}
              >
                {formatMoney(clearing.suspenseMinor, 'MRS')}
                {clearing.suspenseNotToScale && (
                  <span className="field-hint" style={{ display: 'block', marginTop: 2 }}>
                    &lt;0.1% (not to scale)
                  </span>
                )}
              </span>
            </div>
          </div>
        ) : (
          <table className="data-table responsive-stack-table">
            <caption>
              Gross clearing positions as of {reconMsd} / {recon.asOfEarthUtc} (illustrative seeded
              values; netting prohibited)
            </caption>
            <thead>
              <tr>
                <th scope="col">Account</th>
                <th scope="col">Direction / Role</th>
                <th scope="col">Normal side</th>
                <th scope="col" className="num">
                  Gross balance
                </th>
              </tr>
            </thead>
            <tbody>
              <tr>
                <td className="mono" data-label="Account">
                  EARTH_CLEARING_OUT
                </td>
                <td data-label="Role">Pending Mars → Earth transfers</td>
                <td className="mono" data-label="Normal side">
                  CREDIT
                </td>
                <td className="num mono" data-label="Gross balance">
                  {formatMoney(clearing.clearingOutMinor, 'MRS')}
                </td>
              </tr>
              <tr>
                <td className="mono" data-label="Account">
                  EARTH_CLEARING_IN
                </td>
                <td data-label="Role">Pending Earth → Mars transfers</td>
                <td className="mono" data-label="Normal side">
                  CREDIT
                </td>
                <td className="num mono" data-label="Gross balance">
                  {formatMoney(clearing.clearingInMinor, 'MRS')}
                </td>
              </tr>
              <tr>
                <td className="mono" data-label="Account">
                  SUSPENSE
                </td>
                <td data-label="Role">Owned reconciliation discrepancies</td>
                <td className="mono" data-label="Normal side">
                  CREDIT (±)
                </td>
                <td
                  className="num mono"
                  data-label="Gross balance"
                  style={{
                    color: clearing.suspenseMinor > 0n ? 'var(--crimson-text)' : undefined,
                  }}
                >
                  {formatMoney(clearing.suspenseMinor, 'MRS')}
                </td>
              </tr>
            </tbody>
          </table>
        )}

        <p className="field-hint" style={{ marginTop: 12, overflowWrap: 'anywhere' }}>
          Distance: <span className="mono">{snapshot.distanceDisplayEnGb} ({snapshot.distanceAu}{'\u00A0'}AU)</span>{' '}
          · Certificate: <span className="mono">{clearing.certificateHash}</span> ·{' '}
          {STATUS_COPY.certificateNote}
        </p>
      </div>

      <div className="orbital-grid is-balanced" aria-label="Orbital alignment and Gale Crater relay">
        <div className="orbital-panel is-compact">
          <HeliocentricOrrery
            scenarioId={snapshot.id}
            phase={isMoratorium ? 'QUEUED' : 'IDLE'}
            progress={0}
            direction="EARTH_TO_MARS"
          />
        </div>
        <div className="astronaut-anchor">
          <AstronautRelay
            scenarioId={snapshot.id}
            phase={isMoratorium ? 'QUEUED' : 'IDLE'}
            direction="EARTH_TO_MARS"
          />
        </div>
      </div>

      <div className="faq-section">
        <h2 className="section-heading">Solar conjunction questions</h2>
        <div className="faq-list">
          <details className="faq-item">
            <summary>Does my money freeze on Mars during a blackout?</summary>
            <p>
              No. Mars runs its own PostgreSQL 16 ACID ledger independent of Earth. Local
              Mars-to-Mars transfers keep settling immediately throughout the 14-sol uplink
              moratorium. Only cross-planet instructions wait in the queue.
            </p>
          </details>
          <details className="faq-item">
            <summary>How long does the 2028 moratorium last and when does it lift?</summary>
            <p>
              {STATUS_COPY.conjunctionLiftAnswerPrefix}{' '}
              {snapshot.moratoriumEndDisplay ?? '~04 Apr 2028 UTC'}, followed by T+0 sanctions
              rescreening and a weighted priority drain (~5 min / 288{'\u00A0'}s for 14,000 items).
            </p>
          </details>
          <details className="faq-item">
            <summary>Why is netting outbound and inbound clearing prohibited?</summary>
            <p>{STATUS_COPY.nettingFaqAnswer}</p>
          </details>
          <details className="faq-item">
            <summary>Do Mars dust storms cut off the radio link?</summary>
            <p>{CONJUNCTION_CALENDAR_COPY.dustStormAnswer}</p>
          </details>
        </div>
      </div>
    </section>
  );
}
