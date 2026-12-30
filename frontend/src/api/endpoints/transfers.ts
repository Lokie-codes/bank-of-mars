import { apiRequest } from '../client';
import type {
  EarthToMarsTransferRequest,
  InternalTransferRequest,
  MarsToEarthTransferRequest,
  QuoteRequest,
  ReasonRequest,
  Transfer,
  TransferDirection,
  TransferJourney,
  TransferPage,
  TransferQuote,
  TransferStatus,
} from '../types';

export interface ListTransfersParams {
  cursor?: string;
  limit?: number;
  direction?: TransferDirection;
  status?: TransferStatus;
  search?: string;
}

export const transfersApi = {
  list: (params?: ListTransfersParams) =>
    apiRequest<TransferPage>('/transfers', {
      query: {
        cursor: params?.cursor,
        limit: params?.limit ?? 25,
        direction: params?.direction,
        status: params?.status,
        search: params?.search,
      },
    }),

  get: (id: string) => apiRequest<Transfer>(`/transfers/${encodeURIComponent(id)}`),

  getJourney: (id: string) =>
    apiRequest<TransferJourney>(`/transfers/${encodeURIComponent(id)}/journey`),

  quote: (payload: QuoteRequest, signal?: AbortSignal) =>
    apiRequest<TransferQuote>('/transfers/quote', {
      method: 'POST',
      body: payload,
      signal,
    }),

  createInternal: (payload: InternalTransferRequest, idempotencyKey: string) =>
    apiRequest<Transfer>('/transfers', {
      method: 'POST',
      body: payload,
      idempotencyKey,
    }),

  createMarsToEarth: (payload: MarsToEarthTransferRequest, idempotencyKey: string) =>
    apiRequest<Transfer>('/transfers/earth', {
      method: 'POST',
      body: payload,
      idempotencyKey,
    }),

  createEarthToMars: (payload: EarthToMarsTransferRequest, idempotencyKey: string) =>
    apiRequest<Transfer>('/transfers/earth-to-mars', {
      method: 'POST',
      body: payload,
      idempotencyKey,
    }),

  cancel: (id: string, payload: ReasonRequest, idempotencyKey: string) =>
    apiRequest<Transfer>(`/transfers/${encodeURIComponent(id)}/cancel`, {
      method: 'POST',
      body: payload,
      idempotencyKey,
    }),
};
