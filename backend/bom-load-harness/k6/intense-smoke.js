import { sendM2M, createQuoteAndM2E, uuidV4 } from './lib/common.js';

// Fast Intense Smoke: ramps 200 -> 500 -> 750 -> 100 TPS over 35s + 5% duplicate key storm
export const options = {
  scenarios: {
    m2m_ramp: {
      executor: 'ramping-arrival-rate',
      startRate: 200,
      timeUnit: '1s',
      preAllocatedVUs: 100,
      maxVUs: 300,
      stages: [
        { target: 200, duration: '8s' },
        { target: 500, duration: '10s' },
        { target: 750, duration: '10s' },
        { target: 100, duration: '7s' },
      ],
      exec: 'localM2M',
    },
    xplanet_burst: {
      executor: 'constant-arrival-rate',
      rate: 100,
      timeUnit: '1s',
      duration: '35s',
      preAllocatedVUs: 40,
      maxVUs: 120,
      exec: 'crossPlanet',
    },
  },
  thresholds: {
    'http_req_duration{endpoint:m2m_transfer}': ['p(95)<3000'],
  },
};

const TOKEN = __ENV.ACCESS_TOKEN || '';
const FROM_ID = __ENV.FROM_ACCOUNT_ID || '';
const TO_ID = __ENV.TO_ACCOUNT_ID || '';
let sharedKey = uuidV4();

export function localM2M() {
  const key = Math.random() < 0.05 ? sharedKey : uuidV4();
  if (Math.random() < 0.25) sharedKey = key;
  sendM2M(TOKEN, FROM_ID, TO_ID, 100, key);
}

export function crossPlanet() {
  createQuoteAndM2E(TOKEN, FROM_ID, 15000);
}
