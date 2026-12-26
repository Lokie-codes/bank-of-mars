import { sendM2M, createQuoteAndM2E } from './lib/common.js';

// 60-minute soak test checking heap/GC/FD leaks under sustained high-minus-margin load
export const options = {
  scenarios: {
    m2m_soak: {
      executor: 'constant-arrival-rate',
      rate: 100,
      timeUnit: '1s',
      duration: __ENV.DURATION || '60m',
      preAllocatedVUs: 50,
      maxVUs: 150,
      exec: 'localM2M',
    },
    xplanet_soak: {
      executor: 'constant-arrival-rate',
      rate: 10,
      timeUnit: '1s',
      duration: __ENV.DURATION || '60m',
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
