import type { components } from './schema';

export type Currency = components['schemas']['Currency'];
export type TransferDirection = components['schemas']['TransferDirection'];
export type TransferStatus = components['schemas']['TransferStatus'];
export type RegisterRequest = components['schemas']['RegisterRequest'];
export type AcceptedMessage = components['schemas']['AcceptedMessage'];
export type LoginRequest = components['schemas']['LoginRequest'];
export type AuthTokenResponse = components['schemas']['AuthTokenResponse'];
export type CurrentUser = components['schemas']['CurrentUser'];
export type Account = components['schemas']['Account'];
export type AccountPage = components['schemas']['AccountPage'];
export type FundingInstrument = components['schemas']['FundingInstrument'];
export type LedgerEntry = components['schemas']['LedgerEntry'];
export type LedgerEntryPage = components['schemas']['LedgerEntryPage'];
export type QuoteRequest = components['schemas']['QuoteRequest'];
export type TransferQuote = components['schemas']['TransferQuote'];
export type InternalTransferRequest = components['schemas']['InternalTransferRequest'];
export type MarsToEarthTransferRequest = components['schemas']['MarsToEarthTransferRequest'];
export type EarthToMarsTransferRequest = components['schemas']['EarthToMarsTransferRequest'];
export type StructuredEta = components['schemas']['StructuredEta'];
export type Transfer = components['schemas']['Transfer'];
export type TransferPage = components['schemas']['TransferPage'];
export type JourneyEvent = components['schemas']['JourneyEvent'];
export type TransferJourney = components['schemas']['TransferJourney'];
export type DualPlanetTime = components['schemas']['DualPlanetTime'];
export type EarthLinkStatus = components['schemas']['EarthLinkStatus'];
export type ConjunctionWindowList = components['schemas']['ConjunctionWindowList'];
export type PublicStatus = components['schemas']['PublicStatus'];
export type Notification = components['schemas']['Notification'];
export type NotificationPage = components['schemas']['NotificationPage'];
export type ReasonRequest = components['schemas']['ReasonRequest'];
export type ErrorResponse = components['schemas']['ErrorResponse'];

export type BomErrorCode = ErrorResponse['error']['code'];
export type ErrorDetail = NonNullable<ErrorResponse['error']['details']>[number];

export interface CreateAccountRequest {
  type: 'CHECKING' | 'SAVINGS';
}

export interface CreateFundingInstrumentRequest {
  kind: FundingInstrument['kind'];
  externalRefToken: string;
  currency: FundingInstrument['currency'];
}

export interface FundingInstrumentListResponse {
  items: FundingInstrument[];
}
