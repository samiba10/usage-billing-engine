// Period close: one call to POST /v1/periods/close-due after bench/seed-close.* made N customers whose first
// period is due, with their events. Reports the server's own `millis` and the request duration.
import { check } from 'k6';
import http from 'k6/http';
import { Trend } from 'k6/metrics';
import { adminHeaders, BASE_URL, MEASURED, measuredThresholds } from './common.js';

const EXPECTED = Number(__ENV.EXPECTED_PERIODS || 1000);
const closeMillis = new Trend('close_millis', true);
const periodsClosed = new Trend('periods_closed');

export const options = {
  vus: 1,
  iterations: 1,
  summaryTrendStats: ['avg', 'max'],
  thresholds: { ...measuredThresholds, checks: ['rate==1'] },
};

export default function () {
  const res = http.post(`${BASE_URL}/v1/periods/close-due`, null, { headers: adminHeaders, timeout: '600s', tags: MEASURED });
  const ok = check(res, {
    'status 200': (r) => r.status === 200,
    [`closed ${EXPECTED} periods`]: (r) => r.status === 200 && r.json('count') === EXPECTED,
  });
  if (res.status === 200) {
    closeMillis.add(res.json('millis'));
    periodsClosed.add(res.json('count'));
    console.log(`close-due: ${res.json('count')} periods in ${res.json('millis')} ms (request ${res.timings.duration.toFixed(0)} ms)`);
  } else if (!ok) {
    console.error(`close-due failed: ${res.status} ${res.body}`);
  }
}
