// Batched ingestion: 8 VUs for 60 s, each request 1,000 new events (POST /v1/events).
// events/s = requests/s x 1,000; every event must come back ACCEPTED.
import { check } from 'k6';
import http from 'k6/http';
import { Counter } from 'k6/metrics';
import { BASE_URL, benchCustomer, ingestHeaders, MEASURED, measuredThresholds } from './common.js';

const BATCH = 1000;
const accepted = new Counter('events_accepted');
const notAccepted = new Counter('events_not_accepted');

export const options = {
  vus: Number(__ENV.VUS || 8),
  duration: __ENV.DURATION || '60s',
  thresholds: { ...measuredThresholds, events_not_accepted: ['count<1'] },
  summaryTrendStats: ['avg', 'med', 'p(95)', 'p(99)', 'max'],
};

export function setup() {
  return { ref: benchCustomer('bench-batch'), occurredAt: new Date(Date.now() - 3_600_000).toISOString() };
}

export default function (data) {
  const events = [];
  for (let i = 0; i < BATCH; i++) {
    events.push({
      eventId: `b-${__VU}-${__ITER}-${i}`,
      customerRef: data.ref,
      meterCode: 'api_calls',
      quantity: (i % 50) + 1,
      occurredAt: data.occurredAt,
    });
  }
  const res = http.post(`${BASE_URL}/v1/events`, JSON.stringify({ events }), { headers: ingestHeaders, timeout: '120s', tags: MEASURED });
  const ok = check(res, { 'status 200': (r) => r.status === 200 });
  if (!ok) {
    notAccepted.add(BATCH);
    return;
  }
  const n = res.json('results').filter((r) => r.status === 'ACCEPTED').length;
  accepted.add(n);
  notAccepted.add(BATCH - n);
}
