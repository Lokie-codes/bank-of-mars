import { SharedArray } from 'k6/data';
import { sendM2M, createQuoteAndM2E } from './lib/common.js';

const ACCOUNTS = new SharedArray('accounts', () => JSON.parse(open('./accounts.json')));
const MODE = __ENV.MODE || 'normal';
const DURATION = __ENV.DURATION || '20s';

const CONFIGS = {
  normal: {
    scenarios: {
      m2m: { executor: 'constant-arrival-rate', rate: 50, timeUnit: '1s', duration: DURATION, preAllocatedVUs: 30, maxVUs: 120, exec: 'localM2M' },
      xp:  { executor: 'constant-arrival-rate', rate: 5,  timeUnit: '1s', duration: DURATION, preAllocatedVUs: 10, maxVUs: 40,  exec: 'crossPlanet' },
    },
    thresholds: {
      'http_req_duration{endpoint:m2m_transfer}': ['p(95)<200', 'p(99)<500'],
      http_req_failed: ['rate<0.01'],
    },
  },
  high: {
    scenarios: {
      m2m: { executor: 'constant-arrival-rate', rate: 150, timeUnit: '1s', duration: DURATION, preAllocatedVUs: 60, maxVUs: 250, exec: 'localM2M' },
      xp:  { executor: 'constant-arrival-rate', rate: 50,  timeUnit: '1s', duration: DURATION, preAllocatedVUs: 30, maxVUs: 120, exec: 'crossPlanet' },
    },
    thresholds: {
      'http_req_duration{endpoint:m2m_transfer}': ['p(95)<250', 'p(99)<750'],
      http_req_failed: ['rate<0.05'],
    },
  },
  intense: {
    scenarios: {
      m2m: {
        executor: 'ramping-arrival-rate',
        startRate: 200,
        timeUnit: '1s',
        preAllocatedVUs: 100,
        maxVUs: 400,
        stages: [
          { target: 200, duration: '5s' },
          { target: 500, duration: '10s' },
          { target: 750, duration: '10s' },
          { target: 100, duration: '5s' },
        ],
        exec: 'localM2M',
      },
      xp: { executor: 'constant-arrival-rate', rate: 100, timeUnit: '1s', duration: '30s', preAllocatedVUs: 40, maxVUs: 150, exec: 'crossPlanet' },
    },
    thresholds: {
      'http_req_duration{endpoint:m2m_transfer}': ['p(95)<3000'],
    },
  },
};

export const options = CONFIGS[MODE];
const TOKEN = __ENV.ACCESS_TOKEN || '';

function pickPair() {
  const i = Math.floor(Math.random() * ACCOUNTS.length);
  let j = Math.floor(Math.random() * (ACCOUNTS.length - 1));
  if (j >= i) j += 1;
  return [ACCOUNTS[i], ACCOUNTS[j]];
}

export function localM2M() {
  const [from, to] = pickPair();
  sendM2M(TOKEN, from, to, 100);
}

export function crossPlanet() {
  const [from] = pickPair();
  createQuoteAndM2E(TOKEN, from, 15000);
}
