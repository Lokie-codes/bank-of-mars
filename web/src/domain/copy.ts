/**
 * Centralised `en-GB` product copy, formatting helpers, glossary dictionary,
 * and `Ledger X-Ray` engineering notes for Bank of Mars.
 *
 * Keeps consumer views free of repository filenames, draft contract markers,
 * and developer schema annotations while preserving factual accuracy across
 * `EARTH_TO_MARS`, `MARS_TO_MARS`, and `MARS_TO_EARTH` corridors.
 */

import type { Currency, TransferDirection } from '../types/banking';
import { formatMoney } from './currency';

// ---------------------------------------------------------------------------
// Numeric & Token Formatting Helpers (F35)
// ---------------------------------------------------------------------------

/** Short URL-safe corridor slugs used inside scenario-keyed share tokens. */
export const DIRECTION_SHARE_TOKEN_SLUG: Readonly<Record<TransferDirection, 'e2m' | 'm2m' | 'm2e'>> =
  {
    EARTH_TO_MARS: 'e2m',
    MARS_TO_MARS: 'm2m',
    MARS_TO_EARTH: 'm2e',
  };

/**
 * Format an integer Mars Sol Date with `en-GB` grouping (`MSD 54,382`).
 * Always floors continuous MSD values so labels remain consistent across views.
 */
export function formatMsd(msd: number): string {
  if (!Number.isFinite(msd)) {
    throw new RangeError(`MSD must be a finite number (received ${String(msd)}).`);
  }
  return `MSD ${Math.floor(msd).toLocaleString('en-GB')}`;
}

/**
 * Format a continuous Mars Sol Date with `en-GB` grouping and fixed decimals
 * (`MSD 54,382.1750`), reserved for telemetry panels and the glossary.
 */
export function formatMsdExact(msd: number, decimals = 4): string {
  if (!Number.isFinite(msd)) {
    throw new RangeError(`MSD must be a finite number (received ${String(msd)}).`);
  }
  const formatted = msd.toLocaleString('en-GB', {
    minimumFractionDigits: decimals,
    maximumFractionDigits: decimals,
  });
  return `MSD ${formatted}`;
}

/** Format counts, queue depths, and durations in seconds with `en-GB` grouping. */
export function formatCount(value: number): string {
  if (!Number.isFinite(value)) {
    throw new RangeError(`Count must be a finite number (received ${String(value)}).`);
  }
  return Math.round(value).toLocaleString('en-GB');
}

/**
 * Canonical formatted money example for prose and FAQ answers (`MRS 150,000.00`).
 * Uses a non-breaking space via `formatMoney` so currency tickers never orphan at line wraps.
 */
export function formatFaqAmountExample(
  amountMinor: bigint | number = 15_000_000n,
  currency: Currency = 'MRS',
): string {
  return formatMoney(amountMinor, currency);
}

/**
 * Build a deterministic, scenario-keyed demo share token (`demo-share-e2m-54382`).
 * Floors MSD without thousands separators so the token stays clean in hash URLs.
 */
export function buildShareToken(direction: TransferDirection, msd: number): string {
  if (!Number.isFinite(msd)) {
    throw new RangeError(`MSD must be a finite number (received ${String(msd)}).`);
  }
  return `demo-share-${DIRECTION_SHARE_TOKEN_SLUG[direction]}-${Math.floor(msd)}`;
}

// ---------------------------------------------------------------------------
// Send & Corridor-Aware Product Copy (F20)
// ---------------------------------------------------------------------------

export const SEND_LEAD_BY_DIRECTION: Readonly<Record<TransferDirection, string>> = {
  EARTH_TO_MARS:
    'Review fees, explicit GBP → USD → MRS conversion, and the 18:00:00 MTC value-date cut-off before queuing funds for Mars.',
  MARS_TO_MARS:
    'Instant local settlement inside the Mars core ledger, with zero FX conversion and full availability during Earth-link moratoriums.',
  MARS_TO_EARTH:
    'Review fees, explicit MRS → USD → GBP conversion, and the 18:00:00 MTC value-date cut-off before queuing funds for Earth.',
};

export const SEND_BRIDGE_BY_DIRECTION: Readonly<Record<TransferDirection, string>> = {
  EARTH_TO_MARS: 'GBP → USD (1.27) → MRS (1.00)',
  MARS_TO_MARS: 'Direct Mars ledger (no FX)',
  MARS_TO_EARTH: 'MRS (1.00) → USD (0.78740157) → GBP',
};

export const SEND_RECIPIENT_LABEL_BY_DIRECTION: Readonly<Record<TransferDirection, string>> = {
  EARTH_TO_MARS: 'Recipient & name check',
  MARS_TO_MARS: 'Recipient & name check',
  MARS_TO_EARTH: 'UK recipient & name check',
};

export const SEND_RECIPIENT_HINT_BY_DIRECTION: Readonly<Record<TransferDirection, string>> = {
  EARTH_TO_MARS:
    'Mars account IDs are internal clearing identifiers without check digits, so check the name match before sending.',
  MARS_TO_MARS:
    'Mars account IDs are internal clearing identifiers without check digits, so check the name match before sending.',
  MARS_TO_EARTH:
    'UK payout details are masked and tokenised; raw account numbers stay outside the ledger.',
};

export const SEND_COPY = {
  amountLabel: 'Amount in Ares (MRS)',
  amountHint: 'Private currency ticker pegged 1:1 to USD (not ISO 4217).',
  amountError: 'Enter a positive amount with up to 2 decimal places (for example, 150.00).',
  noteLabel: 'Transfer note (optional)',
  notePlaceholder: 'For example, monthly support',
  noteHint: 'Shown to the recipient on the read-only tracking link and erasable on request.',
  quoteFootnote:
    'Illustrative browser simulation. Quotes expire after 5 minutes; retry keys remain valid for at least 30 days across conjunctions.',
  copUnavailableSummary:
    'Recipient name checking is unavailable during the solar conjunction moratorium and assumes no match.',
  copPartialAckLabel: 'I confirm the masked account hint belongs to my intended recipient.',
  copNoMatchOverrideLabel:
    'I accept that the name does not match this account reference and choose to unlock dispatch.',
  copUnavailableAckLabel:
    'I understand recipient name checking is offline and choose to queue this transfer unverified.',
  cutoffRolloverNotice:
    'Submitted at or after 18:00:00.000 MTC. The value date advances by one Martian sol (+24h 39m 35s), not one hour.',
} as const;

// ---------------------------------------------------------------------------
// Conjunction Calendar & Architecture Prose (F19)
// ---------------------------------------------------------------------------

export const CONJUNCTION_CALENDAR_COPY = {
  heading: 'Conjunction calendar note',
  conj2028Summary:
    'This illustrative scenario models a 14-sol uplink blackout starting 21 Mar 2028 UTC and lifting around 04 Apr 2028 UTC. The astronomical alignment-centred window spans 14–28 Mar 2028 UTC (minimum Sun–Earth–Mars angle 0.90°).',
  dustStormAnswer:
    'Martian dust reduces X-band radio signals by less than 0.01 dB and Ka-band by less than 0.1 dB. Dust mainly affects solar power and optical links; solar plasma near the Sun during conjunction is what pauses uplinks.',
} as const;

export const ARCHITECTURE_COPY = {
  pageLead:
    'Design-stage specification for a two-planet core bank shaped by light-speed separation and 14-sol solar conjunction blackouts. This browser preview runs pure client-side domain logic with seeded constants.',
  dbSplitBody:
    'Synchronous consensus across 54.6–401 million kilometres is physically impossible. The planned backend separates the Mars core ledger from the Earth correspondent ledger with independent ACID commit boundaries.',
  transferNotesBullet:
    'Optional transfer notes are stored separately so they can be erased on request without altering the immutable ledger, while identity records use per-user encryption keys.',
  scopeTableCaption: 'Planned v1 versus Phase 2 implementation boundaries',
  scopeFootnote:
    'Deferred Phase 2 items stay outside the v1 banking core until core settlement and reconciliation are deployed.',
  engineeringPointer:
    'Open Ledger X-Ray from the footer register for exact table counts, contract extension status, and double-entry journal legs.',
} as const;

// ---------------------------------------------------------------------------
// Journey, Status & Tracking Clarifications (F20, F35)
// ---------------------------------------------------------------------------

export const JOURNEY_COPY = {
  dlqHeading: 'Dual-approval retry queue (two distinct operators)',
  dlqButton: 'Approve retry',
  dlqMissingCheckerError: 'Checker must differ from maker.',
  dlqNoticeFallback:
    'Pending wave playback timers were cancelled immediately so the state cannot revert to settled.',
  m2mUnavailableDlqHint: 'Local Mars transfers settle in one transaction, with no interplanetary retry queue.',
  moratoriumNoDlqHint: 'Unavailable during the conjunction moratorium while uplinks are paused.',
  sharePrivacyNotePrefix: 'Tracking link shares journey status only; account numbers and personal details stay omitted.',
} as const;

export const STATUS_COPY = {
  pageLeadPrefix: 'Unauthenticated status snapshot',
  clearingSubtitle:
    'Outbound and inbound clearing remain strictly separate so opposite-direction funds in transit stay visible.',
  certificateNote: 'Seeded illustrative proof rather than live production telemetry.',
  nettingFaqAnswer: `If ${formatFaqAmountExample()} is queued leaving Mars and ${formatFaqAmountExample()} is queued arriving from Earth, a single netted account would display ${formatFaqAmountExample(0n)}. Keeping EARTH_CLEARING_OUT and EARTH_CLEARING_IN separate preserves true gross settlement exposure on every certificate.`,
  conjunctionLiftAnswerPrefix:
    'The Conjunction 2028 scenario models a 14-sol moratorium starting 21 Mar 2028 UTC (1,242,853 s) at 0.8° Sun–Earth–Mars separation. Uplinks resume around',
} as const;

// ---------------------------------------------------------------------------
// Ledger X-Ray Engineering & Developer Notes (F20)
// ---------------------------------------------------------------------------

export const XRAY_META_NOTES = {
  storageNote:
    'Optional free-text notes live in an erasable transfer_notes table separate from immutable ledger_entries; KYC records use per-user encrypted keys.',
  apiProposalNote:
    'Recipient name check (Confirmation of Payee), owner shareToken, structured cancel reasonCode, queueTotal, priorityTier, expanded quote FX fields, and SEP° banner fields are proposed contract extensions beyond the current OpenAPI 3.0.3 design spec.',
  databaseSplitNote:
    'Planned storage separates 29 Mars core ledger tables from 5 Earth correspondent tables across two independent PostgreSQL 16 databases.',
  scopeDecisionNote:
    'Cards, offline NFC purses, batch payroll (pain.001), merchant acquiring, webhooks, ISO 20022 adapters, PDF exports, and sandbox time-warp routes are deferred to Phase 2.',
  ephemerisNote:
    'Seeded conjunction windows reflect JPL Horizons dates (09 Jan 2026, 21 Mar 2028, and ~25 May 2030 UTC; none in 2029).',
  currencySpecNote:
    'MRS (Ares, subunit cent) is a non-ISO 4217 private ticker pegged 1:1 to USD; seed FX is 1 GBP = 1.27 USD (0.78740157 USD → GBP).',
  idempotencyNote:
    'Idempotency-Key records persist ≥ 30 days per user; Ed25519 signing keys keep a 21-day VERIFY_ONLY overlap across conjunctions.',
  nettingNote:
    'Gross clearing separates EARTH_CLEARING_OUT from EARTH_CLEARING_IN; netting is prohibited so opposite-direction exposure stays visible.',
  rescreenNote:
    'At moratorium lift, T0_PRE_DRAIN_RESCREEN runs before weighted priority draining at 50 tx/s (280 s exact; ~5 min / 288 s rounded from 0.08 h).',
  demoProvenanceNote:
    'Illustrative seeded scenario constants only; no live backend, custody service, or external audit attestation is attached.',
} as const;

// ---------------------------------------------------------------------------
// Inline Glossary Dictionary for Architecture#glossary (F39)
// ---------------------------------------------------------------------------

/** DOM id on the Glossary section inside `ArchitectureView`. */
export const GLOSSARY_SECTION_ID = 'glossary';

export type GlossaryKey =
  | 'MSD'
  | 'MTC'
  | 'MTC_1800_V1'
  | 'LMST'
  | 'OWLT'
  | 'SEP'
  | 'IN_FLIGHT_ONLY'
  | 'Ed25519'
  | 'GROSS_CLEARING'
  | 'ARES_MRS'
  | 'DLQ';

export interface GlossaryEntry {
  readonly key: GlossaryKey;
  readonly anchorId: string;
  readonly term: string;
  readonly shortTerm: string;
  readonly definition: string;
}

export const GLOSSARY_TERMS: readonly GlossaryEntry[] = [
  {
    key: 'MSD',
    anchorId: 'glossary-msd',
    term: 'MSD (Mars Sol Date)',
    shortTerm: 'MSD',
    definition:
      'Continuous Martian solar day count formalised by Allison & McEwen (2000), formatted in whole-sol labels such as MSD 54,382.',
  },
  {
    key: 'MTC',
    anchorId: 'glossary-mtc',
    term: 'MTC (Mars Coordinated Time)',
    shortTerm: 'MTC',
    definition:
      'Mean solar time at Mars’s Airy-0 prime meridian (0.0°E, Sinus Meridiani), used as the shared reference clock across colonies.',
  },
  {
    key: 'MTC_1800_V1',
    anchorId: 'glossary-mtc-1800-v1',
    term: 'MTC_1800_V1',
    shortTerm: 'MTC_1800_V1',
    definition:
      'Half-open daily value-date cut-off rule where transfers at or after 18:00:00.000 MTC roll forward to the next Martian sol.',
  },
  {
    key: 'LMST',
    anchorId: 'glossary-lmst',
    term: 'LMST (Local Mean Solar Time)',
    shortTerm: 'LMST',
    definition:
      'Colony local solar time derived by adding east longitude divided by 15 Mars hours to MTC (Gale +9h 10m, Hellas +4h 42m, Olympus +15h 05m).',
  },
  {
    key: 'OWLT',
    anchorId: 'glossary-owlt',
    term: 'OWLT (One-Way Light Time)',
    shortTerm: 'OWLT',
    definition:
      'Vacuum radio travel time between Earth and Mars at 299,792,458 m/s, spanning 3m 02s to 22m 18s (54.6–401 million kilometres).',
  },
  {
    key: 'SEP',
    anchorId: 'glossary-sep',
    term: 'SEP (Sun–Earth–Mars angle)',
    shortTerm: 'SEP',
    definition:
      'Apparent angular separation from Earth between the Sun and Mars; below roughly 2°, solar plasma triggers a ~14-sol uplink moratorium.',
  },
  {
    key: 'IN_FLIGHT_ONLY',
    anchorId: 'glossary-in-flight-only',
    term: 'IN_FLIGHT_ONLY',
    shortTerm: 'IN_FLIGHT_ONLY',
    definition:
      'Reconciliation status shown during a conjunction blackout when cross-planet packets remain safely queued and final matching awaits link recovery.',
  },
  {
    key: 'Ed25519',
    anchorId: 'glossary-ed25519',
    term: 'Ed25519',
    shortTerm: 'Ed25519',
    definition:
      'Digital signature algorithm protecting every interplanetary wire envelope alongside a 21-day verify-only key overlap for safe rotation.',
  },
  {
    key: 'GROSS_CLEARING',
    anchorId: 'glossary-gross-clearing',
    term: 'Gross Clearing',
    shortTerm: 'Gross Clearing',
    definition:
      'Accounting discipline keeping outbound (EARTH_CLEARING_OUT) and inbound (EARTH_CLEARING_IN) settlement accounts separate so opposite-direction exposure never nets to zero.',
  },
  {
    key: 'ARES_MRS',
    anchorId: 'glossary-ares-mrs',
    term: 'Ares (MRS)',
    shortTerm: 'Ares (MRS)',
    definition:
      'Private non-ISO 4217 currency ticker (subunit cent, pegged 1 MRS = 1.00 USD) displayed as ASCII MRS with accessible “Ares” speech labels.',
  },
  {
    key: 'DLQ',
    anchorId: 'glossary-dlq',
    term: 'DLQ (Dead-Letter Queue)',
    shortTerm: 'DLQ',
    definition:
      'Holding queue for cross-planet messages whose delivery attempts are exhausted, requiring dual-control approval from two distinct operators to retry.',
  },
];

export const GLOSSARY_BY_KEY: Readonly<Record<GlossaryKey, GlossaryEntry>> = {
  MSD: GLOSSARY_TERMS[0]!,
  MTC: GLOSSARY_TERMS[1]!,
  MTC_1800_V1: GLOSSARY_TERMS[2]!,
  LMST: GLOSSARY_TERMS[3]!,
  OWLT: GLOSSARY_TERMS[4]!,
  SEP: GLOSSARY_TERMS[5]!,
  IN_FLIGHT_ONLY: GLOSSARY_TERMS[6]!,
  Ed25519: GLOSSARY_TERMS[7]!,
  GROSS_CLEARING: GLOSSARY_TERMS[8]!,
  ARES_MRS: GLOSSARY_TERMS[9]!,
  DLQ: GLOSSARY_TERMS[10]!,
};
