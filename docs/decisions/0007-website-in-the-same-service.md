# 0007: Serve the website from the same Spring Boot service

**Status:** Accepted

## Context
Kosh needs a landing page, a merchant dashboard, a developer portal and the TutorHub demo.
They could run as a separate frontend service, or be served by the API itself.

## Decision
- The website is a React + TypeScript app in `/web`, built with Vite.
- `npm run build` writes into `src/main/resources/static`, so the Spring Boot jar serves it.
  The Dockerfile does this in a Node build stage, so the deployed image always has a fresh build.
- Paths that aren't files (like `/dashboard/ledger`) fall back to `index.html` for the browser router.
  `/v1/**` and `/actuator/**` are never rewritten, so an unknown API path is still a real 401/404.
- In development, `npm run dev` runs the site on :5173 and proxies `/v1` to the API on :8080.

## Why
- **One deployable, same origin.** No CORS configuration, one service instead of two,
  one thing to deploy, monitor and roll back.
- The API stays independent: the website uses only the public `/v1` endpoints, the same ones
  a marketplace's backend would call. The dashboard is a client of the API, not a special case.

## Trade-offs
- **Token storage.** The dashboard keeps its JWT in `localStorage`. That is readable by any script
  on the page, so an XSS bug would expose it. Acceptable for a demo with 1-hour tokens and no
  third-party scripts (fonts are self-hosted). A production dashboard would use an `HttpOnly`,
  `SameSite=Strict` session cookie instead.
- Frontend and backend deploy together. Fine at this size; split them if the teams split.
