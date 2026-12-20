import { Fragment, useState, type FormEvent } from "react";
import { CircleCheck, RotateCcw } from "lucide-react";
import { api, newKey, type Payment } from "../../lib/api";
import { money, when } from "../../lib/format";
import { ErrorNote } from "../../components/ErrorNote";
import { Status } from "../../components/Status";
import { PageTitle } from "./Layout";
import { useLoad } from "./useLoad";

export function Payments() {
  const [sellerFilter, setSellerFilter] = useState("");
  const [page, setPage] = useState(0);
  const [open, setOpen] = useState<string | null>(null);
  const sellers = useLoad(() => api.sellers(0, 200));
  const payments = useLoad(() => api.payments(page, 25, sellerFilter || undefined), [page, sellerFilter]);
  const names = new Map((sellers.data?.items ?? []).map((s) => [s.id, s.name]));

  return (
    <>
      <PageTitle title="Payments" />
      <NewPayment sellers={sellers.data?.items ?? []} onCreated={payments.reload} />

      <section className="sheet mt-6 overflow-x-auto">
        <div className="flex flex-wrap items-center justify-between gap-3 px-5 pt-4">
          <h2 className="font-semibold">All payments {payments.data && <span className="font-normal text-ink-faint">({payments.data.totalItems})</span>}</h2>
          <label className="field flex! items-center gap-2">
            Seller
            <select value={sellerFilter} onChange={(e) => { setSellerFilter(e.target.value); setPage(0); }}>
              <option value="">All sellers</option>
              {sellers.data?.items.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
            </select>
          </label>
        </div>
        <ErrorNote error={payments.error} />
        <table className="table mt-2">
          <thead><tr><th>When</th><th>Seller</th><th>Description</th><th>Status</th><th className="r">Amount</th><th className="r">Seller gets</th><th className="r">Commission</th><th /></tr></thead>
          <tbody>
            {payments.data?.items.map((p) => (
              <Fragment key={p.id}>
                <tr>
                  <td className="whitespace-nowrap text-ink-soft" title={p.id}>{when(p.createdAt)}</td>
                  <td>{names.get(p.sellerId) ?? p.sellerId.slice(0, 8)}</td>
                  <td className="text-ink-soft">{p.description ?? ""}</td>
                  <td><Status value={p.status} /></td>
                  <td className="num r font-semibold">
                    {money(p.amount, p.currency)}
                    {p.refundedAmount > 0 && <div className="text-xs font-normal text-ink-faint">−{money(p.refundedAmount, p.currency)} refunded</div>}
                  </td>
                  <td className="num r">{money(p.sellerAmount, p.settlementCurrency)}{p.fxRateMicros && <div className="text-xs text-ink-faint">at {(p.fxRateMicros / 1e6).toFixed(2)}</div>}</td>
                  <td className="num r">{money(p.commissionAmount, p.settlementCurrency)}</td>
                  <td className="r">
                    {p.status !== "REFUNDED" && (
                      <button className="text-sm font-semibold text-khata" onClick={() => setOpen(open === p.id ? null : p.id)} aria-expanded={open === p.id}>
                        Refund
                      </button>
                    )}
                  </td>
                </tr>
                {open === p.id && (
                  <tr><td colSpan={8} className="bg-page"><RefundForm payment={p} onDone={() => { setOpen(null); payments.reload(); }} /></td></tr>
                )}
              </Fragment>
            ))}
            {payments.data?.items.length === 0 && (
              <tr><td colSpan={8} className="py-8! text-center text-ink-soft">No payments yet. Use the form above to take one.</td></tr>
            )}
          </tbody>
        </table>
        {payments.data && payments.data.totalPages > 1 && (
          <div className="flex items-center justify-end gap-2 px-5 py-3 text-sm">
            <button className="btn btn-quiet h-8!" disabled={page === 0} onClick={() => setPage(page - 1)}>Previous</button>
            <span className="text-ink-soft">Page {page + 1} of {payments.data.totalPages}</span>
            <button className="btn btn-quiet h-8!" disabled={page + 1 >= payments.data.totalPages} onClick={() => setPage(page + 1)}>Next</button>
          </div>
        )}
      </section>
    </>
  );
}

function RefundForm({ payment, onDone }: { payment: Payment; onDone: () => void }) {
  const remaining = payment.amount - payment.refundedAmount;
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);

  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    const amt = Math.round(parseFloat(String(f.get("amount"))) * 100);
    setBusy(true); setError(null);
    try {
      await api.refund(payment.id, newKey("refund"), amt === remaining ? undefined : amt, String(f.get("reason") || "") || undefined);
      onDone();
    } catch (err) { setError(err); } finally { setBusy(false); }
  }

  return (
    <form onSubmit={submit} className="flex flex-wrap items-end gap-3 py-2">
      <label className="field w-36">Amount ({payment.currency})
        <input name="amount" type="number" step="0.01" min="0.01" max={remaining / 100} defaultValue={(remaining / 100).toFixed(2)} className="num" required />
      </label>
      <label className="field min-w-60 flex-1">Reason<input name="reason" placeholder="Class cancelled by tutor" maxLength={500} /></label>
      <button className="btn btn-primary" disabled={busy}>{busy ? "Refunding…" : "Refund"}</button>
      <p className="w-full text-sm text-ink-soft">The seller's share and your commission are reversed in proportion. Up to {money(remaining, payment.currency)} can still be refunded.</p>
      <div className="w-full"><ErrorNote error={error} /></div>
    </form>
  );
}

function NewPayment({ sellers, onCreated }: { sellers: { id: string; name: string }[]; onCreated: () => void }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const [log, setLog] = useState<{ payment: Payment; replayed: boolean }[]>([]);

  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    const key = newKey("payment");
    const currency = String(f.get("currency"));
    const settle = String(f.get("settle"));
    const body = {
      sellerId: String(f.get("seller")),
      amount: Math.round(parseFloat(String(f.get("amount"))) * 100),
      currency,
      description: String(f.get("description") || "") || undefined,
      settlementCurrency: settle !== currency ? settle : undefined,
    };
    setBusy(true); setError(null);
    try {
      const results = [await api.createPayment(key, body)];
      if (f.get("retry")) results.push(await api.createPayment(key, body));
      setLog(results);
      onCreated();
    } catch (err) { setError(err); } finally { setBusy(false); }
  }

  if (sellers.length === 0) {
    return <div className="sheet px-5 py-4 text-ink-soft">Add a seller on the Sellers page before taking a payment.</div>;
  }

  return (
    <section className="sheet p-5">
      <h2 className="font-semibold">Take a test payment</h2>
      <form onSubmit={submit} className="mt-4 grid gap-4 sm:grid-cols-2 lg:grid-cols-[1fr_8rem_6rem_7rem_1.2fr_auto] lg:items-end">
        <label className="field">Seller
          <select name="seller" required>{sellers.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}</select>
        </label>
        <label className="field">Amount<input name="amount" type="number" min="0.01" step="0.01" defaultValue="500" required className="num" /></label>
        <label className="field">Paid in<select name="currency"><option>INR</option><option>USD</option></select></label>
        <label className="field">Seller gets<select name="settle"><option>INR</option><option>USD</option></select></label>
        <label className="field">Description<input name="description" placeholder="Physics class, 1 hour" maxLength={500} /></label>
        <button className="btn btn-primary justify-center" disabled={busy}>{busy ? "Charging…" : "Charge"}</button>
        <label className="flex items-center gap-2 text-sm sm:col-span-2 lg:col-span-6">
          <input type="checkbox" name="retry" className="size-4 accent-khata" />
          Send the same request twice, as a client would after a timeout
        </label>
      </form>
      <div className="mt-3"><ErrorNote error={error} /></div>
      {log.length > 0 && (
        <ol className="mt-4 space-y-2 text-sm">
          {log.map((r, i) => (
            <li key={i} className="flex items-start gap-2">
              {r.replayed ? <RotateCcw className="mt-0.5 size-4 text-ink-soft" aria-hidden /> : <CircleCheck className="mt-0.5 size-4 text-ok" aria-hidden />}
              <span>
                {r.replayed
                  ? <>Retry returned the <strong>same payment</strong> {r.payment.id.slice(0, 8)} (Idempotent-Replayed: true). No second charge.</>
                  : <>Created payment <strong>{r.payment.id.slice(0, 8)}</strong>: {money(r.payment.amount, r.payment.currency)}
                    {r.payment.fxRateMicros ? <>, converted to {money(r.payment.settledAmount, r.payment.settlementCurrency)} at {(r.payment.fxRateMicros / 1e6).toFixed(4)}</> : null}
                    , of which the seller gets {money(r.payment.sellerAmount, r.payment.settlementCurrency)}.</>}
              </span>
            </li>
          ))}
        </ol>
      )}
    </section>
  );
}
