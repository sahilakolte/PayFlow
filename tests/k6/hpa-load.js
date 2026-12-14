import http from 'k6/http';
import { check } from 'k6';
import exec from 'k6/execution';

const baseUrl = (__ENV.BASE_URL || 'http://localhost:9080').replace(/\/$/, '');
const apiKey = __ENV.API_KEY;
const runId = __ENV.RUN_ID || Date.now().toString(36);
const peakRate = Number(__ENV.PEAK_RATE || 80);

if (!apiKey) throw new Error('API_KEY must contain the demo merchant API key');
if (!Number.isInteger(peakRate) || peakRate < 1 || peakRate > 90) {
  throw new Error('PEAK_RATE must be from 1 to 90 requests per second');
}

export const options = {
  scenarios: {
    create_intents: {
      executor: 'ramping-arrival-rate',
      startRate: Math.min(5, peakRate),
      timeUnit: '1s',
      preAllocatedVUs: 40,
      maxVUs: 180,
      stages: [
        { target: Math.ceil(peakRate / 2), duration: '45s' },
        { target: peakRate, duration: '45s' },
        { target: peakRate, duration: __ENV.HOLD || '60s' },
        { target: 0, duration: '30s' },
      ],
    },
  },
  thresholds: {
    checks: ['rate>0.98'],
    http_req_failed: ['rate<0.02'],
  },
};

const body = JSON.stringify({ amount: 4900, currency: 'inr', description: 'HPA demo', confirm: false });

export default function () {
  const headers = {
    Authorization: `Bearer ${apiKey}`,
    'Content-Type': 'application/json',
    'Idempotency-Key': `hpa-${runId}-${exec.scenario.iterationInTest}`,
  };
  if (__ENV.HOST_HEADER) headers.Host = __ENV.HOST_HEADER;

  const response = http.post(`${baseUrl}/v1/payment_intents`, body, { headers, timeout: '5s' });
  check(response, {
    'payment intent created without capture': (res) => res.status === 200 && res.json('status') === 'requires_confirmation',
  });
}
