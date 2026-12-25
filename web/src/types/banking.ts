/**
 * Strict TypeScript domain models & API client interfaces for Bank of Mars.
 *
 * Source of truth:
 *  - `docs/api/openapi.yaml` (version 2.0.0-design, OpenAPI 3.0.3)
 *  - `docs/db/schema.sql` & `docs/db/earth_correspondent.sql` (Chart of Accounts)
 *  - Proposed UI/UX contract extensions from `docs/design/OPENAPI_UI_FEEDBACK.md`
 *    are explicitly isolated and prefixed with `Proposed*` — do NOT assume a live
 *    backend emits them until added to `openapi.yaml`.
 */

// ---------------------------------------------------------------------------
// Core OpenAPI 3.0.3 Enums & Primitives (`openapi.yaml` v2.0.0-design)
// ---------------------------------------------------------------------------

/** MRS (Ares) is an explicitly non-ISO 4217 private ticker; USD/GBP are ISO 4217. */
export type Currency = 'MRS' | 'USD' | 'GBP';

export type TransferDirection = 'MARS_TO_MARS' | 'MARS_TO_EARTH' | 'EARTH_TO_MARS';

export type TransferStatus =
  | 'INITIATED'
  | 'QUEUED_FOR_EARTH'
  | 'IN_TRANSIT'
  | 'RETRYING'
  | 'EARTH_RECEIVED'
  | 'SETTLED'
  | 'CANCELLED'
  | 'FAILED'
  | 'REVERSED'
  | 'DEAD_LETTER';

export type ColonyCode = 'GALE' | 'HELLAS' | 'OLYMPUS';

export type LinkStatus = 'UP' | 'DEGRADED' | 'MORATORIUM';

export type EtaConfidence = 'HIGH' | 'MEDIUM' | 'MORATORIUM_ESTIMATE';

export type ReconciliationStatus = 'CLEAN' | 'IN_FLIGHT_ONLY' | 'BREAK_DETECTED';

export type BreakTaxonomy =
  | 'TIMING'
  | 'FEE_VARIANCE'
  | 'DUPLICATE'
  | 'FX_ROUNDING'
  | 'MISSING_LEG'
  | 'UNKNOWN';

export type BreakStatus = 'OPEN' | 'ASSIGNED' | 'RESOLVED' | 'WRITTEN_OFF';

export type PriorityTier = 10 | 20 | 30 | 50;

export type ApprovalActionType =
  | 'DLQ_RETRY'
  | 'SUSPENSE_WRITE_OFF'
  | 'CONJUNCTION_EDIT'
  | 'FX_RATE_UPDATE'
  | 'MANUAL_REVERSAL'
  | 'BREAK_GLASS_UNLOCK';

export type ApprovalStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'EXPIRED';

export type FundingInstrumentKind = 'BANK_ACCOUNT' | 'CARD_TOKEN' | 'PAYROLL_SOURCE';

export type FundingInstrumentStatus = 'ACTIVE' | 'REVOKED';

export type CustomerAccountType = 'CHECKING' | 'SAVINGS';

export type CustomerAccountStatus = 'ACTIVE' | 'FROZEN' | 'CLOSED';

export type AccountClass = 'ASSET' | 'LIABILITY' | 'EQUITY' | 'REVENUE' | 'EXPENSE';

export type NormalSide = 'DEBIT' | 'CREDIT';

export type LedgerSide = 'DEBIT' | 'CREDIT';

/** Exact 16 `ErrorResponse.error.code` enum values (`openapi.yaml` lines 1152–1157). */
export type ErrorCode =
  | 'VALIDATION_FAILED'
  | 'UNAUTHORIZED'
  | 'TOKEN_REUSE_DETECTED'
  | 'ACCOUNT_LOCKED'
  | 'FORBIDDEN'
  | 'NOT_FOUND'
  | 'IDEMPOTENCY_CONFLICT'
  | 'IDEMPOTENCY_IN_PROGRESS'
  | 'ILLEGAL_STATE_TRANSITION'
  | 'INSUFFICIENT_FUNDS'
  | 'QUOTE_EXPIRED'
  | 'KYC_REQUIRED'
  | 'LIMIT_EXCEEDED'
  | 'RATE_LIMITED'
  | 'DEPENDENCY_UNAVAILABLE'
  | 'INTERNAL_ERROR';

// ---------------------------------------------------------------------------
// Chart of Accounts Types (`docs/db/schema.sql` & `earth_correspondent.sql`)
// ---------------------------------------------------------------------------

export type MarsAccountType =
  | 'CHECKING'
  | 'SAVINGS'
  | 'EARTH_CLEARING_OUT'
  | 'EARTH_CLEARING_IN'
  | 'CARD_CLEARING'
  | 'SUSPENSE'
  | 'RESERVE_USD'
  | 'RESERVE_GBP'
  | 'EARTH_NOSTRO_USD'
  | 'RESERVE_BACKING_MRS'
  | 'VAULT_CASH'
  | 'CORRESPONDENT_FEE_EXPENSE'
  | 'BAD_DEBT'
  | 'ISSUANCE'
  | 'EQUITY'
  | 'FEE_INCOME'
  | 'FX_GAIN_LOSS';

export type EarthCorrespondentAccountType =
  | 'CUSTOMER_FUNDING'
  | 'BANK_OF_MARS_VOSTRO'
  | 'CUSTODIAN_RESERVE_USD'
  | 'CUSTODIAN_RESERVE_GBP'
  | 'MARS_CLEARING_OUT'
  | 'MARS_CLEARING_IN'
  | 'SUSPENSE'
  | 'CORRESPONDENT_FEE_INCOME'
  | 'FX_POSITION';

export type LedgerSourceType =
  | 'TRANSFER'
  | 'REVERSAL'
  | 'ISSUANCE'
  | 'REDEMPTION'
  | 'FEE'
  | 'FX_ADJUSTMENT'
  | 'SUSPENSE_BREAK'
  | 'SUSPENSE_RESOLUTION'
  | 'WRITE_OFF';

// ---------------------------------------------------------------------------
// OpenAPI 3.0.3 Resource Schemas (`docs/api/openapi.yaml`)
// ---------------------------------------------------------------------------

export interface Page<T> {
  items: T[];
  nextCursor?: string | null;
  hasMore: boolean;
}

export interface RegisterRequest {
  email: string;
  password: string;
  phoneE164?: string;
  residence: 'MARS' | 'EARTH';
  colonyCode?: ColonyCode;
  earthTimezone?: string;
}

export interface AcceptedMessage {
  message: string;
}

export interface LoginRequest {
  email: string;
  password: string;
  deviceId?: string;
}

export interface AuthTokenResponse {
  accessToken: string;
  refreshToken: string;
  tokenType: 'Bearer';
  expiresInSeconds: number;
}

export interface ReasonRequest {
  reason: string;
}

export interface Account {
  id: string;
  accountNumber: string;
  type: CustomerAccountType;
  accountClass: 'LIABILITY';
  normalSide: 'CREDIT';
  currency: Currency;
  status: CustomerAccountStatus;
  balanceMinor: number;
}

export interface FundingInstrument {
  id: string;
  kind: FundingInstrumentKind;
  maskedDisplay: string;
  currency: 'USD' | 'GBP';
  status: FundingInstrumentStatus;
}

export interface LedgerEntry {
  id: string;
  sequence: number;
  journalId: string;
  transferId?: string | null;
  sourceType: LedgerSourceType | string;
  side: LedgerSide;
  amountMinor: number;
  currency: Currency;
  valueDate: string;
  msdValueDate: number;
  createdAt: string;
}

export interface QuoteRequest {
  direction: TransferDirection;
  sourceCurrency: Currency;
  targetCurrency: Currency;
  amountMinor: number;
}

export interface TransferQuote {
  quoteId: string;
  direction: TransferDirection;
  sourceCurrency: Currency;
  targetCurrency: Currency;
  amountMinor: number;
  feeMinor: number;
  /** 8-decimal fixed-point string matching `^[0-9]+\.[0-9]{8}$`. */
  fxRate: string;
  settlementMinor: number;
  valueDate: string;
  msdValueDate: number;
  afterCutoff: boolean;
  conjunctionActive: boolean;
  lightTimeSeconds?: number | null;
  estimatedDepartAt?: string | null;
  estimatedArriveAt?: string | null;
  expiresAt: string;
}

export interface InternalTransferRequest {
  fromAccountId: string;
  toAccountId: string;
  amountMinor: number;
  currency: 'MRS';
  note?: string;
}

export interface MarsToEarthTransferRequest {
  fromAccountId: string;
  toEarthAccountToken: string;
  quoteId: string;
  amountMinor: number;
  currency: 'MRS';
  note?: string;
}

export interface EarthToMarsTransferRequest {
  fromFundingInstrumentId: string;
  toAccountId: string;
  quoteId: string;
  amountMinor: number;
  currency: Currency;
  note?: string;
}

export interface StructuredEta {
  earthUtc: string;
  marsMsd: number;
  marsMtc?: string;
  confidence: EtaConfidence;
}

export interface Transfer {
  id: string;
  direction: TransferDirection;
  status: TransferStatus;
  fromAccountId?: string | null;
  toAccountId?: string | null;
  toEarthMasked?: string | null;
  amountMinor: number;
  feeMinor: number;
  currency: Currency;
  settlementAmountMinor?: number | null;
  settlementCurrency?: Currency | null;
  fxRate?: string | null;
  valueDate: string;
  msdValueDate: number;
  cancelWindowUntil?: string | null;
  eta?: StructuredEta;
  failureCode?: string | null;
  createdAt: string;
  settledAt?: string | null;
}

export interface JourneyEvent {
  state: TransferStatus;
  observedAtUtc: string;
  observedAtMsd: number;
  planet: 'EARTH' | 'MARS';
  note?: string;
}

export interface TransferJourney {
  transferId?: string;
  direction: TransferDirection;
  status: TransferStatus;
  queuePosition?: number | null;
  lightTimeSeconds: number;
  distanceKm?: number | null;
  eta?: StructuredEta;
  events: JourneyEvent[];
}

export interface DualPlanetTime {
  utc: string;
  msd: number;
  mtc: string;
  colonies: Record<ColonyCode, string> & Record<string, string>;
}

export interface EarthLinkStatus {
  status: LinkStatus;
  distanceKm: number;
  oneWayLightTimeSeconds: number;
  roundTripSeconds: number;
  queueDepth: number;
  moratoriumEndsAt?: string | null;
  asOfUtc: string;
}

export interface ConjunctionWindow {
  conjunctionAt: string;
  moratoriumStart: string;
  moratoriumEnd: string;
  minSepDeg?: number | null;
  source: string;
}

export interface ConjunctionWindowList {
  windows: ConjunctionWindow[];
}

export interface ReconciliationCertificate {
  status: ReconciliationStatus;
  asOfMarsMsd: number;
  asOfEarthUtc: string;
  inFlightM2eMinor: number;
  inFlightE2mMinor: number;
  unreconciledSuspenseMinor: number;
  lagSols: number;
  certificateHash?: string;
}

export interface PublicStatus {
  linkStatus: LinkStatus;
  queueDepth: number;
  dlqDepth?: number;
  settlementP95Ms: number | null;
  sloWindow: string;
  reconciliation: ReconciliationCertificate;
}

export interface Notification {
  id: string;
  transferId?: string | null;
  type: string;
  deliveryStatus: 'PENDING' | 'SENT' | 'FAILED';
  readAt?: string | null;
  createdAt: string;
}

export interface SettlementQueueItem {
  id: string;
  transferId: string;
  messageSeq: number;
  direction: 'MARS_TO_EARTH' | 'EARTH_TO_MARS';
  state: TransferStatus;
  priority: PriorityTier;
  attempts: number;
  maxAttempts: number;
  nextRetryAt: string;
  lastError?: string | null;
}

export interface ApprovalRequest {
  id: string;
  actionType: ApprovalActionType;
  targetId: string;
  status: ApprovalStatus;
  makerId: string;
  makerReason: string;
  checkerId?: string | null;
  expiresAt: string;
}

export interface ReconciliationRun {
  id: string;
  asOfMarsMsd: number;
  asOfEarthUtc: string;
  marsClearingOutMinor?: number;
  marsClearingInMinor?: number;
  inFlightM2eMinor?: number;
  inFlightE2mMinor?: number;
  unreconciledSuspenseMinor: number;
  status: ReconciliationStatus;
  certificateHash: string;
}

export interface ReconciliationBreak {
  id: string;
  taxonomy: BreakTaxonomy;
  deltaMinor: number;
  currency: Currency;
  status: BreakStatus;
  slaDueAt: string;
}

export interface ReconciliationReport {
  runs: ReconciliationRun[];
  openBreaks: ReconciliationBreak[];
}

export interface ErrorDetail {
  field: string;
  issue: string;
}

export interface ErrorResponse {
  error: {
    code: ErrorCode;
    message: string;
    traceId: string;
    details?: ErrorDetail[];
  };
}

// ---------------------------------------------------------------------------
// Proposed Contract Extensions (`docs/design/OPENAPI_UI_FEEDBACK.md`)
// NOT yet present in `docs/api/openapi.yaml` v2.0.0-design.
// ---------------------------------------------------------------------------

/** @proposed OPENAPI_UI_FEEDBACK.md §1 P0 — Confirmation of Payee. */
export type PayeeMatchStatus = 'EXACT_MATCH' | 'PARTIAL_MATCH' | 'NO_MATCH' | 'UNAVAILABLE';

/** @proposed OPENAPI_UI_FEEDBACK.md §1 P0 — `POST /recipients/verify`. */
export interface ProposedRecipientVerifyRequest {
  accountNumber: string;
  accountHolderName: string;
}

/** @proposed OPENAPI_UI_FEEDBACK.md §1 P0 — `POST /recipients/verify` response. */
export interface ProposedRecipientVerifyResponse {
  matchStatus: PayeeMatchStatus;
  maskedHint?: string;
  checkedAtUtc: string;
}

/** @proposed OPENAPI_UI_FEEDBACK.md §1 P1 — Structured cancel reason enum. */
export type CancelReasonCode =
  | 'WRONG_RECIPIENT'
  | 'WRONG_AMOUNT'
  | 'CHANGED_MIND'
  | 'DUPLICATE'
  | 'OTHER';

/** @proposed OPENAPI_UI_FEEDBACK.md §1 P1 — Extended cancel payload. */
export interface ProposedCancelTransferRequest {
  reasonCode: CancelReasonCode;
  /** Required only when `reasonCode === 'OTHER'` (mandatory 10–500 chars for OPS). */
  reason?: string;
}

/** @proposed OPENAPI_UI_FEEDBACK.md §1 P1 — Explicit FX conversion leg breakdown. */
export interface ProposedFxBreakdownLeg {
  leg: 'GBP_USD' | 'USD_MRS' | 'MRS_USD' | 'USD_GBP';
  rate: string;
  inCurrency: Currency;
  inMinor: number;
  outCurrency: Currency;
  outMinor: number;
}

/** @proposed OPENAPI_UI_FEEDBACK.md §1 P1 — Extended `TransferQuote`. */
export interface ProposedTransferQuote extends TransferQuote {
  /** @proposed */
  nextCutoffUtc?: string;
  /** @proposed */
  nextCutoffMtc?: string;
  /** @proposed */
  distanceKm?: number;
  /** @proposed */
  moratoriumEndsAt?: string | null;
  /** @proposed */
  fxBreakdown?: ProposedFxBreakdownLeg[];
}

/** @proposed OPENAPI_UI_FEEDBACK.md §1 P0/P2 — Extended `Transfer`. */
export interface ProposedTransfer extends Transfer {
  /** @proposed Owner-only share token (never returned inside `/track/{shareToken}`). */
  shareToken?: string | null;
  /** @proposed Masked label e.g. `"Maya P. · Gale Crater"`. */
  recipientDisplayLabel?: string;
}

/** @proposed OPENAPI_UI_FEEDBACK.md §1 P0/P1/P2 — Extended `TransferJourney`. */
export interface ProposedTransferJourney extends TransferJourney {
  /** @proposed Owner-only share token. */
  shareToken?: string | null;
  /** @proposed Total queue depth beside `queuePosition` (`#4 of 19`). */
  queueTotal?: number | null;
  /** @proposed Anti-Sybil priority tier. */
  priorityTier?: PriorityTier;
  /** @proposed */
  dispatchedAtUtc?: string | null;
  /** @proposed */
  lightTimeRemainingSeconds?: number | null;
  /** @proposed */
  etaUpdatedAtUtc?: string | null;
}

/** @proposed OPENAPI_UI_FEEDBACK.md §1 P1 — Extended `PublicStatus`. */
export interface ProposedPublicStatus extends PublicStatus {
  /** @proposed */
  nextConjunctionStartAt?: string | null;
  /** @proposed */
  moratoriumEndsAt?: string | null;
  /** @proposed */
  lastCleanReconciliationAtUtc?: string | null;
  /** @proposed Sun–Earth–Mars angle in degrees. */
  sepAngleDeg?: number;
}

// ---------------------------------------------------------------------------
// Typed Client Interface (aligned to `openapi.yaml` `operationId`s)
// No runtime network implementation exists in this design-stage core.
// ---------------------------------------------------------------------------

export interface BankOfMarsApiClient {
  getPublicStatus(): Promise<PublicStatus>;
  getCurrentTime(): Promise<DualPlanetTime>;
  getEarthLinkStatus(): Promise<EarthLinkStatus>;
  getNextConjunction(): Promise<ConjunctionWindowList>;
  trackSharedTransfer(shareToken: string): Promise<TransferJourney>;
  registerUser(request: RegisterRequest): Promise<AcceptedMessage>;
  loginUser(request: LoginRequest): Promise<AuthTokenResponse>;
  refreshToken(refreshToken: string): Promise<AuthTokenResponse>;
  logoutUser(): Promise<void>;
  listAccounts(params?: { cursor?: string; limit?: number }): Promise<Page<Account>>;
  openAccount(type: CustomerAccountType): Promise<Account>;
  getAccount(id: string): Promise<Account>;
  getAccountLedger(
    id: string,
    params?: { cursor?: string; limit?: number },
  ): Promise<Page<LedgerEntry>>;
  listFundingInstruments(): Promise<{ items: FundingInstrument[] }>;
  createFundingInstrument(request: {
    kind: FundingInstrumentKind;
    externalRefToken: string;
    currency: 'USD' | 'GBP';
  }): Promise<FundingInstrument>;
  createTransferQuote(request: QuoteRequest): Promise<TransferQuote>;
  createInternalTransfer(
    idempotencyKey: string,
    request: InternalTransferRequest,
  ): Promise<Transfer>;
  listTransfers(params?: {
    cursor?: string;
    limit?: number;
    direction?: TransferDirection;
    status?: TransferStatus;
  }): Promise<Page<Transfer>>;
  createMarsToEarthTransfer(
    idempotencyKey: string,
    request: MarsToEarthTransferRequest,
  ): Promise<Transfer>;
  createEarthToMarsTransfer(
    idempotencyKey: string,
    request: EarthToMarsTransferRequest,
  ): Promise<Transfer>;
  getTransfer(id: string): Promise<Transfer>;
  getTransferJourney(id: string): Promise<TransferJourney>;
  cancelTransferBeforeDispatch(
    idempotencyKey: string,
    id: string,
    request: ReasonRequest,
  ): Promise<Transfer>;
  reverseTransfer(
    idempotencyKey: string,
    id: string,
    request: ReasonRequest,
  ): Promise<Transfer | ApprovalRequest>;
  listNotifications(params?: { cursor?: string; limit?: number }): Promise<Page<Notification>>;
  markNotificationRead(id: string): Promise<void>;
  listEarthQueue(params?: {
    cursor?: string;
    limit?: number;
    state?: TransferStatus;
  }): Promise<Page<SettlementQueueItem>>;
  requestDlqRetry(
    idempotencyKey: string,
    id: string,
    request: ReasonRequest,
  ): Promise<ApprovalRequest>;
  decideApproval(
    id: string,
    request: { decision: 'APPROVE' | 'REJECT'; reason: string },
  ): Promise<ApprovalRequest>;
  getLatestReconciliation(): Promise<ReconciliationReport>;
  proposeConjunctionEdit(request: {
    conjunctionAt: string;
    moratoriumStart: string;
    moratoriumEnd: string;
    reason: string;
  }): Promise<ApprovalRequest>;
}
