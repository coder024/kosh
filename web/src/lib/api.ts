// Thin client for the Kosh REST API. Same origin in production; proxied by Vite in dev.

export type Problem = { status: number; code: string; detail: string; fields?: Record<string, string> };

export class ApiError extends Error {
  constructor(public problem: Problem) {
    super(problem.detail);
  }
}

export type RawResponse = { status: number; headers: Record<string, string>; body: unknown; ms: number };

export function newKey(prefix = "key"): string {
  return `${prefix}-${crypto.randomUUID()}`;
}

const TOKEN_KEY = "kosh.token";

export const tokenStore = {
  get: () => { try { return localStorage.getItem(TOKEN_KEY); } catch { return null; } },
  set: (t: string) => { try { localStorage.setItem(TOKEN_KEY, t); } catch { /* private mode */ } },
  clear: () => { try { localStorage.removeItem(TOKEN_KEY); } catch { /* ignore */ } },
};

/** Low-level call used by the developer console: never throws on HTTP errors. */
export async function rawCall(method: string, path: string, body?: unknown, headers: Record<string, string> = {}, rawBody?: string): Promise<RawResponse> {
  const started = performance.now();
  const token = tokenStore.get();
  const res = await fetch(path, {
    method,
    headers: {
      ...(body !== undefined ? { "Content-Type": "application/json" } : {}),
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...headers,
    },
    body: rawBody ?? (body !== undefined ? JSON.stringify(body) : undefined),
  });
  const text = await res.text();
  let parsed: unknown = null;
  try { parsed = text ? JSON.parse(text) : null; } catch { parsed = text; }
  const out: Record<string, string> = {};
  res.headers.forEach((v, k) => { out[k] = v; });
  return { status: res.status, headers: out, body: parsed, ms: Math.round(performance.now() - started) };
}

async function call<T>(method: string, path: string, body?: unknown, headers?: Record<string, string>): Promise<{ data: T; headers: Record<string, string> }> {
  const r = await rawCall(method, path, body, headers);
  if (r.status === 401 && tokenStore.get()) {
    tokenStore.clear();
    window.dispatchEvent(new Event("kosh:signed-out"));
  }
  if (r.status >= 400) {
    const p = (r.body ?? {}) as Partial<Problem>;
    throw new ApiError({ status: r.status, code: p.code ?? "HTTP_" + r.status, detail: p.detail ?? "Request failed", fields: p.fields });
  }
  return { data: r.body as T, headers: r.headers };
}

// ---- Types mirroring the API ----
export type Me = { userId: string | null; email: string | null; role: "MERCHANT" | "OPS" | "ADMIN"; merchant: { id: string; name: string; commissionBps: number } | null; authenticatedWith: string };
export type Seller = { id: string; name: string; email: string | null; externalRef: string | null; createdAt: string };
export type SellerDetail = { seller: Seller; balances: { currency: string; available: number; accountId: string }[] };
export type Payment = {
  id: string; sellerId: string; amount: number; currency: string; settlementCurrency: string; settledAmount: number;
  fxRateMicros: number | null; commissionAmount: number; sellerAmount: number; refundedAmount: number;
  status: "SUCCEEDED" | "PARTIALLY_REFUNDED" | "REFUNDED"; description: string | null; idempotencyKey: string | null;
  journalEntryId: string; createdAt: string;
};
export type Refund = { id: string; paymentId: string; amount: number; currency: string; settledAmount: number; sellerReversal: number; commissionReversal: number; reason: string | null; createdAt: string };
export type AccountType = "CUSTOMER_FUNDS" | "SELLER_PAYABLE" | "PLATFORM_REVENUE" | "PAYOUTS_IN_TRANSIT" | "SELLER_ADVANCE" | "ADVANCE_FEE_REVENUE" | "FX_CLEARING";
export type Account = { id: string; type: AccountType; sellerId: string | null; currency: string; normalSide: "DEBIT" | "CREDIT"; balance: number };
export type Payout = { id: string; sellerId: string; currency: string; grossAmount: number; advanceRepayment: number; netAmount: number; status: "PROCESSING" | "PAID" | "FAILED"; trigger: string; bankReference: string | null; failureReason: string | null; advanceId: string | null; createdAt: string; settledAt: string | null };
export type Schedule = { frequency: "DAILY" | "WEEKLY" | "MANUAL"; minimumAmount: number; nextRunAt: string | null; lastRunAt: string | null };
export type Advance = { id: string; sellerId: string; currency: string; amount: number; fee: number; repaymentRateBps: number; outstanding: number; eligibleLimit: number; declaredMonthlyRevenue: number | null; purpose: string | null; status: "APPLIED" | "APPROVED" | "REJECTED" | "DISBURSED" | "REPAID"; decisionNote: string | null; createdAt: string; disbursedAt: string | null; repaidAt: string | null };
export type Eligibility = { sellerId: string; currency: string; earnings90Days: number; averageMonthly: number; limit: number; feeBps: number; repaymentRateBps: number; reason: string | null };
export type Discrepancy = { kind: "AMOUNT_MISMATCH" | "MISSING_IN_BANK" | "UNEXPECTED_IN_BANK"; reference: string; recordType: string | null; expectedAmount: number | null; bankAmount: number | null; currency: string; note: string };
export type ReconRun = { id: string; source: string; from: string; to: string; matched: number; amountMismatches: number; missingInBank: number; unexpectedInBank: number; status: "CLEAN" | "DISCREPANCIES"; createdAt: string; discrepancies: Discrepancy[] };
export type EventItem = { sequence: number; type: string; delivered: boolean; event: { id: string; type: string; createdAt: string; aggregateId: string; data: Record<string, unknown> } };
export type ApiKey = { id: string; name: string; prefix: string; createdAt: string; lastUsedAt: string | null; revokedAt: string | null };
export type Flag = { key: string; description: string; enabled: boolean; rolloutPercent: number; allowMerchants: string[]; updatedAt: string; updatedBy: string | null };
export type Change = { at: string; kind: "DEPLOY" | "FLAG"; summary: string };
export type FxRate = { base: string; quote: string; rateMicros: number; updatedAt: string };
export type Posting = { id: number; entryId: string; direction: "DEBIT" | "CREDIT"; amount: number; currency: string; balanceAfter: number; createdAt: string };
export type Page<T> = { items: T[]; page: number; size: number; totalItems: number; totalPages: number };
export type TrialLine = { currency: string; totalDebits: number; totalCredits: number; balanced: boolean };
type Token = { accessToken: string; tokenType: string; expiresIn: number };

export type AssistantReply = {
  intent: string; text: string;
  facts: { label: string; value: string }[];
  actions: { label: string; path: string }[];
  handoff: { label: string; url: string; desk: string } | null;
};

export const api = {
  ask: (message: string) => call<AssistantReply>("POST", "/v1/assistant/messages", { message }).then((r) => r.data),
  signup: (businessName: string, email: string, password: string) =>
    call<{ merchantId: string; token: Token }>("POST", "/v1/auth/signup", { businessName, email, password }).then((r) => r.data),
  login: (email: string, password: string) => call<Token>("POST", "/v1/auth/login", { email, password }).then((r) => r.data),
  me: () => call<Me>("GET", "/v1/me").then((r) => r.data),

  sellers: (page = 0, size = 100) => call<Page<Seller>>("GET", `/v1/sellers?page=${page}&size=${size}`).then((r) => r.data),
  seller: (id: string) => call<SellerDetail>("GET", `/v1/sellers/${id}`).then((r) => r.data),
  createSeller: (s: { name: string; email?: string; externalRef?: string }) => call<Seller>("POST", "/v1/sellers", s).then((r) => r.data),

  payments: (page = 0, size = 50, sellerId?: string) =>
    call<Page<Payment>>("GET", `/v1/payments?page=${page}&size=${size}${sellerId ? `&sellerId=${sellerId}` : ""}`).then((r) => r.data),
  createPayment: async (key: string, p: { sellerId: string; amount: number; currency: string; description?: string; settlementCurrency?: string }) => {
    const r = await call<Payment>("POST", "/v1/payments", p, { "Idempotency-Key": key });
    return { payment: r.data, replayed: r.headers["idempotent-replayed"] === "true" };
  },

  refund: async (paymentId: string, key: string, amount?: number, reason?: string) => {
    const r = await call<{ refund: Refund; payment: Payment }>("POST", `/v1/payments/${paymentId}/refunds`, { amount, reason }, { "Idempotency-Key": key });
    return { ...r.data, replayed: r.headers["idempotent-replayed"] === "true" };
  },
  refunds: (paymentId: string) => call<Refund[]>("GET", `/v1/payments/${paymentId}/refunds`).then((r) => r.data),

  payouts: (page = 0, size = 50, sellerId?: string) => call<Page<Payout>>("GET", `/v1/payouts?page=${page}&size=${size}${sellerId ? `&sellerId=${sellerId}` : ""}`).then((r) => r.data),
  payOut: (sellerId: string, currency = "INR") => call<Payout>("POST", "/v1/payouts", { sellerId, currency }).then((r) => r.data),
  runPayouts: () => call<Payout[]>("POST", "/v1/payouts/run", {}).then((r) => r.data),
  schedule: () => call<Schedule>("GET", "/v1/payout-schedule").then((r) => r.data),
  setSchedule: (frequency: string, minimumAmount: number) => call<Schedule>("PUT", "/v1/payout-schedule", { frequency, minimumAmount }).then((r) => r.data),

  advances: (sellerId?: string) => call<Page<Advance>>("GET", `/v1/advances?size=100${sellerId ? `&sellerId=${sellerId}` : ""}`).then((r) => r.data),
  eligibility: (sellerId: string, currency = "INR") => call<Eligibility>("GET", `/v1/sellers/${sellerId}/advance-eligibility?currency=${currency}`).then((r) => r.data),
  applyAdvance: (a: { sellerId: string; amount: number; currency: string; declaredMonthlyRevenue?: number; purpose?: string }) => call<Advance>("POST", "/v1/advances", a).then((r) => r.data),
  decideAdvance: (id: string, action: "approve" | "reject" | "disburse", note?: string) => call<Advance>("POST", `/v1/advances/${id}/${action}`, note ? { note } : {}).then((r) => r.data),

  reconcile: (simulateErrors: boolean) => call<ReconRun>("POST", "/v1/reconciliations", { simulateErrors }).then((r) => r.data),
  reconcileCsv: async (csv: string) => {
    const r = await rawCall("POST", "/v1/reconciliations/upload", undefined, { "Content-Type": "text/csv" }, csv);
    if (r.status >= 400) { const p = (r.body ?? {}) as Partial<Problem>; throw new ApiError({ status: r.status, code: p.code ?? "HTTP_" + r.status, detail: p.detail ?? "Upload failed" }); }
    return r.body as ReconRun;
  },
  reconciliations: () => call<ReconRun[]>("GET", "/v1/reconciliations").then((r) => r.data),

  events: (after = 0, type?: string) => call<{ items: EventItem[]; nextAfter: number }>("GET", `/v1/events?after=${after}&limit=100${type ? `&type=${type}` : ""}`).then((r) => r.data),
  features: () => call<Record<string, boolean>>("GET", "/v1/features").then((r) => r.data),

  apiKeys: () => call<ApiKey[]>("GET", "/v1/api-keys").then((r) => r.data),
  createApiKey: (name: string) => call<{ key: ApiKey; secret: string }>("POST", "/v1/api-keys", { name }).then((r) => r.data),
  revokeApiKey: (id: string) => call<ApiKey>("DELETE", `/v1/api-keys/${id}`).then((r) => r.data),

  // Kosh staff
  flags: () => call<Flag[]>("GET", "/v1/ops/flags").then((r) => r.data),
  setFlag: (key: string, f: { enabled?: boolean; rolloutPercent?: number; allowMerchants?: string[] }) => call<Flag>("PUT", `/v1/ops/flags/${key}`, f).then((r) => r.data),
  changes: () => call<Change[]>("GET", "/v1/ops/changes").then((r) => r.data),
  opsTrial: () => call<TrialLine[]>("GET", "/v1/ops/trial-balance").then((r) => r.data),
  outbox: () => call<{ publisher: string; backlog: number; lastError: string | null }>("GET", "/v1/ops/outbox").then((r) => r.data),
  fxRates: () => call<FxRate[]>("GET", "/v1/fx-rates").then((r) => r.data),
  setFxRate: (base: string, quote: string, rateMicros: number) => call<FxRate[]>("PUT", `/v1/ops/fx-rates/${base}/${quote}`, { rateMicros }).then((r) => r.data),

  accounts: () => call<Account[]>("GET", "/v1/accounts").then((r) => r.data),
  postings: (accountId: string, page = 0, size = 50) => call<Page<Posting>>("GET", `/v1/accounts/${accountId}/postings?page=${page}&size=${size}`).then((r) => r.data),
  trialBalance: () => call<TrialLine[]>("GET", "/v1/ledger/trial-balance").then((r) => r.data),
};
