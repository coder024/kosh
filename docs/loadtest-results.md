# Load test results

Script: [`loadtest/payments.js`](../loadtest/payments.js) (k6). Every run also checks correctness, not
just speed: 10% of payments are retried with the same Idempotency-Key and must come back as replays,
and at the end the books must balance.

## Setup

| | |
|---|---|
| Machine | 2 vCPU Linux VM, shared by Kosh, Postgres 16 and k6 itself |
| Kosh | Java 21, Spring Boot 4.2, Hikari pool of 20, Redis rate limiter on (limit raised for the test) |
| Traffic | **One marketplace, 20 sellers.** Every payment locks that marketplace's two house accounts (money at the bank, commission revenue): the worst case for the ledger's row locks |

Your numbers will differ on other hardware. Run it yourself: `k6 run loadtest/payments.js`.

## Run 1: ramp to 150 payments/second (90 s)

| Metric | Result |
|---|---|
| Payments created | 7,349 |
| Failed requests | **0** of 8,086 |
| Payment latency | median 7.3 ms, p90 13.2 ms, **p95 20.6 ms**, max 540 ms |
| Retries correctly replayed | **714 of 714** (no double charges) |
| Payments Kosh holds afterwards | 7,349, exactly what k6 created |
| Trial balance afterwards | balanced |

All thresholds passed (`p95 < 300 ms`, `errors < 1%`, `every retry replayed`).

## Run 2: ramp to 600/second, to find the limit

| Metric | Result |
|---|---|
| Throughput reached | ~175 requests/s (≈160 payments/s), then flat |
| Latency at the top | p95 1.8 s |
| Failed requests | **0** of 15,874 |
| Retries correctly replayed | 100% |

## What the numbers say

- **Correctness held under overload.** Past saturation Kosh got slower, not wrong: no errors, no
  double charges, no unbalanced entries.
- **The ceiling is the hot accounts, by design.** Every payment for a marketplace takes a row lock on
  the same two house accounts (see [decision 0004](decisions/0004-row-locks-in-id-order.md)), so one
  marketplace's payments are effectively serialised at the ledger. Different marketplaces don't
  contend with each other.
- **If one marketplace needed more:** split each hot house account into N sub-accounts and post to
  one at random (balances are the sum), or stop keeping a running balance on house accounts and
  compute it from postings. Both trade simpler reads for more write throughput.
