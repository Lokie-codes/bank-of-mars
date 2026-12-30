import { fetchPublicStatus, fetchTimeAndLink, fetchAnalyticsOverview, fetchStructuredLogs, fetchAuditEvents } from './lib/common.js';

// Observability & Ops Read Load: exercises public status, dual-planet time/link, analytics, logs, and audit APIs.
export const options = {
  scenarios: {
    public_telemetry: {
      executor: 'constant-arrival-rate',
      rate: 25,
      timeUnit: '1s',
      duration: __ENV.DURATION || '2m',
      preAllocatedVUs: 10,
      maxVUs: 40,
      exec: 'publicReads',
    },
    ops_dashboards: {
      executor: 'constant-arrival-rate',
      rate: 10,
      timeUnit: '1s',
      duration: __ENV.DURATION || '2m',
      preAllocatedVUs: 10,
      maxVUs: 30,
      exec: 'opsReads',
    },
  },
  thresholds: {
    'http_req_duration{endpoint:public_status}': ['p(95)<150'],
    'http_req_duration{endpoint:analytics_overview}': ['p(95)<300'],
    'http_req_duration{endpoint:logs_query}': ['p(95)<200'],
    'http_req_duration{endpoint:audit_query}': ['p(95)<250'],
    http_req_failed: ['rate<0.01'],
  },
};

const TOKEN = __ENV.ACCESS_TOKEN || '';

export function publicReads() {
  fetchPublicStatus();
  fetchTimeAndLink();
}

export function opsReads() {
  if (!TOKEN) {
    return;
  }
  fetchAnalyticsOverview(TOKEN);
  fetchStructuredLogs(TOKEN, 50);
  fetchAuditEvents(TOKEN, 50);
}
