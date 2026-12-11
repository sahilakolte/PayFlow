// Zero double charge test. Runs while jenkins is rolling out new pods.
// Every payment is sent 3 times with the same Idempotency-Key (and the first
// send is 2 requests at the same time). All answers must have the same payment id.
// Run: k6 run -e BASE_URL=http://payflow.local -e API_KEY=sk_test_... zero-double-charge.js
import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter } from 'k6/metrics';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:9080';
const API_KEY = __ENV.API_KEY || 'sk_test_demo_key';
const RUN_ID = __ENV.RUN_ID || `${Date.now()}`;
// when going through the ingress by ip we need to send the host name
const HOST = __ENV.HOST_HEADER;

const duplicateCharges = new Counter('duplicate_charges');
const paymentsMade = new Counter('payments_made');
const unresolved = new Counter('unresolved_payments');

// 409 means the same key is still being processed, that's expected here
http.setResponseCallback(http.expectedStatuses(200, 409));

export const options = {
  vus: Number(__ENV.VUS || 5),
  duration: __ENV.DURATION || '60s',
  thresholds: {
    duplicate_charges: ['count==0'],
    unresolved_payments: ['count==0'],
  },
};

function headers(key) {
  const h = { 'Content-Type': 'application/json', Authorization: `Bearer ${API_KEY}`, 'Idempotency-Key': key };
  if (HOST) h.Host = HOST;
  return h;
}

function send(key, body) {
  return http.post(`${BASE_URL}/v1/payment_intents`, body, { headers: headers(key), timeout: '10s' });
}

// keep retrying the same key until we get a final answer, like a real client would
// 409 = same key still running, 5xx / 0 = pod went away during rollout
function sendUntilDone(key, body) {
  for (let i = 0; i < 15; i++) {
    const res = send(key, body);
    if (res.status === 200) {
      return res.json('id');
    }
    sleep(0.3 * (i + 1));
  }
  return null;
}

export default function () {
  const key = `zdc-${RUN_ID}-${__VU}-${__ITER}`;
  const body = JSON.stringify({
    amount: 1000 + Math.floor(Math.random() * 50000),
    currency: 'inr',
    description: 'zero double charge test',
    card: { number: '4242424242424242', exp_month: 12, exp_year: 2030, cvc: '123' },
    confirm: true,
  });

  // two at the same time with the same key
  const params = { headers: headers(key), timeout: '10s' };
  const first = http.batch([
    ['POST', `${BASE_URL}/v1/payment_intents`, body, params],
    ['POST', `${BASE_URL}/v1/payment_intents`, body, params],
  ]);

  const ids = new Set();
  for (const r of first) {
    if (r.status === 200) ids.add(r.json('id'));
  }
  // then two normal retries
  for (let i = 0; i < 2; i++) {
    const id = sendUntilDone(key, body);
    if (id) ids.add(id);
  }

  if (ids.size === 0) {
    unresolved.add(1);
  } else {
    paymentsMade.add(1);
  }
  if (ids.size > 1) {
    duplicateCharges.add(ids.size - 1);
    console.error(`double charge for key ${key}: ${[...ids].join(',')}`);
  }
  check(ids, { 'one payment per idempotency key': (s) => s.size === 1 });
  sleep(0.2);
}
