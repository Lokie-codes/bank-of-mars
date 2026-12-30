import http from 'k6/http';
import { check } from 'k6';

export const BASE_URL = __ENV.BASE_URL || 'http://host.docker.internal:18080/api/v1';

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
      currency: 'UNI',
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
      sourceCurrency: 'UNI',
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
      currency: 'UNI',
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

export function fetchPublicStatus() {
  const res = http.get(`${BASE_URL}/status`, { tags: { endpoint: 'public_status' } });
  check(res, { 'status 200': (r) => r.status === 200 });
  return res;
}

export function fetchAnalyticsOverview(token) {
  const res = http.get(`${BASE_URL}/analytics/overview`, {
    headers: authHeaders(token),
    tags: { endpoint: 'analytics_overview' },
  });
  check(res, { 'analytics 200 or 403': (r) => r.status === 200 || r.status === 403 });
  return res;
}

export function fetchStructuredLogs(token, limit = 50) {
  const res = http.get(`${BASE_URL}/logs?limit=${limit}`, {
    headers: authHeaders(token),
    tags: { endpoint: 'logs_query' },
  });
  check(res, { 'logs 200 or 403': (r) => r.status === 200 || r.status === 403 });
  return res;
}

export function fetchAuditEvents(token, limit = 50) {
  const res = http.get(`${BASE_URL}/audit?limit=${limit}`, {
    headers: authHeaders(token),
    tags: { endpoint: 'audit_query' },
  });
  check(res, { 'audit 200 or 403': (r) => r.status === 200 || r.status === 403 });
  return res;
}

export function fetchTimeAndLink() {
  const t = http.get(`${BASE_URL}/time/now`, { tags: { endpoint: 'time_now' } });
  const l = http.get(`${BASE_URL}/earth-link/status`, { tags: { endpoint: 'earth_link_status' } });
  check(t, { 'time 200': (r) => r.status === 200 });
  check(l, { 'link 200': (r) => r.status === 200 });
  return { time: t, link: l };
}
