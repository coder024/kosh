import { useState } from "react";
import { Check, Copy, Eye, EyeOff, KeyRound, Send } from "lucide-react";
import { api, rawCall, tokenStore, type RawResponse } from "../../lib/api";
import { when } from "../../lib/format";
import { ErrorNote } from "../../components/ErrorNote";
import { useLoad } from "./useLoad";
import { useSession } from "../../lib/session";
import { PageTitle } from "./Layout";

type Preset = { label: string; method: "GET" | "POST"; path: string; body?: object; idem?: boolean };

export function Developers() {
  const { me } = useSession();
  const token = tokenStore.get() ?? "";
  const base = window.location.origin;

  const presets: Preset[] = [
    { label: "Who am I", method: "GET", path: "/v1/me" },
    { label: "List sellers", method: "GET", path: "/v1/sellers" },
    { label: "Add a seller", method: "POST", path: "/v1/sellers", body: { name: "Rohan Das", email: "rohan@example.com", externalRef: "tutor-202" } },
    { label: "Create a payment", method: "POST", path: "/v1/payments", idem: true, body: { sellerId: "<paste a seller id>", amount: 50000, currency: "INR", description: "Chemistry class" } },
    { label: "List payments", method: "GET", path: "/v1/payments?size=5" },
    { label: "Ledger accounts", method: "GET", path: "/v1/accounts" },
    { label: "Refund a payment", method: "POST", path: "/v1/payments/<payment id>/refunds", idem: true, body: { amount: 10000, reason: "Class cancelled" } },
    { label: "Pay out a seller", method: "POST", path: "/v1/payouts", body: { sellerId: "<paste a seller id>" } },
    { label: "Advance eligibility", method: "GET", path: "/v1/sellers/<seller id>/advance-eligibility" },
    { label: "Events feed", method: "GET", path: "/v1/events?limit=5" },
    { label: "My features", method: "GET", path: "/v1/features" },
    { label: "Trial balance", method: "GET", path: "/v1/ledger/trial-balance" },
  ];

  return (
    <>
      <PageTitle title="Developers" />

      <ApiKeys />

      <section className="sheet mt-6 p-5">
        <h2 className="font-semibold">Your dashboard token</h2>
        <p className="mt-1 max-w-[42rem] text-sm text-ink-soft">
          The console below uses this short-lived token (it expires an hour after you sign in). For your servers, use an API key.
        </p>
        <TokenField token={token} />
        <dl className="mt-4 grid gap-x-8 gap-y-1 text-sm sm:grid-cols-[10rem_1fr]">
          <dt className="text-ink-soft">Base URL</dt><dd className="num">{base}</dd>
          <dt className="text-ink-soft">Merchant id</dt><dd className="num">{me?.merchant?.id}</dd>
          <dt className="text-ink-soft">Amounts</dt><dd>Integers in minor units: <span className="num">100000</span> means ₹1,000.00</dd>
          <dt className="text-ink-soft">Rate limit</dt><dd>Per merchant per minute; see the RateLimit-Remaining header. 429 means slow down and retry after Retry-After seconds.</dd>
        </dl>
      </section>

      <Console presets={presets} base={base} token={token} />
      <Reference />
    </>
  );
}

function ApiKeys() {
  const keys = useLoad(() => api.apiKeys());
  const [secret, setSecret] = useState<string | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [name, setName] = useState("");

  async function create() {
    setError(null);
    try { const r = await api.createApiKey(name.trim() || "Server key"); setSecret(r.secret); setName(""); keys.reload(); } catch (e) { setError(e); }
  }
  async function revoke(id: string) {
    setError(null);
    try { await api.revokeApiKey(id); keys.reload(); } catch (e) { setError(e); }
  }

  return (
    <section className="sheet p-5">
      <h2 className="flex items-center gap-2 font-semibold"><KeyRound className="size-4" aria-hidden /> API keys</h2>
      <p className="mt-1 max-w-[42rem] text-sm text-ink-soft">
        For your servers. Send as <code className="rounded bg-rule-soft px-1">Authorization: Bearer sk_test_…</code> or <code className="rounded bg-rule-soft px-1">X-Api-Key</code>.
        Kosh stores only a hash, so a key is shown once. Keys can't create or revoke other keys.
      </p>
      <div className="mt-4 flex flex-wrap items-end gap-2">
        <label className="field w-64">Name<input value={name} onChange={(e) => setName(e.target.value)} placeholder="TutorHub production" maxLength={100} /></label>
        <button className="btn btn-primary" onClick={create}>Create key</button>
      </div>
      {secret && (
        <div className="mt-4 rounded-md border border-ok/40 bg-ok/5 p-3 text-sm" role="status">
          <p className="font-semibold">Copy this key now. You won't see it again.</p>
          <TokenField token={secret} startShown />
        </div>
      )}
      <ErrorNote error={error} />
      {keys.data && keys.data.length > 0 && (
        <table className="table mt-4">
          <thead><tr><th>Name</th><th>Key</th><th>Created</th><th>Last used</th><th /></tr></thead>
          <tbody>
            {keys.data.map((k) => (
              <tr key={k.id} className={k.revokedAt ? "text-ink-faint" : ""}>
                <td className="font-medium">{k.name}</td>
                <td className="num">{k.prefix}…</td>
                <td>{when(k.createdAt)}</td>
                <td>{k.lastUsedAt ? when(k.lastUsedAt) : "Never"}</td>
                <td className="r">{k.revokedAt ? "Revoked" : <button className="text-sm font-semibold text-khata" onClick={() => revoke(k.id)}>Revoke</button>}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </section>
  );
}

function TokenField({ token, startShown = false }: { token: string; startShown?: boolean }) {
  const [shown, setShown] = useState(startShown);
  const [copied, setCopied] = useState(false);
  return (
    <div className="mt-4 flex flex-wrap items-center gap-2">
      <code className="num min-w-0 flex-1 truncate rounded-md border border-rule bg-page px-3 py-2 text-[0.8125rem]">
        {shown ? token : token.slice(0, 12) + "•".repeat(28)}
      </code>
      <button className="btn btn-quiet" onClick={() => setShown(!shown)} aria-pressed={shown}>
        {shown ? <EyeOff className="size-4" aria-hidden /> : <Eye className="size-4" aria-hidden />}{shown ? "Hide" : "Show"}
      </button>
      <button className="btn btn-quiet" onClick={async () => { await navigator.clipboard.writeText(token); setCopied(true); setTimeout(() => setCopied(false), 1500); }}>
        {copied ? <Check className="size-4 text-ok" aria-hidden /> : <Copy className="size-4" aria-hidden />}{copied ? "Copied" : "Copy"}
      </button>
    </div>
  );
}

function Console({ presets, base, token }: { presets: Preset[]; base: string; token: string }) {
  const [method, setMethod] = useState<"GET" | "POST">("GET");
  const [path, setPath] = useState("/v1/me");
  const [body, setBody] = useState("");
  const [idemKey, setIdemKey] = useState("");
  const [res, setRes] = useState<RawResponse | null>(null);
  const [bodyError, setBodyError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  function load(p: Preset) {
    setMethod(p.method); setPath(p.path);
    setBody(p.body ? JSON.stringify(p.body, null, 2) : "");
    setIdemKey(p.idem ? `key-${Date.now().toString(36)}` : "");
    setRes(null); setBodyError(null);
  }

  async function send() {
    let parsed: unknown = undefined;
    if (method === "POST") {
      try { parsed = body.trim() ? JSON.parse(body) : {}; } catch { setBodyError("The body is not valid JSON."); return; }
    }
    setBodyError(null); setBusy(true);
    try { setRes(await rawCall(method, path, parsed, idemKey ? { "Idempotency-Key": idemKey } : {})); }
    finally { setBusy(false); }
  }

  const curl = [
    `curl -X ${method} '${base}${path}'`,
    `  -H 'Authorization: Bearer ${token.slice(0, 12)}…'`,
    ...(idemKey ? [`  -H 'Idempotency-Key: ${idemKey}'`] : []),
    ...(method === "POST" ? [`  -H 'Content-Type: application/json'`, `  -d '${body.replace(/\s+/g, " ").trim()}'`] : []),
  ].join(" \\\n");

  const shownHeaders = res ? Object.entries(res.headers).filter(([k]) => ["idempotent-replayed", "ratelimit-remaining", "retry-after"].includes(k)) : [];

  return (
    <section className="sheet mt-6 p-5">
      <h2 className="font-semibold">Try the API</h2>
      <p className="mt-1 text-sm text-ink-soft">Requests run against your own account, with your token. Pick an example or write your own.</p>
      <div className="mt-4 flex flex-wrap gap-2">
        {presets.map((p) => <button key={p.label} onClick={() => load(p)} className="rounded-full border border-rule px-3 py-1 text-sm hover:border-ink-faint">{p.label}</button>)}
      </div>

      <div className="mt-5 grid gap-5 xl:grid-cols-2">
        <div className="grid content-start gap-4">
          <div className="grid grid-cols-[6rem_1fr] gap-2">
            <label className="field">Method
              <select value={method} onChange={(e) => setMethod(e.target.value as "GET" | "POST")}><option>GET</option><option>POST</option></select>
            </label>
            <label className="field">Path<input value={path} onChange={(e) => setPath(e.target.value)} className="num" /></label>
          </div>
          {method === "POST" && <>
            <label className="field">Idempotency-Key <span className="font-normal text-ink-faint">(required for payments; send the same key again to see a replay)</span>
              <input value={idemKey} onChange={(e) => setIdemKey(e.target.value)} className="num" />
            </label>
            <label className="field">Body (JSON)<textarea rows={8} value={body} onChange={(e) => setBody(e.target.value)} spellCheck={false} /></label>
          </>}
          {bodyError && <p className="text-sm text-bad" role="alert">{bodyError}</p>}
          <button className="btn btn-primary w-fit" onClick={send} disabled={busy}><Send className="size-4" aria-hidden />{busy ? "Sending…" : "Send request"}</button>
          <pre className="overflow-x-auto rounded-md bg-page p-3 text-[0.75rem] leading-relaxed text-ink-soft">{curl}</pre>
        </div>

        <div className="min-w-0">
          <div className="text-sm font-medium">Response</div>
          {res ? (
            <div className="mt-2 overflow-hidden rounded-md border border-rule">
              <div className="flex flex-wrap gap-x-4 gap-y-1 border-b border-rule bg-page px-3 py-2 text-sm">
                <span className={`font-semibold ${res.status < 300 ? "text-ok" : "text-bad"}`}>HTTP {res.status}</span>
                <span className="text-ink-faint">{res.ms} ms</span>
                {shownHeaders.map(([k, v]) => <span key={k} className="num text-ink-soft">{k}: {v}</span>)}
              </div>
              <pre className="max-h-[28rem] overflow-auto bg-ink p-3 text-[0.75rem] leading-relaxed text-[#dfe6f2]">{JSON.stringify(res.body, null, 2)}</pre>
            </div>
          ) : <div className="mt-2 rounded-md border border-dashed border-rule px-4 py-10 text-center text-sm text-ink-soft">Send a request to see the response here.</div>}
        </div>
      </div>
    </section>
  );
}

const endpoints: [string, string, string][] = [
  ["POST", "/v1/api-keys", "Create an API key (dashboard login only)"],
  ["POST", "/v1/payments/{id}/refunds", "Refund all or part of a payment. Needs an Idempotency-Key"],
  ["POST", "/v1/payouts", "Pay a seller their whole balance now"],
  ["PUT", "/v1/payout-schedule", "Daily, weekly or manual payouts, and the minimum"],
  ["POST", "/v1/advances", "Apply for a seller advance; then /approve, /disburse"],
  ["POST", "/v1/reconciliations", "Reconcile with the bank feed (or /upload a CSV)"],
  ["GET", "/v1/events?after={n}", "Event feed: payments, refunds, payouts, advances"],
  ["POST", "/v1/auth/signup", "Create a marketplace account and get a token"],
  ["POST", "/v1/auth/login", "Get a token"],
  ["GET", "/v1/me", "Your user and marketplace"],
  ["POST", "/v1/sellers", "Add a seller"],
  ["GET", "/v1/sellers/{id}", "A seller with balances per currency"],
  ["POST", "/v1/payments", "Take a payment and split it. Needs an Idempotency-Key header"],
  ["GET", "/v1/payments", "List payments; filter with ?sellerId="],
  ["GET", "/v1/accounts", "Your ledger accounts and balances"],
  ["GET", "/v1/accounts/{id}/postings", "Statement with running balance"],
  ["GET", "/v1/ledger/trial-balance", "Total debits and credits per currency"],
];

const errors: [string, string][] = [
  ["MISSING_HEADER", "400: no Idempotency-Key on a payment"],
  ["VALIDATION_FAILED", "400: a field is wrong; see fields"],
  ["NOT_FOUND", "404: that seller or payment isn't in your account"],
  ["REQUEST_IN_PROGRESS", "409: the same key is still being processed; retry shortly"],
  ["IDEMPOTENCY_KEY_REUSED", "422: that key was used with a different body"],
  ["UNSUPPORTED_CURRENCY", "422: only INR and USD for now"],
  ["REFUND_EXCEEDS_SELLER_BALANCE", "422: the seller was already paid out"],
  ["INSUFFICIENT_PLATFORM_FUNDS", "422: advances come from your own revenue"],
  ["FEATURE_NOT_ENABLED", "403: that feature isn't on for your account"],
  ["INVALID_API_KEY", "401: key is wrong or revoked"],
  ["RATE_LIMITED", "429: wait Retry-After seconds"],
];

function Reference() {
  return (
    <section className="mt-6 grid gap-6 xl:grid-cols-2">
      <div className="sheet overflow-x-auto">
        <h2 className="px-5 pt-4 font-semibold">Endpoints</h2>
        <table className="table mt-2">
          <tbody>
            {endpoints.map(([m, p, d]) => (
              <tr key={m + p}>
                <td className={`w-14 font-semibold ${m === "GET" ? "text-bar" : "text-khata"}`}>{m}</td>
                <td className="num whitespace-nowrap">{p}</td>
                <td className="text-ink-soft">{d}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <div className="sheet overflow-x-auto">
        <h2 className="px-5 pt-4 font-semibold">Error codes</h2>
        <p className="px-5 pt-1 text-sm text-ink-soft">Every error is problem+json with a stable <code className="rounded bg-rule-soft px-1">code</code> you can switch on.</p>
        <table className="table mt-2">
          <tbody>{errors.map(([c, d]) => <tr key={c}><td className="num font-semibold">{c}</td><td className="text-ink-soft">{d}</td></tr>)}</tbody>
        </table>
      </div>
    </section>
  );
}
