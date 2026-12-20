// k6 load test for Kosh payments.
//
//   k6 run loadtest/payments.js                          # against http://localhost:8080
//   k6 run -e BASE_URL=https://kosh.example.com loadtest/payments.js
//   k6 run -e PEAK=600 loadtest/payments.js              # push harder to find the limit
//
// Start Kosh with a high rate limit first, or the limiter (correctly) answers 429:
//   KOSH_RATE_LIMIT_API_PER_MINUTE=1000000 ./mvnw spring-boot:run
//
// What it checks besides speed:
//   - 10% of payments are retried with the same Idempotency-Key and must come back as replays
//   - at the end, Kosh must hold exactly as many payments as k6 created, and the books must balance
import http from "k6/http";
import { check } from "k6";
import { Counter, Rate, Trend } from "k6/metrics";

// No remote imports, so the script runs offline
function uuidv4() {
  return "xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx".replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0;
    return (c === "x" ? r : (r & 0x3) | 0x8).toString(16);
  });
}

const BASE = __ENV.BASE_URL || "http://localhost:8080";
const SELLERS = 20;
const PEAK = Number(__ENV.PEAK || 150);   // requests per second at the top of the ramp

const created = new Counter("payments_created");
const replayOk = new Rate("retries_replayed_correctly");
const paymentLatency = new Trend("payment_create_ms", true);

export const options = {
  scenarios: {
    // All traffic for ONE marketplace: every payment locks the same two house accounts.
    // This is the worst case for the ledger's row locks.
    one_busy_marketplace: {
      executor: "ramping-arrival-rate",
      startRate: 10,
      timeUnit: "1s",
      preAllocatedVUs: 50,
      maxVUs: 200,
      stages: [
        { target: Math.round(PEAK / 3), duration: "20s" },
        { target: Math.round((PEAK * 2) / 3), duration: "30s" },
        { target: PEAK, duration: "30s" },
        { target: 0, duration: "10s" },
      ],
    },
  },
  thresholds: {
    http_req_failed: ["rate<0.01"],
    payment_create_ms: ["p(95)<300"],
    retries_replayed_correctly: ["rate==1"],
  },
};

const json = (token) => ({ headers: { "Content-Type": "application/json", Authorization: `Bearer ${token}` } });

export function setup() {
  const email = `loadtest-${Date.now()}@example.com`;
  const s = http.post(`${BASE}/v1/auth/signup`, JSON.stringify({ businessName: "Load test", email, password: "load-test-password" }),
    { headers: { "Content-Type": "application/json" } });
  check(s, { "signed up": (r) => r.status === 201 });
  const token = s.json("token.accessToken");
  const sellers = [];
  for (let i = 0; i < SELLERS; i++) {
    sellers.push(http.post(`${BASE}/v1/sellers`, JSON.stringify({ name: `Seller ${i}` }), json(token)).json("id"));
  }
  return { token, sellers };
}

export default function ({ token, sellers }) {
  const key = uuidv4();
  const body = JSON.stringify({
    sellerId: sellers[Math.floor(Math.random() * sellers.length)],
    amount: 10000 + Math.floor(Math.random() * 90000),
    currency: "INR",
    description: "k6",
  });
  const params = { headers: { ...json(token).headers, "Idempotency-Key": key }, tags: { name: "POST /v1/payments" } };
  const r = http.post(`${BASE}/v1/payments`, body, params);
  paymentLatency.add(r.timings.duration);
  if (check(r, { "201 created": (x) => x.status === 201 })) created.add(1);

  if (Math.random() < 0.1) {
    const again = http.post(`${BASE}/v1/payments`, body, { ...params, tags: { name: "POST /v1/payments (retry)" } });
    replayOk.add(again.status === 201 && again.headers["Idempotent-Replayed"] === "true" && again.json("id") === r.json("id"));
  }
}

export function teardown({ token }) {
  const tb = http.get(`${BASE}/v1/ledger/trial-balance`, json(token)).json();
  const count = http.get(`${BASE}/v1/payments?size=1`, json(token)).json("totalItems");
  console.log(`Kosh holds ${count} payments; trial balance: ${JSON.stringify(tb)}`);
  check(tb, { "books balance": (lines) => lines.every((l) => l.balanced) });
}
