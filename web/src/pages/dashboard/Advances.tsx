import { useEffect, useState, type FormEvent } from "react";
import { api, type Advance, type Eligibility } from "../../lib/api";
import { money, percent, when } from "../../lib/format";
import { ErrorNote } from "../../components/ErrorNote";
import { Status } from "../../components/Status";
import { PageTitle } from "./Layout";
import { useLoad } from "./useLoad";

export function Advances() {
  const sellers = useLoad(() => api.sellers(0, 200));
  const advances = useLoad(() => api.advances());
  const names = new Map((sellers.data?.items ?? []).map((s) => [s.id, s.name]));

  return (
    <>
      <PageTitle title="Seller advances" />
      <p className="-mt-3 mb-6 max-w-[44rem] text-ink-soft">
        Lend sellers working capital from your own revenue. Each advance has a flat fee and is repaid automatically:
        a share of every payout goes to the advance until it's cleared.
      </p>
      <Apply sellers={sellers.data?.items ?? []} onApplied={advances.reload} />
      <section className="sheet mt-6 overflow-x-auto">
        <h2 className="px-5 pt-4 font-semibold">Applications and advances</h2>
        <table className="table mt-2">
          <thead><tr><th>Applied</th><th>Seller</th><th>Status</th><th className="r">Amount</th><th className="r">Fee</th><th className="r">Still owed</th><th>Purpose</th><th /></tr></thead>
          <tbody>
            {advances.data?.items.map((a) => <Row key={a.id} a={a} name={names.get(a.sellerId)} onChange={advances.reload} />)}
            {advances.data?.items.length === 0 && <tr><td colSpan={8} className="py-8! text-center text-ink-soft">No applications yet.</td></tr>}
          </tbody>
        </table>
      </section>
    </>
  );
}

function Row({ a, name, onChange }: { a: Advance; name?: string; onChange: () => void }) {
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  async function act(action: "approve" | "reject" | "disburse") {
    setBusy(true); setError(null);
    try { await api.decideAdvance(a.id, action); onChange(); } catch (e) { setError(e); } finally { setBusy(false); }
  }
  const repaidShare = a.status === "DISBURSED" || a.status === "REPAID" ? 1 - a.outstanding / (a.amount + a.fee) : 0;
  return (
    <>
      <tr>
        <td className="whitespace-nowrap text-ink-soft">{when(a.createdAt)}</td>
        <td>{name ?? a.sellerId.slice(0, 8)}</td>
        <td><Status value={a.status} /></td>
        <td className="num r font-semibold">{money(a.amount, a.currency)}</td>
        <td className="num r">{money(a.fee, a.currency)}</td>
        <td className="num r">
          {a.status === "DISBURSED" || a.status === "REPAID" ? (
            <>
              {money(a.outstanding, a.currency)}
              <div className="mt-1 h-1.5 w-24 overflow-hidden rounded-full bg-rule-soft" role="img" aria-label={`${Math.round(repaidShare * 100)}% repaid`}>
                <div className="h-full bg-ok" style={{ width: `${repaidShare * 100}%` }} />
              </div>
            </>
          ) : ""}
        </td>
        <td className="max-w-56 text-ink-soft">{a.purpose}</td>
        <td className="r whitespace-nowrap">
          {a.status === "APPLIED" && <>
            <button className="mr-3 text-sm font-semibold text-khata" disabled={busy} onClick={() => act("approve")}>Approve</button>
            <button className="text-sm font-semibold text-ink-soft" disabled={busy} onClick={() => act("reject")}>Reject</button>
          </>}
          {a.status === "APPROVED" && <button className="text-sm font-semibold text-khata" disabled={busy} onClick={() => act("disburse")}>Send money</button>}
        </td>
      </tr>
      {Boolean(error) && <tr><td colSpan={8}><ErrorNote error={error} /></td></tr>}
    </>
  );
}

function Apply({ sellers, onApplied }: { sellers: { id: string; name: string }[]; onApplied: () => void }) {
  const [sellerId, setSellerId] = useState("");
  const [elig, setElig] = useState<Eligibility | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => { if (!sellerId && sellers[0]) setSellerId(sellers[0].id); }, [sellers, sellerId]);
  useEffect(() => {
    if (!sellerId) return;
    setElig(null);
    api.eligibility(sellerId).then(setElig).catch(setError);
  }, [sellerId]);

  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    setBusy(true); setError(null);
    try {
      await api.applyAdvance({
        sellerId, currency: "INR",
        amount: Math.round(parseFloat(String(f.get("amount"))) * 100),
        declaredMonthlyRevenue: f.get("declared") ? Math.round(parseFloat(String(f.get("declared"))) * 100) : undefined,
        purpose: String(f.get("purpose") || "") || undefined,
      });
      e.currentTarget?.reset();
      onApplied();
      setElig(await api.eligibility(sellerId));
    } catch (err) { setError(err); } finally { setBusy(false); }
  }

  if (sellers.length === 0) return <div className="sheet px-5 py-4 text-ink-soft">Add sellers and take some payments first: the limit is based on what a seller has earned.</div>;

  return (
    <section className="sheet p-5">
      <h2 className="font-semibold">New application</h2>
      <form onSubmit={submit} className="mt-4 grid gap-4 lg:grid-cols-[1fr_9rem_10rem_1.4fr_auto] lg:items-end">
        <label className="field">Seller
          <select value={sellerId} onChange={(e) => setSellerId(e.target.value)}>{sellers.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}</select>
        </label>
        <label className="field">Amount (₹)<input name="amount" type="number" min="1" step="0.01" required className="num" /></label>
        <label className="field">Monthly revenue (₹)<input name="declared" type="number" min="0" step="1" className="num" /></label>
        <label className="field">Purpose<input name="purpose" maxLength={500} placeholder="Laptop for online classes" /></label>
        <button className="btn btn-primary justify-center" disabled={busy || !elig || elig.limit === 0}>{busy ? "Applying…" : "Apply"}</button>
      </form>
      {elig && (
        <p className="mt-3 text-sm text-ink-soft">
          {elig.limit > 0
            ? <>Can borrow up to <strong className="num text-ink">{money(elig.limit)}</strong>: twice their average monthly earnings of {money(elig.averageMonthly)} over 90 days. Fee {percent(elig.feeBps)}, repaid from {percent(elig.repaymentRateBps)} of each payout.</>
            : <>Not eligible: {elig.reason}.</>}
        </p>
      )}
      <div className="mt-2"><ErrorNote error={error} /></div>
    </section>
  );
}
