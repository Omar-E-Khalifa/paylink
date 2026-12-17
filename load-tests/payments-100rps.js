import http from 'k6/http';
import { check } from 'k6';
import exec from 'k6/execution';

const BASE_URL = __ENV.BASE_URL || 'http://host.docker.internal:8080';
const ELECTROCO_ADMIN_URL = __ENV.ELECTROCO_ADMIN_URL || 'http://host.docker.internal:9001';
const SERVICE_ID = '11000000-0000-0000-0000-000000000001'; // ElectroCo ELECTRICITY (V2_7)
const POOL_SIZE = 1500; // 6000 reqs / 1500 = 4 reqs/customer (< 5 velocity limit)
const TOTAL_BILLS = 6000;
const BATCH_SIZE = 50;

export const options = {
  setupTimeout: '300s',
  scenarios: {
    payments_100_rps: {
      executor: 'constant-arrival-rate',
      rate: 100,
      timeUnit: '1s',
      duration: '60s',
      preAllocatedVUs: 120,
      maxVUs: 300,
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<2000'],
  },
};

export function setup() {
  const runId = Date.now();
  const phoneBase = (runId % 80000000) + 10000000;
  const tokens = [];
  const jsonHeaders = { 'Content-Type': 'application/json' };

  for (let start = 0; start < POOL_SIZE; start += BATCH_SIZE) {
    const end = Math.min(start + BATCH_SIZE, POOL_SIZE);
    const regReqs = [];
    const loginReqs = [];

    for (let i = start; i < end; i++) {
      const email = `load-${runId}-${i}@example.com`;
      const phone = `+2010${String((phoneBase + i) % 89999999 + 10000000).slice(0, 8)}`;
      regReqs.push([
        'POST',
        `${BASE_URL}/api/auth/register`,
        JSON.stringify({
          fullName: `Load User ${i}`,
          email,
          phone,
          password: 'password123',
        }),
        { headers: jsonHeaders },
      ]);
      loginReqs.push([
        'POST',
        `${BASE_URL}/api/auth/login`,
        JSON.stringify({ email, password: 'password123' }),
        { headers: jsonHeaders },
      ]);
    }

    http.batch(regReqs);
    const loginResps = http.batch(loginReqs);

    const topupReqs = [];
    for (let j = 0; j < loginResps.length; j++) {
      const body = loginResps[j].json();
      if (body && body.accessToken) {
        const token = body.accessToken;
        tokens.push(token);
        topupReqs.push([
          'POST',
          `${BASE_URL}/api/wallets/me/top-ups`,
          JSON.stringify({ reference: `seed-${runId}-${start + j}`, amount: 500.00 }),
          { headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` } },
        ]);
      }
    }
    if (topupReqs.length > 0) {
      http.batch(topupReqs);
    }
  }

  // Seed unique bills on ElectroCo mock so every payment hits a valid unpaid meter.
  for (let start = 0; start < TOTAL_BILLS; start += BATCH_SIZE) {
    const end = Math.min(start + BATCH_SIZE, TOTAL_BILLS);
    const billReqs = [];
    for (let i = start; i < end; i++) {
      billReqs.push([
        'POST',
        `${ELECTROCO_ADMIN_URL}/admin/bills`,
        JSON.stringify({ meterNumber: String(20000000 + i), amountDue: '10.00' }),
        { headers: jsonHeaders },
      ]);
    }
    http.batch(billReqs);
  }

  if (tokens.length === 0) {
    throw new Error('Setup failed: no user tokens seeded');
  }

  return { tokens, runId };
}

export default function (data) {
  const iter = exec.scenario.iterationInTest;
  const token = data.tokens[iter % data.tokens.length];
  const meter = String(20000000 + iter);

  const res = http.post(
    `${BASE_URL}/api/payments`,
    JSON.stringify({
      serviceId: SERVICE_ID,
      fields: { meterNumber: meter },
      amount: 10.00,
    }),
    {
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${token}`,
        'Idempotency-Key': `load-${data.runId}-${iter}`,
      },
    }
  );

  check(res, {
    'payment succeeded (2xx)': (r) => r.status >= 200 && r.status < 300,
    'status is COMPLETED': (r) => {
      try {
        return r.json('status') === 'COMPLETED';
      } catch (_) {
        return false;
      }
    },
  });
}
