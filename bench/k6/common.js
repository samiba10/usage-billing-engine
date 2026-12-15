// Shared by the k6 scenarios: where the API is and how to authenticate.
import encoding from 'k6/encoding';
import http from 'k6/http';

export const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
export const API_KEY = __ENV.API_KEY || 'dev-ingestion-key';
const ADMIN = `${__ENV.ADMIN_USER || 'admin'}:${__ENV.ADMIN_PASSWORD || 'admin-dev-password'}`;

export const adminHeaders = {
  Authorization: `Basic ${encoding.b64encode(ADMIN)}`,
  'Content-Type': 'application/json',
  'X-Requested-With': 'XMLHttpRequest',
};
export const ingestHeaders = { 'X-Api-Key': API_KEY, 'Content-Type': 'application/json' };

/** Measured requests carry this tag; thresholds on it make k6 export their own duration and count. */
export const MEASURED = { kind: 'measured' };
export const measuredThresholds = {
  'http_req_duration{kind:measured}': ['max>=0'],
  'http_reqs{kind:measured}': ['count>=0'],
  'http_req_failed{kind:measured}': ['rate<0.01'],
};

/** Creates meter api_calls (409 = exists) and a fresh customer for this run; returns its external ref. */
export function benchCustomer(prefix) {
  const meter = http.post(`${BASE_URL}/v1/meters`, JSON.stringify({ code: 'api_calls', unit: 'call', aggregation: 'SUM' }), {
    headers: adminHeaders,
    responseCallback: http.expectedStatuses(201, 409), // 409 = exists: not a failed request
  });
  if (meter.status !== 201 && meter.status !== 409) throw new Error(`meter: ${meter.status} ${meter.body}`);
  const ref = `${prefix}-${Date.now()}`;
  const customer = http.post(`${BASE_URL}/v1/customers`, JSON.stringify({ externalRef: ref, name: `Benchmark ${prefix}` }), {
    headers: adminHeaders,
  });
  if (customer.status !== 201) throw new Error(`customer: ${customer.status} ${customer.body}`);
  return ref;
}
