/**
 * Shared corridor metadata, route-hash parsing, and unified gross clearing state.
 *
 * Ensures Journey, Send, Status, Track, FooterRegister, and Ledger X-Ray always
 * read from one coherent source across `E2M`, `M2E`, `M2M`, `clear2026`, and `conj2028`.
 */

import type {
  Currency,
  PayeeMatchStatus,
  ReconciliationStatus,
  TransferDirection,
} from '../types/banking';
import { buildShareToken } from './copy';
import {
  SEED_GBP_TO_USD_RATE,
  calculateFxQuote,
  calculateSourceForTargetMrs,
  formatMoney,
} from './currency';
import { formatUtcIso, getValueDateCutoff } from './mars24';
import type { ScenarioSnapshot } from './scenario';

/** Illustrative reconciliation break parked in `SUSPENSE` (`MRS 25.00`). */
export const BREAK_AMOUNT_MINOR = 2_500n;

/** Default interplanetary transfer fee (`MRS 1.50`); local M2M transfers are fee-free. */
export const INTERPLANETARY_FEE_MINOR = 150n;

export type AppRoute = 'journey' | 'send' | 'status' | 'architecture' | 'track';

export interface ParsedHashRoute {
  readonly route: AppRoute;
  readonly shareToken: string | null;
}

export function parseHashRoute(hash: string): ParsedHashRoute {
  const cleaned = hash.replace(/^#/, '').trim();
  if (!cleaned || cleaned === '/') {
    return { route: 'journey', shareToken: null };
  }
  if (cleaned === '/send') {
    return { route: 'send', shareToken: null };
  }
  if (cleaned === '/status') {
    return { route: 'status', shareToken: null };
  }
  if (cleaned === '/architecture') {
    return { route: 'architecture', shareToken: null };
  }
  if (cleaned.startsWith('/track/')) {
    const raw = cleaned.slice('/track/'.length).replace(/\/+$/, '');
    if (raw.length > 0) {
      try {
        return { route: 'track', shareToken: decodeURIComponent(raw) };
      } catch {
        return { route: 'track', shareToken: raw };
      }
    }
  }
  return { route: 'journey', shareToken: null };
}

export function buildHashPath(route: AppRoute, shareToken?: string | null): string {
  switch (route) {
    case 'journey':
      return '#/';
    case 'send':
      return '#/send';
    case 'status':
      return '#/status';
    case 'architecture':
      return '#/architecture';
    case 'track':
      return `#/track/${encodeURIComponent(shareToken ?? buildShareToken('EARTH_TO_MARS', 54382))}`;
  }
}

export interface RecipientDirectoryEntry {
  readonly id: string;
  readonly corridor: 'MARS' | 'EARTH';
  readonly name: string;
  readonly location: string;
  readonly accountNumber: string;
  readonly matchStatus: PayeeMatchStatus;
  readonly hint: string;
}

export const MARS_RECIPIENTS: readonly RecipientDirectoryEntry[] = [
  {
    id: 'maya-exact',
    corridor: 'MARS',
    name: 'Maya P.',
    location: 'Gale Crater, Mars',
    accountNumber: 'MRS-GALE-0001-000001',
    matchStatus: 'EXACT_MATCH',
    hint: 'Verified name matches MRS-GALE-0001-000001.',
  },
  {
    id: 'maya-partial',
    corridor: 'MARS',
    name: 'Maya Patel',
    location: 'Gale Crater, Mars',
    accountNumber: 'MRS-GALE-0001-000007',
    matchStatus: 'PARTIAL_MATCH',
    hint: 'Account registered to “M. Patel”. Confirm hint before sending.',
  },
  {
    id: 'unknown-mismatch',
    corridor: 'MARS',
    name: 'K. Thorne',
    location: 'Hellas Planitia, Mars',
    accountNumber: 'MRS-HELLAS-0004-000912',
    matchStatus: 'NO_MATCH',
    hint: 'Name does not match internal Mars clearing ID MRS-HELLAS-0004-000912.',
  },
];

export const EARTH_RECIPIENTS: readonly RecipientDirectoryEntry[] = [
  {
    id: 'mum-uk-exact',
    corridor: 'EARTH',
    name: 'Maya’s mum',
    location: 'Solihull, UK',
    accountNumber: 'GB-****-1234',
    matchStatus: 'EXACT_MATCH',
    hint: 'Verified UK payee account matches GB-****-1234.',
  },
  {
    id: 'patel-uk-partial',
    corridor: 'EARTH',
    name: 'H. Patel',
    location: 'Birmingham, UK',
    accountNumber: 'GB-****-4410',
    matchStatus: 'PARTIAL_MATCH',
    hint: 'Bank returned a partial name match for GB-****-4410. Confirm before sending.',
  },
  {
    id: 'uk-mismatch',
    corridor: 'EARTH',
    name: 'Unverified Beneficiary',
    location: 'London, UK',
    accountNumber: 'GB-****-9981',
    matchStatus: 'NO_MATCH',
    hint: 'Account name does not match UK clearing reference GB-****-9981.',
  },
];

export function getRecipientsForDirection(
  direction: TransferDirection,
): readonly RecipientDirectoryEntry[] {
  return direction === 'MARS_TO_EARTH' ? EARTH_RECIPIENTS : MARS_RECIPIENTS;
}

export interface TimelineStepSpec {
  readonly id: 'queued' | 'dispatched' | 'received' | 'ack' | 'settled';
  readonly label: string;
  readonly utc: string;
  readonly sub: string;
  readonly mobileSub: string;
  readonly pct: number;
  readonly isMars: boolean;
  readonly isEnd: boolean;
  readonly isTop: boolean;
  readonly markKind: 'queued' | 'dispatched' | 'credited' | 'settled';
}

export interface ActiveTransferMeta {
  readonly id: string;
  readonly direction: TransferDirection;
  readonly shareToken: string;
  readonly senderName: string;
  readonly senderLocation: string;
  readonly recipientName: string;
  readonly recipientLocation: string;
  readonly recipientAccountNumber: string;
  readonly routeLabel: string;
  readonly ctaLabel: string;
  readonly scenarioDateLabel: string;
  readonly amountMrsMinor: bigint;
  readonly feeMrsMinor: bigint;
  readonly sourceCurrency: Currency;
  readonly sourcePrincipalMinor: bigint;
  readonly sourceTotalMinor: bigint;
  readonly payoutGbpMinor: bigint | null;
  readonly principalFormatted: string;
  readonly feeFormatted: string;
  readonly sourceFormatted: string;
  readonly totalDebitFormatted: string;
  readonly usdFormatted: string;
  readonly usdTotalFormatted: string;
  readonly bridgeFormatted: string;
  readonly msdValueDate: number;
  readonly afterCutoff: boolean;
  readonly payeeMatchLabel: PayeeMatchStatus;
  readonly note: string;
  readonly timelineSteps: readonly TimelineStepSpec[];
}

function formatShortDate(iso: string): string {
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso.slice(0, 10).toUpperCase();
  return d
    .toLocaleDateString('en-GB', {
      day: '2-digit',
      month: 'short',
      year: 'numeric',
      timeZone: 'UTC',
    })
    .toUpperCase();
}

function hhmmssZ(iso: string): string {
  return iso.slice(11, 20);
}

/**
 * Single formatter & timeline generator shared between `App.tsx` defaults and
 * `SendView.tsx` committed transfers across `E2M`, `M2E`, and `M2M`.
 */
export function buildActiveTransferMeta(params: {
  readonly id?: string;
  readonly shareToken?: string;
  readonly snapshot: ScenarioSnapshot;
  readonly direction: TransferDirection;
  readonly amountMrsMinor: bigint;
  readonly recipientName?: string;
  readonly recipientLocation?: string;
  readonly recipientAccountNumber?: string;
  readonly msdValueDate?: number;
  readonly afterCutoff?: boolean;
  readonly payeeMatchStatus?: PayeeMatchStatus;
  readonly note?: string;
}): ActiveTransferMeta {
  const { snapshot, direction, amountMrsMinor } = params;
  const isDefaultClear = snapshot.id === 'clear2026';
  const feeMrsMinor = direction === 'MARS_TO_MARS' ? 0n : INTERPLANETARY_FEE_MINOR;

  const defaultRecipient =
    direction === 'MARS_TO_EARTH' ? EARTH_RECIPIENTS[0]! : MARS_RECIPIENTS[0]!;
  const recipientName = params.recipientName ?? defaultRecipient.name;
  const recipientLocation = params.recipientLocation ?? defaultRecipient.location;
  const recipientAccountNumber = params.recipientAccountNumber ?? defaultRecipient.accountNumber;
  const recipientShortLoc = recipientLocation.split(',')[0] ?? recipientLocation;

  const msdValueDate = params.msdValueDate ?? snapshot.clock.msdValueDate;
  const afterCutoff = params.afterCutoff ?? snapshot.clock.afterCutoff;
  const scenarioDateLabel = formatShortDate(snapshot.clock.utc);

  const principalFormatted = formatMoney(amountMrsMinor, 'MRS');
  const feeFormatted = formatMoney(feeMrsMinor, 'MRS');
  const usdFormatted = formatMoney(amountMrsMinor, 'USD');
  const usdTotalFormatted = formatMoney(amountMrsMinor + feeMrsMinor, 'USD');

  const senderName = direction === 'EARTH_TO_MARS' ? 'Maya’s mum' : 'Maya P.';
  const senderLocation = direction === 'EARTH_TO_MARS' ? 'Solihull, UK' : 'Gale Crater, Mars';
  const routeLabel =
    direction === 'MARS_TO_MARS'
      ? `${senderLocation} to ${recipientLocation} (local)`
      : `${senderLocation} to ${recipientLocation}`;
  const ctaLabel =
    direction === 'MARS_TO_MARS'
      ? 'Send local transfer'
      : direction === 'MARS_TO_EARTH'
        ? `Send to ${recipientShortLoc}`
        : `Send to ${recipientShortLoc === 'Gale Crater' ? 'Gale' : recipientShortLoc}`;

  const shareToken = params.shareToken ?? buildShareToken(direction, msdValueDate);

  // Derive timeline UTC instants cleanly from active scenario & OWLT (never stale 17:23:09Z on 2028!).
  const owlt = snapshot.owltRoundedSeconds;
  const submitMs = snapshot.clock.utcMs;
  const dispatchMs = isDefaultClear ? Date.parse('2026-12-24T17:15:00Z') : submitMs + 660_000;
  const arriveMs = isDefaultClear ? Date.parse('2026-12-24T17:23:09Z') : dispatchMs + owlt * 1000;
  const ackMs = arriveMs + 30_000;
  const settleMs = ackMs + owlt * 1000;
  const totalSec = Math.max(1, Math.round((settleMs - submitMs) / 1000));
  const pct = (ms: number) => Number((((ms - submitMs) / (totalSec * 1000)) * 100).toFixed(1));

  const t0 = hhmmssZ(formatUtcIso(submitMs));
  const t1 = hhmmssZ(formatUtcIso(dispatchMs));
  const t2 = hhmmssZ(formatUtcIso(arriveMs));
  const t3 = hhmmssZ(formatUtcIso(ackMs));
  const t4 = hhmmssZ(formatUtcIso(settleMs));

  const timelineSteps: TimelineStepSpec[] =
    direction === 'MARS_TO_MARS'
      ? [
          {
            id: 'queued',
            label: 'Initiated',
            utc: t0,
            sub: 'Single Mars DB tx',
            mobileSub: 'Sorted FOR UPDATE lock on sender & recipient rows',
            pct: 0,
            isMars: true,
            isEnd: false,
            isTop: false,
            markKind: 'queued',
          },
          {
            id: 'settled',
            label: 'Settled',
            utc: t0,
            sub: `${recipientName}, ${recipientShortLoc}`,
            mobileSub: '201 Instant ACID · < 200 ms local finality',
            pct: 100,
            isMars: true,
            isEnd: true,
            isTop: false,
            markKind: 'settled',
          },
        ]
      : direction === 'MARS_TO_EARTH'
        ? [
            {
              id: 'queued',
              label: 'Queued',
              utc: t0,
              sub: `Held until ${t1.slice(0, 5)}Z`,
              mobileSub: `Cancel window open until ${t1}`,
              pct: 0,
              isMars: false,
              isEnd: false,
              isTop: false,
              markKind: 'queued',
            },
            {
              id: 'dispatched',
              label: 'Dispatched',
              utc: t1,
              sub: 'Mars Ed25519 uplink',
              mobileSub: `Ed25519 Mars→Earth batch · ${snapshot.owltRoundedLabel} outbound light`,
              pct: pct(dispatchMs),
              isMars: true,
              isEnd: false,
              isTop: false,
              markKind: 'dispatched',
            },
            {
              id: 'received',
              label: 'Received',
              utc: t2,
              sub: `${recipientName}, ${recipientShortLoc}`,
              mobileSub: `${recipientName}, ${recipientShortLoc} (Earth correspondent credit)`,
              pct: pct(arriveMs),
              isMars: false,
              isEnd: false,
              isTop: false,
              markKind: 'credited',
            },
            {
              id: 'ack',
              label: 'ACK signed',
              utc: t3,
              sub: '+30 s Earth processing',
              mobileSub: `+30 s Earth processing · ${snapshot.owltRoundedLabel} return light`,
              pct: pct(ackMs),
              isMars: false,
              isEnd: false,
              isTop: true,
              markKind: 'credited',
            },
            {
              id: 'settled',
              label: 'Settled',
              utc: t4,
              sub: 'Mars confirms finality',
              mobileSub: 'Mars verifies ACK and clears EARTH_CLEARING_OUT',
              pct: 100,
              isMars: true,
              isEnd: true,
              isTop: false,
              markKind: 'settled',
            },
          ]
        : [
            {
              id: 'queued',
              label: 'Queued',
              utc: t0,
              sub: `Held until ${t1.slice(0, 5)}Z`,
              mobileSub: `Cancel window open until ${t1} (11m 00s)`,
              pct: 0,
              isMars: false,
              isEnd: false,
              isTop: false,
              markKind: 'queued',
            },
            {
              id: 'dispatched',
              label: 'Dispatched',
              utc: t1,
              sub: 'Ed25519 uplink batch',
              mobileSub: `Ed25519 uplink batch · ${snapshot.owltRoundedLabel} outbound light`,
              pct: pct(dispatchMs),
              isMars: false,
              isEnd: false,
              isTop: false,
              markKind: 'dispatched',
            },
            {
              id: 'received',
              label: 'Credited',
              utc: t2,
              sub: `${recipientName}, ${recipientShortLoc}`,
              mobileSub: `${recipientName}, ${recipientShortLoc} (irrevocable Mars finality)`,
              pct: pct(arriveMs),
              isMars: true,
              isEnd: false,
              isTop: false,
              markKind: 'credited',
            },
            {
              id: 'ack',
              label: 'ACK signed',
              utc: t3,
              sub: '+30 s Mars processing',
              mobileSub: `+30 s Mars processing · ${snapshot.owltRoundedLabel} return light`,
              pct: pct(ackMs),
              isMars: true,
              isEnd: false,
              isTop: true,
              markKind: 'credited',
            },
            {
              id: 'settled',
              label: 'Settled',
              utc: t4,
              sub: 'Earth confirms finality',
              mobileSub: 'Earth confirms finality after return ACK arrives',
              pct: 100,
              isMars: false,
              isEnd: true,
              isTop: false,
              markKind: 'settled',
            },
          ];

  if (direction === 'EARTH_TO_MARS') {
    const gbpPrincipal = calculateSourceForTargetMrs(
      amountMrsMinor,
      'GBP',
      SEED_GBP_TO_USD_RATE,
    ).sourceMinor;
    const gbpTotal = calculateSourceForTargetMrs(
      amountMrsMinor + feeMrsMinor,
      'GBP',
      SEED_GBP_TO_USD_RATE,
    ).sourceMinor;
    return {
      id: params.id ?? snapshot.sampleTransfer.id,
      direction,
      shareToken,
      senderName,
      senderLocation,
      recipientName,
      recipientLocation,
      recipientAccountNumber,
      routeLabel,
      ctaLabel,
      scenarioDateLabel,
      amountMrsMinor,
      feeMrsMinor,
      sourceCurrency: 'GBP',
      sourcePrincipalMinor: gbpPrincipal,
      sourceTotalMinor: gbpTotal,
      payoutGbpMinor: null,
      principalFormatted,
      feeFormatted,
      sourceFormatted: `${formatMoney(gbpPrincipal, 'GBP')} (${formatMoney(gbpTotal, 'GBP')} incl. ${feeFormatted} fee)`,
      totalDebitFormatted: formatMoney(gbpTotal, 'GBP'),
      usdFormatted,
      usdTotalFormatted,
      bridgeFormatted: `${formatMoney(gbpTotal, 'GBP')} → ${usdTotalFormatted} → ${principalFormatted} + ${feeFormatted} fee`,
      msdValueDate,
      afterCutoff,
      payeeMatchLabel: params.payeeMatchStatus ?? 'EXACT_MATCH',
      note: params.note ?? '',
      timelineSteps,
    };
  }

  if (direction === 'MARS_TO_EARTH') {
    const fx = calculateFxQuote({
      direction: 'MARS_TO_EARTH',
      sourceCurrency: 'MRS',
      targetCurrency: 'GBP',
      amountMinor: amountMrsMinor,
      feeMinor: feeMrsMinor,
      gbpToUsdRate: SEED_GBP_TO_USD_RATE,
    });
    const payoutFormatted = formatMoney(fx.settlementMinor, 'GBP');
    const totalDebitFormatted = formatMoney(amountMrsMinor + feeMrsMinor, 'MRS');
    return {
      id: params.id ?? `demo-m2e-${snapshot.id}`,
      direction,
      shareToken,
      senderName,
      senderLocation,
      recipientName,
      recipientLocation,
      recipientAccountNumber,
      routeLabel,
      ctaLabel,
      scenarioDateLabel,
      amountMrsMinor,
      feeMrsMinor,
      sourceCurrency: 'MRS',
      sourcePrincipalMinor: amountMrsMinor,
      sourceTotalMinor: amountMrsMinor + feeMrsMinor,
      payoutGbpMinor: fx.settlementMinor,
      principalFormatted,
      feeFormatted,
      sourceFormatted: `${totalDebitFormatted} (${principalFormatted} + ${feeFormatted} fee)`,
      totalDebitFormatted,
      usdFormatted,
      usdTotalFormatted,
      bridgeFormatted: `MRS (1.00) → USD (0.78740157) → ${payoutFormatted} indicative`,
      msdValueDate,
      afterCutoff,
      payeeMatchLabel: params.payeeMatchStatus ?? 'EXACT_MATCH',
      note: params.note ?? '',
      timelineSteps,
    };
  }

  return {
    id: params.id ?? `demo-m2m-${snapshot.id}`,
    direction,
    shareToken,
    senderName,
    senderLocation,
    recipientName,
    recipientLocation,
    recipientAccountNumber,
    routeLabel,
    ctaLabel,
    scenarioDateLabel,
    amountMrsMinor,
    feeMrsMinor: 0n,
    sourceCurrency: 'MRS',
    sourcePrincipalMinor: amountMrsMinor,
    sourceTotalMinor: amountMrsMinor,
    payoutGbpMinor: null,
    principalFormatted,
    feeFormatted: 'MRS\u00A00.00',
    sourceFormatted: principalFormatted,
    totalDebitFormatted: principalFormatted,
    usdFormatted,
    usdTotalFormatted: usdFormatted,
    bridgeFormatted: 'Direct local Mars ledger settlement (no FX, no Earth uplink)',
    msdValueDate,
    afterCutoff,
    payeeMatchLabel: params.payeeMatchStatus ?? 'EXACT_MATCH',
    note: params.note ?? '',
    timelineSteps,
  };
}

export interface SharedClearingSnapshot {
  readonly clearingOutMinor: bigint;
  readonly clearingInMinor: bigint;
  readonly suspenseMinor: bigint;
  readonly openingOutMinor: bigint;
  readonly openingInMinor: bigint;
  readonly breakClearingAccount: 'EARTH_CLEARING_OUT' | 'EARTH_CLEARING_IN';
  readonly reconciliationStatus: ReconciliationStatus;
  readonly dlqDepth: number;
  readonly openBreakCount: number;
  readonly certificateHash: string;
  readonly outBarPct: number;
  readonly inBarPct: number;
  readonly suspenseBarPct: number;
  readonly suspenseNotToScale: boolean;
}

/**
 * Single shared gross clearing store derived from scenario + active break + DLQ count.
 * Prevents negative `EARTH_CLEARING_OUT` on `E2M`, stale `-clean` certificate hashes,
 * and `4%` inflated `SUSPENSE` bars.
 */
export function buildSharedClearingSnapshot(params: {
  readonly snapshot: ScenarioSnapshot;
  readonly activeDirection: TransferDirection;
  readonly breakDetected: boolean;
  readonly deadLetterCount: number;
}): SharedClearingSnapshot {
  const { snapshot, activeDirection, breakDetected, deadLetterCount } = params;
  const recon = snapshot.publicStatus.reconciliation;
  const openingOutMinor = BigInt(recon.inFlightM2eMinor);
  const openingInMinor = BigInt(recon.inFlightE2mMinor);
  const baseSuspense = BigInt(recon.unreconciledSuspenseMinor);

  const breakClearingAccount: 'EARTH_CLEARING_OUT' | 'EARTH_CLEARING_IN' =
    activeDirection === 'MARS_TO_EARTH' ? 'EARTH_CLEARING_OUT' : 'EARTH_CLEARING_IN';

  let clearingOutMinor = openingOutMinor;
  let clearingInMinor = openingInMinor;
  let suspenseMinor = baseSuspense;

  if (breakDetected) {
    if (breakClearingAccount === 'EARTH_CLEARING_OUT') {
      clearingOutMinor =
        openingOutMinor >= BREAK_AMOUNT_MINOR ? openingOutMinor - BREAK_AMOUNT_MINOR : 0n;
    } else {
      clearingInMinor =
        openingInMinor >= BREAK_AMOUNT_MINOR ? openingInMinor - BREAK_AMOUNT_MINOR : 0n;
    }
    suspenseMinor = baseSuspense + BREAK_AMOUNT_MINOR;
  }

  const maxVal = clearingOutMinor > clearingInMinor ? clearingOutMinor : clearingInMinor;
  const scaleBase = maxVal > suspenseMinor ? maxVal : suspenseMinor;
  const safeScale = scaleBase > 0n ? scaleBase : 1n;

  const pctOf = (value: bigint) =>
    value === 0n ? 0 : Number((value * 10000n) / safeScale) / 100;

  const suspenseBarPct = pctOf(suspenseMinor);
  const suspenseNotToScale = suspenseMinor > 0n && suspenseBarPct < 0.5;

  const baseCert = recon.certificateHash ?? `sha256:demo-${snapshot.id}`;
  const certificateHash = breakDetected
    ? `${baseCert.replace(/-(clean|in-flight-only)$/, '')}-break-detected`
    : baseCert;

  return {
    clearingOutMinor,
    clearingInMinor,
    suspenseMinor,
    openingOutMinor,
    openingInMinor,
    breakClearingAccount,
    reconciliationStatus: breakDetected ? 'BREAK_DETECTED' : recon.status,
    dlqDepth: (snapshot.publicStatus.dlqDepth ?? 0) + Math.max(0, deadLetterCount),
    openBreakCount: breakDetected ? 1 : 0,
    certificateHash,
    outBarPct: pctOf(clearingOutMinor),
    inBarPct: pctOf(clearingInMinor),
    suspenseBarPct,
    suspenseNotToScale,
  };
}

/** Format the dynamic next `18:00:00.000 MTC` cut-off demo reference for the active scenario. */
export function getScenarioCutoffReference(snapshot: ScenarioSnapshot): {
  readonly dateLabel: string;
  readonly preMsd: number;
  readonly postMsd: number;
  readonly preUtcIso: string;
  readonly exactUtcIso: string;
} {
  const exactUtcIso = snapshot.clock.nextCutoffUtcIso;
  const exactCutoffMs = Date.parse(exactUtcIso);
  const preUtcIso = formatUtcIso(exactCutoffMs - 1_000);
  const pre = getValueDateCutoff(preUtcIso);
  const post = getValueDateCutoff(exactUtcIso);
  const dateLabel = new Date(exactCutoffMs).toLocaleDateString('en-GB', {
    day: '2-digit',
    month: 'short',
    year: 'numeric',
    timeZone: 'UTC',
  });

  return {
    dateLabel,
    preMsd: pre.msdValueDate,
    postMsd: post.msdValueDate,
    preUtcIso,
    exactUtcIso,
  };
}
