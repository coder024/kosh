# 0014: Feature flags with deterministic percentage rollouts

**Status:** Accepted

## Decision
- Flags live in Postgres: on/off, a rollout percentage, and an allow-list of merchant ids.
- A merchant is in a rollout when `sha256(flag + ":" + merchantId) mod 100 < percentage`. The same
  merchant always gets the same answer, and raising 10% to 20% keeps the first 10% in, which is what
  makes a canary meaningful.
- Each instance caches a flag for 5 seconds, so a change takes effect everywhere within 5 seconds.
- Every change is recorded (`flag_changes`), and every app start is recorded (`deployments`).
  `GET /v1/ops/changes` merges them into one timeline, which Munim's on-call copilot uses to ask
  "what changed right before errors started?"
- Flags gate real features: `fx_settlement`, `seller_advances`, `manual_payouts`. A gated call returns
  `403 FEATURE_NOT_ENABLED`.
