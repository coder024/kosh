# 0006: Stateless JWT auth with roles; API keys later

**Status:** Accepted for Week 1

## Decision
- Login returns an HS256-signed JWT (1 hour) carrying `sub` (user id), `role` and `merchant_id`.
- Spring Security's OAuth2 resource server verifies it; no session state on the server.
- Roles: `MERCHANT` (own merchant's data only), `OPS` and `ADMIN` (Kosh staff, `/v1/ops/**`).
- **Tenant isolation:** every query takes `merchant_id` from the verified token, never from the
  request. Another merchant's seller or payment returns `404`, not `403`, so ids cannot be probed.
- Passwords: BCrypt. Unknown emails still run a BCrypt check, so login timing does not reveal
  which emails exist. Password-reset requests always return `202` for the same reason; reset
  tokens are random, single-use, expire in 15 minutes and are stored only as SHA-256 hashes.

## Later
- **Week 3:** API keys (`sk_test_...`) for server-to-server calls from the developer portal; JWTs
  stay for dashboard users.
- Asymmetric signing (RS256) once more than one service needs to verify tokens.
