# Kosh

**Payments, payouts and seller advances for marketplaces, built on a double-entry ledger.**

[![CI](https://github.com/coder024/kosh/actions/workflows/ci.yml/badge.svg)](https://github.com/coder024/kosh/actions/workflows/ci.yml)
![Java 21](https://img.shields.io/badge/Java-21-blue) ![Spring Boot 4.2](https://img.shields.io/badge/Spring%20Boot-4.2-green) ![Postgres 14+](https://img.shields.io/badge/Postgres-14%2B-blue)

A marketplace (a tutoring platform, a home-services app) collects money from customers, keeps a
commission and owes the rest to its sellers. Kosh is the backend for that money: it splits each
payment, handles refunds, pays sellers on a schedule, lends them working capital, settles foreign
currency and reconciles everything against the bank. Every movement is written to a double-entry
ledger that Postgres itself refuses to unbalance.

Kosh (कोष) means treasury. Its AI operations desk, **[Munim](https://github.com/coder024/munim)**, is a separate service.

![Merchant dashboard with the Munim assistant open](docs/screenshots/assistant.png)

**Contents:** [Features](#features) · [Quick start](#quick-start) · [Using the API](#using-the-api) ·
[The dashboard](#the-dashboard) · [Configuration](#configuration) · [Running in production](#running-in-production) ·
[Operations](#operations) · [Development](#development) · [Architecture](#architecture)

---

## Features

| Area | What you get |
|---|---|
| **Payments** | Each payment is split into the seller's share and your commission. Idempotency keys make retries safe: a retried request returns the original payment, never a second charge |
| **Refunds** | Full or partial. The seller's share and your commission are reversed in proportion, and any series of partial refunds adds back to the exact original split |
| **Payouts** | Daily, weekly or on demand. Money is *in transit* once sent and leaves the bank when confirmed; a bounced payout returns to the seller's balance |
| **Seller advances** | Limit of 2x average monthly earnings, flat 3% fee, repaid automatically from 20% of each payout. Funded only from your own revenue, never from money owed to sellers |
| **Multi-currency** | A customer pays in USD and the seller is owed INR at the day's rate. Both currencies balance |
| **Reconciliation** | Nightly and on demand, every payment, refund, payout and advance is matched to the bank statement by reference |
| **Events** | Every change becomes an event in the same database transaction, delivered to Kafka and readable from `/v1/events` |
| **Platform** | Server API keys, rate limits, feature flags with percentage rollouts, a deploy and flag-change timeline, Prometheus metrics and a Grafana dashboard |
| **Dashboard** | Merchant dashboard, developer portal with an API console, staff console, and the **Ask Munim** assistant |

How each movement is booked:

| Movement | Debit | Credit |
|---|---|---|
| Payment ₹1,000, 15% commission | Customer funds 1,000 | Seller payable 850, Platform revenue 150 |
| Refund (proportional) | Seller payable, Platform revenue | Customer funds |
| Payout sent | Seller payable (gross) | Payouts in transit (net), Seller advance (repayment) |
| Payout confirmed / bounced | Payouts in transit | Customer funds / Seller payable |
| Advance disbursed | Seller advance (amount + fee) | Customer funds (amount), Advance fee revenue (fee) |
| USD paid, INR settled | USD: Customer funds; INR: FX clearing | USD: FX clearing; INR: Seller payable, Platform revenue |

---

## Quick start

**You need:** Docker, or Java 21 + Node 20 + Postgres 14 or later.

### With Docker (everything)

```bash
git clone https://github.com/coder024/kosh.git && cd kosh
docker compose up --build
```

| Service | URL |
|---|---|
| Kosh (website and API) | http://localhost:8080 |
| Grafana (dashboard "Kosh") | http://localhost:3000 |
| Prometheus | http://localhost:9090 |
| Kafka, from your machine | `localhost:29092`, topic `kosh.events` |

Open http://localhost:8080, click **Create account** and you're in your dashboard. To get the staff
console too, set `KOSH_ADMIN_EMAIL` and `KOSH_ADMIN_PASSWORD` before `docker compose up` and sign in with them.

### Without Docker (Postgres only)

```bash
createuser -P kosh            # password: kosh
createdb -O kosh kosh
cd web && npm ci && npm run build && cd ..   # builds the website into the app
./mvnw spring-boot:run
```

Kafka and Redis are optional. Without them, events are served from `/v1/events` and rate limits use
in-memory buckets.

### Try it end to end

`./scripts/demo.sh` signs up a marketplace, adds sellers, takes payments (including a retried one)
and prints the balances. Or use the **Test storefront** in the dashboard: book a class and watch the
API calls, journal entry and balances as they happen.

---

## Using the API

Base URL: your Kosh host. Every endpoint is under `/v1`.

### Authenticate

Use a **server API key** from your backend. Create one in the dashboard under **Developers**. It is
shown once; keep it in your secret store.

```bash
export KOSH=https://kosh.example.com
export KOSH_KEY=sk_test_...
curl -s $KOSH/v1/me -H "Authorization: Bearer $KOSH_KEY"
```

The dashboard signs in with email and password and gets a short-lived JWT
(`POST /v1/auth/login`, 60 minutes). API keys can do everything a merchant can, except create or
revoke API keys.

### Money

Amounts are **integers in minor units**: `100000` is ₹1,000.00, `1999` is $19.99. Currencies are
`INR` and `USD`. One payment can be at most ₹10,00,000 (`kosh.max-payment-amount`).

### Take a payment

```bash
SELLER=$(curl -s $KOSH/v1/sellers -H "Authorization: Bearer $KOSH_KEY" -H 'Content-Type: application/json' \
  -d '{"name":"Asha Verma","email":"asha@example.com","externalRef":"tutor-118"}' | jq -r .id)

curl -s $KOSH/v1/payments -H "Authorization: Bearer $KOSH_KEY" -H 'Content-Type: application/json' \
  -H "Idempotency-Key: booking-5001" \
  -d "{\"sellerId\":\"$SELLER\",\"amount\":100000,\"currency\":\"INR\",\"description\":\"Maths class\"}"
```

```json
{ "id": "fd20…", "amount": 100000, "sellerAmount": 85000, "commissionAmount": 15000, "status": "SUCCEEDED", … }
```

### Retries and idempotency

`POST /v1/payments` and `POST /v1/payments/{id}/refunds` **require** an `Idempotency-Key` header.
Use an id from your own system (a booking id, an order id).

| You send | Kosh returns |
|---|---|
| A new key | Creates the payment. `Idempotent-Replayed: false` |
| The same key and the same body again | The original payment, nothing charged. `Idempotent-Replayed: true` |
| The same key with a different body | `422 IDEMPOTENCY_KEY_REUSED` |
| The same key while the first request is still running | `409 REQUEST_IN_PROGRESS`. Retry after a moment |

So when a request times out, retry it with the same key. Never generate a new key for a retry.

### Errors

Errors are [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) `application/problem+json` with a stable `code`:

```json
{ "status": 422, "code": "IDEMPOTENCY_KEY_REUSED", "detail": "This Idempotency-Key was already used with a different request body" }
```

Branch on `code`, not on `detail`. `400 VALIDATION_FAILED` includes a `fields` object naming each bad field.

### Rate limits

Each merchant gets 300 requests a minute (per key or dashboard user), and sign-up/sign-in allow 20 a
minute per IP address. Every response carries `RateLimit-Limit` and `RateLimit-Remaining`. Over the
limit you get `429` with `Retry-After` in seconds: wait that long, then retry.

### Lists

List endpoints take `page` (from 0) and `size` (default 50) and return:

```json
{ "items": [ … ], "page": 0, "size": 50, "totalItems": 212, "totalPages": 5 }
```

### Events

Every change produces an event: `payment.succeeded`, `refund.created`, `payout.created`,
`payout.paid`, `payout.failed`, `advance.applied`, `advance.approved`, `advance.rejected`,
`advance.disbursed`, `advance.repaid`, `reconciliation.completed`.

Poll the feed and keep the last `nextAfter` you processed:

```bash
curl -s "$KOSH/v1/events?after=0&limit=100" -H "Authorization: Bearer $KOSH_KEY"
# { "items": [ { "sequence": 1, "type": "payment.succeeded", "event": { "id": "…", … } } ], "nextAfter": 1 }
```

Events are delivered at least once: deduplicate on `event.id`. With Kafka enabled, the same
events are published to the `kosh.events` topic, keyed by merchant.

### Endpoints

| Method | Path | What it does |
|---|---|---|
| POST | `/v1/auth/signup`, `/v1/auth/login` | Create a marketplace; sign in (dashboard) |
| POST | `/v1/auth/password-reset/request`, `/confirm` | Reset a password |
| GET/POST/DELETE | `/v1/api-keys` | Server API keys (dashboard sign-in only) |
| GET | `/v1/me`, `/v1/features` | Who you are; which features are on for you |
| GET/POST | `/v1/sellers`, `/v1/sellers/{id}` | Sellers and their balances |
| GET/POST | `/v1/payments`, `/v1/payments/{id}` | Payments. `Idempotency-Key` required; optional `settlementCurrency` |
| GET/POST | `/v1/payments/{id}/refunds`, `/v1/refunds` | Full or partial refunds. `Idempotency-Key` required |
| GET/POST | `/v1/payouts`, `/v1/payouts/run` | List payouts; pay one seller; pay everyone due now |
| GET/PUT | `/v1/payout-schedule` | `DAILY`, `WEEKLY` or `MANUAL`, with a minimum amount |
| GET | `/v1/sellers/{id}/advance-eligibility` | A seller's advance limit and how it was worked out |
| GET/POST | `/v1/advances`, `/{id}/approve`, `/{id}/reject`, `/{id}/disburse` | Advance lifecycle |
| GET/POST | `/v1/reconciliations`, `/v1/reconciliations/upload` | Reconcile with the bank feed or a CSV statement |
| GET | `/v1/bank/statement`, `/v1/bank/statement.csv` | The (simulated) bank statement |
| GET | `/v1/events` | Event feed |
| GET | `/v1/accounts`, `/v1/accounts/{id}/postings`, `/v1/ledger/trial-balance` | The ledger |
| GET | `/v1/fx-rates` | Current exchange rates |
| POST | `/v1/assistant/messages` | Ask the dashboard assistant a question (read-only) |
| | `/v1/ops/**` | Staff only: feature flags, change timeline, FX rates, outbox, platform trial balance |

The **Developers** page in the dashboard has a console that runs any of these with your session.

---

## The dashboard

Sign in at `/signin`. Merchants land on their dashboard: overview, payments (with refunds), sellers,
payouts, advances, ledger, reconciliation, events and developers. Staff (`OPS`, `ADMIN`) land on the
staff console at `/ops`.

### Ask Munim

The **Ask Munim** button opens an assistant on the right of every dashboard page.

- **Quick questions are answered in place, from your own books:** "How much money is at the bank?",
  "How many payments this week?", "How much do we owe Asha?", "When is the next payout?",
  "Any advance applications?", "Do the books match the bank?", "How do I refund a payment?".
  Answers come straight from the ledger, with no AI model, so they always match the dashboard.
- **Investigations go to Munim.** "A parent says she was charged twice", "This payout bounced",
  "Check this seller's bank statement", "We're seeing 500 errors" get a button that opens the right
  Munim desk (support, credit or on-call) with the question already filled in.
- The assistant is read-only. It can't refund, pay or change anything, and it only sees your marketplace.

To enable the handoff, run Munim and set `KOSH_MUNIM_URL` to its address (for example
`https://munim.example.com`). Without it, the assistant still answers quick questions and says that
Munim isn't connected. Why it works this way: [decision 0015](docs/decisions/0015-dashboard-assistant.md).

---

## Configuration

All settings are environment variables.

| Variable | Default | What it does |
|---|---|---|
| `KOSH_ENV` | `development` | Set to `production` to refuse to start with unsafe settings ([below](#running-in-production)) |
| `PORT` | `8080` | HTTP port |
| `KOSH_DB_URL` | `jdbc:postgresql://localhost:5432/kosh` | JDBC URL. Add `?sslmode=require` for managed databases |
| `KOSH_DB_USER`, `KOSH_DB_PASSWORD` | `kosh`, `kosh` | Database credentials |
| `KOSH_DB_POOL_SIZE` | `20` | Connections per instance. Keep instances × pool below the database's limit |
| `KOSH_JWT_SECRET` | development value | Signs dashboard sessions. **At least 32 random bytes in production** |
| `KOSH_ADMIN_EMAIL`, `KOSH_ADMIN_PASSWORD` | unset | Creates the first staff (`ADMIN`) user at startup if it doesn't exist |
| `KOSH_MUNIM_URL` | unset | Munim's address, for the assistant's handoff links |
| `KOSH_REDIS_ENABLED`, `KOSH_REDIS_URL` | `false`, `redis://localhost:6379` | Share rate-limit buckets across instances |
| `KOSH_RATE_LIMIT_API_PER_MINUTE` | `300` | Requests per minute per merchant |
| `KOSH_RATE_LIMIT_AUTH_PER_MINUTE` | `20` | Sign-up and sign-in attempts per minute per IP |
| `KOSH_KAFKA_ENABLED`, `KOSH_KAFKA_BOOTSTRAP` | `false`, `localhost:9092` | Publish events to Kafka (`acks=all`, idempotent producer) |
| `KOSH_JOBS_ENABLED` | `true` | Payout schedules, bank settlement, nightly reconciliation, outbox relay |
| `KOSH_BANK_SETTLE_DELAY` | `5` | Seconds before the simulated bank confirms a payout |
| `KOSH_METRICS_PUBLIC` | `false` | Serve `/actuator/prometheus` without sign-in. Only on a private network |
| `KOSH_LOG_FORMAT` | plain text | `ecs` for JSON logs, one event per line |
| `KOSH_LOG_RESET_TOKEN` | `false` | Local development only: print password-reset tokens to the log |

---

## Running in production

### Before you go live

Kosh moves money through a **simulated bank**: payouts settle by themselves and the bank statement
is generated from Kosh's own records. To handle real money, replace `io.kosh.bank.SimulatedBank` with
your payment provider's payout API and statement feed, and add a real payment-collection step in
front of `POST /v1/payments`. Password-reset emails also need an email sender; until then, resets
only work with `KOSH_LOG_RESET_TOKEN=true` on a machine where only you can read the logs.

### Checklist

1. **Set `KOSH_ENV=production`.** Kosh then refuses to start if the JWT secret is the default or
   shorter than 32 bytes, the database password is the default, reset tokens would be logged, or
   metrics are public.
2. **Generate a JWT secret:** `openssl rand -base64 48`. Store it, the database password and the
   admin password in your platform's secret manager, never in the repo. Changing the JWT secret signs
   everyone out.
3. **Use managed Postgres 14 or later** with automated backups and point-in-time recovery. Flyway runs
   the migrations at startup, so give it a direct connection (not a transaction-mode pooler).
   The ledger tables are append-only by trigger; don't "fix" balances with manual SQL, post a correcting entry.
4. **Serve over HTTPS** behind a load balancer or reverse proxy that sets `X-Forwarded-*` headers.
   Kosh trusts them for client IPs (rate limits) and redirects.
5. **Running more than one instance?** Turn on Redis so rate limits are shared. Background jobs are
   safe on every instance: they claim work with `FOR UPDATE SKIP LOCKED`.
6. **Keep metrics private.** Scrape `/actuator/prometheus` with a staff token or from a private network.
   `/actuator/health` is public for load-balancer checks.
7. **Create the first staff user** with `KOSH_ADMIN_EMAIL` and a strong `KOSH_ADMIN_PASSWORD`, sign
   in once, then remove both variables.
8. **Optional:** Kafka for event consumers, `KOSH_MUNIM_URL` for the assistant handoff.

### Deploy with Docker

```bash
docker build -t kosh .
docker run -p 8080:8080 \
  -e KOSH_ENV=production \
  -e KOSH_DB_URL='jdbc:postgresql://db.example.com:5432/kosh?sslmode=require' \
  -e KOSH_DB_USER=kosh -e KOSH_DB_PASSWORD="$DB_PASSWORD" \
  -e KOSH_JWT_SECRET="$JWT_SECRET" \
  -e KOSH_LOG_FORMAT=ecs \
  kosh
```

The image is a three-stage build (website, Java build, slim JRE) and runs as a non-root user.

### Deploy on Render

`render.yaml` describes the service with `KOSH_ENV=production` and a generated JWT secret. Create a
Postgres database (Render, Neon or any provider), then **New → Blueprint** in Render and paste the
database settings. Step by step, including converting a Postgres URL to JDBC: [`docs/deploy.md`](docs/deploy.md).

---

## Operations

### Health and metrics

| Endpoint | Use |
|---|---|
| `/actuator/health` | Liveness and readiness. Includes the database, and Redis when enabled |
| `/actuator/prometheus` | Request rates and latency percentiles, payments, refunds, payouts, outbox backlog |

`docker/grafana` has a ready dashboard (`kosh.json`) and `docker/prometheus` a scrape config.

Alert on: 5xx rate, p95 latency on `POST /v1/payments`, outbox backlog growing (events not reaching
Kafka), failed payouts, and a reconciliation run that isn't `CLEAN`.

### Runbook

| You see | Check | Do |
|---|---|---|
| Outbox backlog growing | Staff console → Outbox shows the last error | Fix Kafka connectivity. Nothing is lost: events wait in Postgres and are sent in order when it recovers |
| Many `429` responses | `RateLimit-Remaining` on responses; which merchant | Raise `KOSH_RATE_LIMIT_API_PER_MINUTE`, or ask the merchant to back off using `Retry-After` |
| Payouts failing | Payouts page shows the bank's reason | The money is back on the seller's balance. Update their bank details; the next run pays them |
| Reconciliation not clean | Reconciliation page lists each line and why | Missing in bank: wait for settlement or chase the bank. Amount mismatch: investigate before the next payout run |
| A feature misbehaving after a release | Staff console → Changes shows deploys and flag changes in one timeline | Turn the flag off in the staff console; it takes effect immediately |
| Ledger looks wrong | `/v1/ops/trial-balance` must show debits = credits | It always will: Postgres rejects unbalanced entries. Look for a business-logic error and post a correcting entry |

Munim's on-call desk reads Kosh's JSON logs (`KOSH_LOG_FORMAT=ecs`) and lines errors up against the
same change timeline.

---

## Development

```bash
./mvnw test       # unit tests, no database
./mvnw verify     # + integration tests on real Postgres (Testcontainers), embedded Kafka and Redis
```

No Docker? Point the tests at a local database: `KOSH_TEST_DB_URL=jdbc:postgresql://localhost:5432/kosh_test ./mvnw verify`.
The Redis test needs Redis on `localhost:6379` and skips itself otherwise.

**Website:** keep Kosh running, then `cd web && npm run dev` and open http://localhost:5173 (it proxies `/v1` to :8080).

What the important tests prove:

| Test | Proves |
|---|---|
| `PaymentConcurrencyIT` | 50 simultaneous payments to one seller give exact balances; 20 simultaneous retries with one key create one payment |
| `RefundIT` | Proportional reversal; 333 + 333 + 334 partial refunds add back exactly; refunds after payout are refused |
| `PayoutIT` | In transit → paid; bounced payouts restore the balance; running payouts twice never pays twice |
| `AdvanceIT` | Eligibility rule, lifecycle, repayment from payouts, funded only from platform money |
| `ReconciliationIT` | Clean books reconcile; a tampered feed shows each kind of discrepancy |
| `OutboxIT`, `KafkaOutboxIT` | Events commit with their change; a broker outage loses nothing |
| `ApiKeyIT`, `RateLimitIT`, `RedisRateLimiterIT` | Keys can't mint keys; revoked keys fail; `429` with `Retry-After` |
| `AssistantIT` | Assistant answers match the ledger, never cross merchants, and hand off with the question |
| `LedgerInvariantIT` | Raw SQL can't insert an unbalanced entry or edit a posting |

**Load test:** [`loadtest/payments.js`](loadtest/payments.js) (k6) ramps one marketplace to 150
payments a second while retrying 10% of requests. On a 2-vCPU machine: p95 20.6 ms, 0 errors, every
retry replayed, books balanced. Details: [`docs/loadtest-results.md`](docs/loadtest-results.md).

**Database changes** go in a new `src/main/resources/db/migration/V<n>__name.sql`. Never edit a
migration that has run anywhere.

---

## Architecture

```mermaid
flowchart LR
    Client["Marketplace backend<br/>(API key)"] --> API
    Browser["Dashboard"] --> API
    Browser -. "Ask Munim handoff" .-> Munim
    Munim["Munim<br/>(AI ops desk)"] --> API

    subgraph Kosh["Kosh (Spring Boot)"]
        API["REST API /v1<br/>auth, rate limits, flags"]
        API --> Services["Payments, refunds, payouts,<br/>advances, reconciliation, assistant"]
        Services --> Ledger["LedgerService<br/>(the only code that moves money)"]
        Services --> Outbox["Outbox table<br/>(same transaction)"]
        Jobs["Jobs: payout schedules,<br/>bank settlement, nightly recon,<br/>outbox relay"]
    end

    Ledger --> DB[(Postgres)]
    Outbox --> DB
    Jobs --> DB
    Jobs -->|"acks=all"| Kafka[(Kafka, optional)]
    API --> Redis[(Redis, optional)]
    Prom[Prometheus + Grafana] -->|scrape| API
```

```
src/main/java/io/kosh
├── auth/  apikey/  ratelimit/   who you are and how often you may call
├── payment/                     payments, refunds, split and refund maths
├── payout/  advance/            paying sellers, lending to sellers
├── ledger/                      accounts, journal entries, postings, LedgerService
├── reconciliation/  bank/       matching against the bank (simulated)
├── events/                      outbox, relay, Kafka publisher, event feed
├── assistant/                   the dashboard's Ask Munim answers
├── fx/  flags/  metrics/        exchange rates, feature flags and deploys, metrics
├── idempotency/  seller/  merchant/  ops/  common/  jobs/
src/main/resources/db/migration  Flyway SQL
web/                             the website (React, TypeScript, Vite, Tailwind)
loadtest/  docker/  docs/        k6 script, Prometheus and Grafana config, decisions and guides
```

Each significant choice has a short decision record in [`docs/decisions`](docs/decisions): the
double-entry ledger, idempotency keys, integer money, lock ordering, database-enforced invariants,
the transactional outbox, refund maths, payouts, advances, reconciliation, API keys and rate limits,
feature flags, and the dashboard assistant.

**Stack:** Java 21, Spring Boot 4.2, Spring Security, Spring Data JPA, Postgres, Flyway, Kafka, Redis,
Micrometer/Prometheus · React 19, TypeScript, Vite, Tailwind CSS · JUnit 5, Testcontainers, k6, GitHub Actions, Docker.
