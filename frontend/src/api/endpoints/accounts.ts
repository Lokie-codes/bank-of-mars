import { apiRequest } from '../client';
import type {
  Account,
  AccountPage,
  CreateAccountRequest,
  CreateFundingInstrumentRequest,
  FundingInstrument,
  FundingInstrumentListResponse,
  LedgerEntryPage,
} from '../types';

export const accountsApi = {
  list: (params?: { cursor?: string; limit?: number }) =>
    apiRequest<AccountPage>('/accounts', {
      query: { cursor: params?.cursor, limit: params?.limit ?? 50 },
    }),

  get: (id: string) => apiRequest<Account>(`/accounts/${encodeURIComponent(id)}`),

  open: (payload: CreateAccountRequest) =>
    apiRequest<Account>('/accounts', {
      method: 'POST',
      body: payload,
    }),

  getLedger: (id: string, params?: { cursor?: string; limit?: number }) =>
    apiRequest<LedgerEntryPage>(`/accounts/${encodeURIComponent(id)}/ledger`, {
      query: { cursor: params?.cursor, limit: params?.limit ?? 50 },
    }),

  listFundingInstruments: () => apiRequest<FundingInstrumentListResponse>('/funding-instruments'),

  createFundingInstrument: (payload: CreateFundingInstrumentRequest) =>
    apiRequest<FundingInstrument>('/funding-instruments', {
      method: 'POST',
      body: payload,
    }),
};
