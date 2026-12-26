import { sendM2M, createQuoteAndM2E } from './lib/common.js';

// Normal Load: 50 TPS local M2M + 5 TPS cross-planet for 5 min (TEST_STRATEGY.md §4)
export const options = {
  scenarios: {
    m2m_steady: {
      executor: 'constant-arrival-rate',
      rate: 50,
      timeUnit: '1s',
      duration: __ENV.DURATION || '5m',
      preAllocatedVUs: 40,
      maxVUs: 120,
      exec: 'localM2M',
    },
    xplanet_steady: {
      executor: 'constant-arrival-rate',
      rate: 5,
      timeUnit: '1s',
      duration: __ENV.DURATION || '5m',
      preAllocatedVUs: 15,
      maxVUs: 40,
      exec: 'crossPlanet',
    },
  },
  thresholds: {
    'http_req_duration{endpoint:m2m_transfer}': ['p(95)<200', 'p(99)<500'],
    http_req_failed: ['rate<0.001'],
  },
};

const TOKEN = __ENV.ACCESS_TOKEN || '';
const FROM_ID = __ENV.FROM_ACCOUNT_ID || '';
const TO_ID = __ENV.TO_ACCOUNT_ID || '';

export function localM2M() {
  sendM2M(TOKEN, FROM_ID, TO_ID, 100);
}

export function crossPlanet() {
  createQuoteAndM2E(TOKEN, FROM_ID, 15000);
}
