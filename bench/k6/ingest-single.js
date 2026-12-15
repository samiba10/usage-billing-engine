// Single-event ingestion: 32 VUs for 60 s, one new event per request (POST /v1/events/one -> 202).
import { check } from 'k6';
import http from 'k6/http';
import { Counter } from 'k6/metrics';
import { BASE_URL, benchCustomer, ingestHeaders, MEASURED, measuredThresholds } from './common.js';

const accepted = new Counter('events_accepted');

export const options = {
  vus: Number(__ENV.VUS || 32),
  duration: __ENV.DURATION || '60s',
  thresholds: { ...measuredThresholds, checks: ['rate>0.99'] },
  summaryTrendStats: ['avg', 'med', 'p(95)', 'p(99)', 'max'],
};

export function setup() {
  return { ref: benchCustomer('bench-single'), occurredAt: new Date(Date.now() - 3_600_000).toISOString() };
}

export default function (data) {
  const event = {
    eventId: `s-${__VU}-${__ITER}`,
    customerRef: data.ref,
    meterCode: 'api_calls',
    quantity: (__ITER % 50) + 1,
    occurredAt: data.occurredAt,
  };
  const res = http.post(`${BASE_URL}/v1/events/one`, JSON.stringify(event), { headers: ingestHeaders, tags: MEASURED });
  if (check(res, { 'status 202 ACCEPTED': (r) => r.status === 202 && r.json('status') === 'ACCEPTED' })) accepted.add(1);
}
