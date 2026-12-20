# 0013: API keys and rate limits

**Status:** Accepted

## API keys
- Format `sk_test_` + 32 random characters. Only a SHA-256 hash is stored; the key is shown once.
- Accepted as `Authorization: Bearer sk_test_…` or `X-Api-Key`. A dedicated filter handles them;
  the JWT resolver ignores tokens starting `sk_`, so the two never collide.
- A key acts as its merchant with the MERCHANT role, and **cannot create or revoke keys**. A leaked
  key can't mint more keys or lock the owner out.
- `last_used_at` is updated at most once a minute, so authentication isn't a write on every request.

## Rate limits
- Token bucket per merchant for the API (default 300/min), per IP for sign-up, login and password
  reset (default 20/min, which slows down password guessing).
- With Redis, buckets live in Redis and every instance shares them. The read-refill-take step is one
  Lua script (atomic) and uses Redis's clock (`TIME`), so instances with drifting clocks agree.
- Without Redis, buckets are in memory: correct for one instance, which is the free deployment.
- **If Redis is down, requests are allowed.** Briefly losing rate limiting is better than refusing
  every payment. A production system would alert on it.
- Responses carry `RateLimit-Limit` and `RateLimit-Remaining`; a 429 carries `Retry-After`.
