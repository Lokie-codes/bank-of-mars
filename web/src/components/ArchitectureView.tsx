import {
  ARCHITECTURE_COPY,
  COLONIES,
  CONJUNCTION_CALENDAR_COPY,
  GLOSSARY_SECTION_ID,
  GLOSSARY_TERMS,
  MEAN_SOL_SECONDS,
} from '../domain';

export function ArchitectureView() {
  return (
    <section className="page-section" aria-labelledby="arch-page-title">
      <div className="page-head">
        <h1 id="arch-page-title" className="page-title">
          System architecture
        </h1>
        <p className="page-lead">{ARCHITECTURE_COPY.pageLead}</p>
      </div>

      <div className="arch-grid">
        <article className="arch-article">
          <h2 className="section-heading" style={{ marginBottom: 0 }}>
            Two independent PostgreSQL 16 databases
          </h2>
          <p>{ARCHITECTURE_COPY.dbSplitBody}</p>
          <ul>
            <li>
              Hot-path locking acquires sorted pessimistic{' '}
              <span className="mono">SELECT … ORDER BY id FOR UPDATE</span> across every touched
              customer and system account.
            </li>
            <li>
              Immutable <span className="mono">ledger_entries</span> and{' '}
              <span className="mono">audit_log</span> reject updates and deletes via triggers plus
              database role revocations.
            </li>
            <li>{ARCHITECTURE_COPY.transferNotesBullet}</li>
          </ul>
        </article>

        <article className="arch-article">
          <h2 className="section-heading" style={{ marginBottom: 0 }}>
            Double-entry invariants (ΣDR = ΣCR)
          </h2>
          <p>
            Every posting writes at least two legs sharing a <span className="mono">journal_id</span>{' '}
            and currency, verified at commit by deferred trigger{' '}
            <span className="mono">trg_ledger_balanced</span>. Every account carries an explicit{' '}
            <span className="mono">account_class</span> and <span className="mono">normal_side</span>{' '}
            so assets and expenses display positively.
          </p>
          <ul>
            <li>
              <span className="mono">ASSET</span> / <span className="mono">EXPENSE</span> (
              <span className="mono">DEBIT</span>-normal): <span className="mono">ΣDR − ΣCR</span>.
            </li>
            <li>
              <span className="mono">LIABILITY</span> / <span className="mono">EQUITY</span> /{' '}
              <span className="mono">REVENUE</span> (<span className="mono">CREDIT</span>-normal):{' '}
              <span className="mono">ΣCR − ΣDR</span>.
            </li>
            <li>
              Gross clearing splits <span className="mono">EARTH_CLEARING_OUT</span> from{' '}
              <span className="mono">EARTH_CLEARING_IN</span>; unmatched breaks land explicitly in{' '}
              <span className="mono">SUSPENSE</span>.
            </li>
          </ul>
        </article>

        <article className="arch-article">
          <h2 className="section-heading" style={{ marginBottom: 0 }}>
            Ed25519 store-and-forward wire protocol
          </h2>
          <p>
            Interplanetary transfers return <span className="mono">202 Accepted</span> and enter{' '}
            <span className="mono">earth_settlements</span> using{' '}
            <span className="mono">FOR UPDATE SKIP LOCKED</span> with worker leases and anti-Sybil
            priority tiers (<span className="mono">10</span> medical/life support,{' '}
            <span className="mono">20</span> payroll, <span className="mono">30</span> family,{' '}
            <span className="mono">50</span> commercial).
          </p>
          <ul>
            <li>
              Every wire envelope carries an Ed25519 signature, monotonic{' '}
              <span className="mono">message_seq</span>, and <span className="mono">payloadSha256</span>{' '}
              deduplicated on the receiving planet.
            </li>
            <li>
              Signing keys keep a 21-day <span className="mono">VERIFY_ONLY</span> overlap so key
              rotation survives a 14-sol blackout plus drain.
            </li>
            <li>
              <span className="mono">Idempotency-Key</span> rows retain a ≥30-day TTL scoped per
              user.
            </li>
          </ul>
        </article>

        <article className="arch-article">
          <h2 className="section-heading" style={{ marginBottom: 0 }}>
            Allison &amp; McEwen (2000) Mars24 timekeeping
          </h2>
          <p>
            All instants are stored in UTC; <span className="mono">MTC</span>,{' '}
            <span className="mono">MSD</span>, and colony <span className="mono">LMST</span> are
            pure derived projections using the mean Martian solar day of{' '}
            <span className="mono">{MEAN_SOL_SECONDS.toLocaleString('en-GB')}&nbsp;s</span> (24h
            39m 35.244s), drifting 39.5874 minutes per sol against UTC.
          </p>
          <ul>
            <li>
              <span className="mono">Gale Crater</span> ({COLONIES.GALE.eastLongitudeDeg}°E,
              elev. {COLONIES.GALE.elevationKm}&nbsp;km): MTC&nbsp;+&nbsp;9h&nbsp;10m
            </li>
            <li>
              <span className="mono">Hellas Planitia</span> ({COLONIES.HELLAS.eastLongitudeDeg}°E,
              elev. {COLONIES.HELLAS.elevationKm}&nbsp;km): MTC&nbsp;+&nbsp;4h&nbsp;42m
            </li>
            <li>
              <span className="mono">Olympus Mons</span> ({COLONIES.OLYMPUS.eastLongitudeDeg}°E,
              elev. +{COLONIES.OLYMPUS.elevationKm}&nbsp;km): MTC&nbsp;+&nbsp;15h&nbsp;05m
            </li>
          </ul>
        </article>
      </div>

      <div className="callout-strip is-ochre">
        <strong className="field-label" style={{ display: 'block', marginBottom: 4 }}>
          {CONJUNCTION_CALENDAR_COPY.heading}
        </strong>
        <p>{CONJUNCTION_CALENDAR_COPY.conj2028Summary}</p>
      </div>

      <div className="scope-section">
        <h2 className="section-heading">v1 MVP versus Phase 2 scope</h2>
        <div className="table-scroll">
          <table className="data-table">
            <caption>{ARCHITECTURE_COPY.scopeTableCaption}</caption>
            <thead>
              <tr>
                <th scope="col">Capability</th>
                <th scope="col">v1 MVP</th>
                <th scope="col">Deferred to Phase 2+</th>
              </tr>
            </thead>
            <tbody>
              <tr>
                <td>Core banking &amp; ledger</td>
                <td>Auth/RBAC, accounts, double-entry mint/burn, instant M2M, async M2E/E2M</td>
                <td>Loans/credit, FX trading desks, multi-entity org/KYB</td>
              </tr>
              <tr>
                <td>Settlement &amp; resilience</td>
                <td>Ed25519 wire, 4-eyes DLQ retry, conjunction calendar, gross recon, /status</td>
                <td>Offline NFC/EMV hardware purses, /sandbox/* time-warp API</td>
              </tr>
              <tr>
                <td>Integrations &amp; outputs</td>
                <td>OpenAPI 3.0.3 contract, read-only /track/&#123;shareToken&#125;, OTel traces</td>
                <td>Cards, pain.001 batch payroll, webhooks, ISO 20022 adapters, PDF exports</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p className="field-hint" style={{ marginTop: 10 }}>
          {ARCHITECTURE_COPY.scopeFootnote} {ARCHITECTURE_COPY.engineeringPointer}
        </p>
      </div>

      <div id={GLOSSARY_SECTION_ID} className="glossary-section">
        <h2 className="section-heading">Glossary</h2>
        <dl className="glossary-grid">
          {GLOSSARY_TERMS.map((item) => (
            <div key={item.key} id={item.anchorId} className="glossary-item">
              <dt>{item.term}</dt>
              <dd>{item.definition}</dd>
            </div>
          ))}
        </dl>
      </div>
    </section>
  );
}
