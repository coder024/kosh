import { useState } from "react";
import { useNavigate } from "react-router";
import { CircleAlert, CircleCheck, Flag, LogOut, Rocket } from "lucide-react";
import { api, type Flag as FlagT } from "../lib/api";
import { money, when } from "../lib/format";
import { useSession } from "../lib/session";
import { Wordmark } from "../components/Wordmark";
import { ErrorNote } from "../components/ErrorNote";
import { useLoad } from "./dashboard/useLoad";

/** Kosh staff console: feature flags, change timeline, event delivery, global books, FX rates. */
export function Ops() {
  const { me, signOut } = useSession();
  const nav = useNavigate();
  const flags = useLoad(() => api.flags());
  const changes = useLoad(() => api.changes());
  const trial = useLoad(() => api.opsTrial());
  const outbox = useLoad(() => api.outbox());
  const fx = useLoad(() => api.fxRates());

  return (
    <div className="min-h-screen">
      <header className="flex items-center justify-between border-b border-rule bg-sheet px-6 py-4">
        <span className="flex items-center gap-4"><Wordmark to="/ops" /><span className="font-semibold text-ink-soft">Operations</span></span>
        <span className="flex items-center gap-4 text-sm">
          <span className="text-ink-faint">{me?.email} ({me?.role.toLowerCase()})</span>
          <button className="inline-flex items-center gap-1 font-semibold" onClick={() => { signOut(); nav("/"); }}><LogOut className="size-4" aria-hidden /> Sign out</button>
        </span>
      </header>
      <main className="mx-auto grid max-w-6xl gap-6 px-6 py-8 lg:grid-cols-2">
        <section className="sheet p-5 lg:col-span-2">
          <h2 className="flex items-center gap-2 font-semibold"><Flag className="size-4" aria-hidden /> Feature flags</h2>
          <p className="mt-1 text-sm text-ink-soft">A merchant is in a rollout if a hash of flag + merchant id falls under the percentage, so the same merchants stay in as you raise it. Every change is logged below.</p>
          <ErrorNote error={flags.error} />
          <div className="mt-4 divide-y divide-rule">
            {flags.data?.map((f) => <FlagRow key={f.key} flag={f} onSaved={() => { flags.reload(); changes.reload(); }} />)}
          </div>
        </section>

        <section className="sheet p-5">
          <h2 className="font-semibold">Books across all merchants</h2>
          {trial.data?.map((t) => (
            <p key={t.currency} className={`mt-3 flex items-center gap-2 text-sm font-semibold ${t.balanced ? "text-ok" : "text-bad"}`}>
              {t.balanced ? <CircleCheck className="size-4" aria-hidden /> : <CircleAlert className="size-4" aria-hidden />}
              {t.currency}: {t.balanced ? "balanced" : "OUT OF BALANCE"}
              <span className="num font-normal text-ink-soft">{money(t.totalDebits, t.currency)} debits, {money(t.totalCredits, t.currency)} credits</span>
            </p>
          ))}
          <h3 className="mt-6 font-semibold">Event delivery</h3>
          {outbox.data && (
            <p className="mt-2 text-sm text-ink-soft">
              Publisher <span className="num text-ink">{outbox.data.publisher}</span>, <span className="num text-ink">{outbox.data.backlog}</span> waiting.
              {outbox.data.lastError && <span className="block text-bad">Last error: {outbox.data.lastError}</span>}
            </p>
          )}
        </section>

        <section className="sheet p-5">
          <h2 className="font-semibold">Exchange rates</h2>
          <FxEditor rates={fx.data ?? []} onSaved={fx.reload} />
        </section>

        <section className="sheet p-5 lg:col-span-2">
          <h2 className="font-semibold">What changed (last 7 days)</h2>
          <ol className="mt-3 space-y-2 text-sm">
            {changes.data?.map((c, i) => (
              <li key={i} className="flex gap-3">
                <span className="num w-32 shrink-0 text-ink-faint">{when(c.at)}</span>
                {c.kind === "DEPLOY" ? <Rocket className="mt-0.5 size-4 shrink-0 text-bar" aria-label="Deploy" /> : <Flag className="mt-0.5 size-4 shrink-0 text-khata" aria-label="Flag change" />}
                <span>{c.summary}</span>
              </li>
            ))}
          </ol>
        </section>
      </main>
    </div>
  );
}

function FlagRow({ flag, onSaved }: { flag: FlagT; onSaved: () => void }) {
  const [enabled, setEnabled] = useState(flag.enabled);
  const [pct, setPct] = useState(flag.rolloutPercent);
  const [allow, setAllow] = useState(flag.allowMerchants.join(", "));
  const [error, setError] = useState<unknown>(null);
  const dirty = enabled !== flag.enabled || pct !== flag.rolloutPercent || allow !== flag.allowMerchants.join(", ");

  async function save() {
    setError(null);
    try {
      await api.setFlag(flag.key, { enabled, rolloutPercent: pct, allowMerchants: allow.split(/[\s,]+/).filter(Boolean) });
      onSaved();
    } catch (e) { setError(e); }
  }

  return (
    <div className="grid gap-3 py-4 md:grid-cols-[14rem_6rem_1fr_1fr_auto] md:items-center">
      <div>
        <div className="num font-semibold">{flag.key}</div>
        <div className="text-sm text-ink-soft">{flag.description}</div>
      </div>
      <label className="flex items-center gap-2 text-sm"><input type="checkbox" checked={enabled} onChange={(e) => setEnabled(e.target.checked)} className="size-4 accent-khata" /> On</label>
      <label className="field">Rollout {pct}%
        <input type="range" min={0} max={100} step={5} value={pct} onChange={(e) => setPct(+e.target.value)} className="h-2.5! border-0! p-0! accent-khata" />
      </label>
      <label className="field">Always on for merchant ids<input value={allow} onChange={(e) => setAllow(e.target.value)} placeholder="uuid, uuid" className="num" /></label>
      <button className="btn btn-quiet" disabled={!dirty} onClick={save}>Save</button>
      {Boolean(error) && <div className="md:col-span-5"><ErrorNote error={error} /></div>}
    </div>
  );
}

function FxEditor({ rates, onSaved }: { rates: { base: string; quote: string; rateMicros: number; updatedAt: string }[]; onSaved: () => void }) {
  const [error, setError] = useState<unknown>(null);
  async function save(base: string, quote: string, value: string) {
    setError(null);
    try { await api.setFxRate(base, quote, Math.round(parseFloat(value) * 1e6)); onSaved(); } catch (e) { setError(e); }
  }
  return (
    <div className="mt-3 grid gap-3">
      {rates.map((r) => (
        <form key={r.base + r.quote} className="flex items-end gap-2" onSubmit={(e) => { e.preventDefault(); save(r.base, r.quote, String(new FormData(e.currentTarget).get("rate"))); }}>
          <label className="field w-48">1 {r.base} in {r.quote}<input name="rate" type="number" step="0.000001" min="0.000001" defaultValue={(r.rateMicros / 1e6).toString()} className="num" /></label>
          <button className="btn btn-quiet">Update</button>
          <span className="pb-2 text-sm text-ink-faint">since {when(r.updatedAt)}</span>
        </form>
      ))}
      <ErrorNote error={error} />
    </div>
  );
}
