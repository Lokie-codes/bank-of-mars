import http from 'k6/http';
import { check } from 'k6';

export const BASE_URL = __ENV.BASE_URL || 'http://host.docker.internal:8080/api/v1';

export function uuidV4() {
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0;
    const v = c === 'x' ? r : (r & 0x3) | 0x8;
    return v.toString(16);
  });
}

export function authHeaders(token, idemKey) {
  const h = {
    'Content-Type': 'application/json',
    Authorization: `Bearer ${token}`,
  };
  if (idemKey) {
    h['Idempotency-Key'] = idemKey;
  }
  return h;
}

export function sendM2M(token, fromAccountId, toAccountId, amountMinor, idemKey = uuidV4()) {
  const res = http.post(
    `${BASE_URL}/transfers`,
    JSON.stringify({
      fromAccountId,
      toAccountId,
      amountMinor,
      currency: 'MRS',
    }),
    {
      headers: authHeaders(token, idemKey),
      tags: { endpoint: 'm2m_transfer' },
    }
  );
  check(res, {
    'M2M status 201 or expected shed': (r) =>
      r.status === 201 || r.status === 409 || r.status === 429 || r.status === 503,
  });
  return res;
}

export function createQuoteAndM2E(token, fromAccountId, amountMinor = 15000) {
  const qRes = http.post(
    `${BASE_URL}/transfers/quote`,
    JSON.stringify({
      direction: 'MARS_TO_EARTH',
      sourceCurrency: 'MRS',
      targetCurrency: 'USD',
      amountMinor,
    }),
    { headers: authHeaders(token), tags: { endpoint: 'quote' } }
  );
  if (qRes.status !== 201) {
    return qRes;
  }
  const quote = qRes.json();
  const res = http.post(
    `${BASE_URL}/transfers/earth`,
    JSON.stringify({
      fromAccountId,
      toEarthAccountToken: 'tok_earth_load_dest_1234',
      quoteId: quote.quoteId,
      amountMinor,
      currency: 'MRS',
    }),
    {
      headers: authHeaders(token, uuidV4()),
      tags: { endpoint: 'm2e_transfer' },
    }
  );
  check(res, {
    'M2E status 202 or expected shed': (r) =>
      r.status === 202 || r.status === 429 || r.status === 503,
  });
  return res;
}
