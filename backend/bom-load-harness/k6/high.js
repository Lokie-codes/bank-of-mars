import { sendM2M, createQuoteAndM2E, uuidV4 } from './lib/common.js';

// High Load: 150 TPS local M2M + 50 TPS cross-planet (ADR-005 hot-row knee + conjunction drain)
export const options = {
  scenarios: {
    m2m_high: {
      executor: 'constant-arrival-rate',
      rate: 150,
      timeUnit: '1s',
      duration: __ENV.DURATION || '10m',
      preAllocatedVUs: 80,
      maxVUs: 250,
      exec: 'localM2M',
    },
    xplanet_high: {
      executor: 'constant-arrival-rate',
      rate: 50,
      timeUnit: '1s',
      duration: __ENV.DURATION || '10m',
      preAllocatedVUs: 40,
      maxVUs: 150,
      exec: 'crossPlanet',
    },
  },
  thresholds: {
    'http_req_duration{endpoint:m2m_transfer}': ['p(95)<250', 'p(99)<750'],
    http_req_failed: ['rate<0.01'],
  },
};

const TOKEN = __ENV.ACCESS_TOKEN || '';
const FROM_ID = __ENV.FROM_ACCOUNT_ID || '';
const TO_ID = __ENV.TO_ACCOUNT_ID || '';
let lastIdemKey = uuidV4();

export function localM2M() {
  // 2% duplicate idempotency replay checks zero double-debit under load
  const useReplay = Math.random() < 0.02;
  const key = useReplay ? lastIdemKey : uuidV4();
  lastIdemKey = key;
  sendM2M(TOKEN, FROM_ID, TO_ID, 100, key);
}

export function crossPlanet() {
  createQuoteAndM2E(TOKEN, FROM_ID, 15000);
}
