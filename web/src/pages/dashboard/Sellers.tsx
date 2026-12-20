import { useState, type FormEvent } from "react";
import { api } from "../../lib/api";
import { money, when } from "../../lib/format";
import { ErrorNote } from "../../components/ErrorNote";
import { PageTitle } from "./Layout";
import { useLoad } from "./useLoad";

export function Sellers() {
  const sellers = useLoad(() => api.sellers(0, 200));
  const [selected, setSelected] = useState<string | null>(null);

  return (
    <>
      <PageTitle title="Sellers" />
      <AddSeller onAdded={(id) => { sellers.reload(); setSelected(id); }} />
      <div className="mt-6 grid gap-6 xl:grid-cols-[1fr_26rem]">
        <section className="sheet overflow-x-auto">
          <ErrorNote error={sellers.error} />
          <table className="table">
            <thead><tr><th>Name</th><th>Your reference</th><th>Email</th><th>Added</th></tr></thead>
            <tbody>
              {sellers.data?.items.map((s) => (
                <tr key={s.id} onClick={() => setSelected(s.id)}
                    className={`cursor-pointer ${selected === s.id ? "bg-khata/5" : "hover:bg-rule-soft"}`}>
                  <td><button className="font-medium" onClick={() => setSelected(s.id)}>{s.name}</button></td>
                  <td className="text-ink-soft">{s.externalRef ?? ""}</td>
                  <td className="text-ink-soft">{s.email ?? ""}</td>
                  <td className="whitespace-nowrap text-ink-soft">{when(s.createdAt)}</td>
                </tr>
              ))}
              {sellers.data?.items.length === 0 && (
                <tr><td colSpan={4} className="py-8! text-center text-ink-soft">No sellers yet. Add your first tutor, shop or service provider above.</td></tr>
              )}
            </tbody>
          </table>
        </section>
        {selected ? <SellerPanel key={selected} id={selected} /> :
          <aside className="sheet px-5 py-8 text-center text-ink-soft">Select a seller to see their balance and payments.</aside>}
      </div>
    </>
  );
}

function AddSeller({ onAdded }: { onAdded: (id: string) => void }) {
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);

  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const f = new FormData(form);
    setBusy(true); setError(null);
    try {
      const s = await api.createSeller({
        name: String(f.get("name")),
        email: String(f.get("email") || "") || undefined,
        externalRef: String(f.get("ref") || "") || undefined,
      });
      form.reset();
      onAdded(s.id);
    } catch (err) { setError(err); } finally { setBusy(false); }
  }

  return (
    <section className="sheet p-5">
      <h2 className="font-semibold">Add a seller</h2>
      <form onSubmit={submit} className="mt-4 grid gap-4 sm:grid-cols-2 lg:grid-cols-[1.2fr_1fr_1fr_auto] lg:items-end">
        <label className="field">Name<input name="name" required maxLength={200} placeholder="Asha Verma" /></label>
        <label className="field">Email<input name="email" type="email" placeholder="asha@example.com" /></label>
        <label className="field">Your reference<input name="ref" maxLength={100} placeholder="tutor-101" /></label>
        <button className="btn btn-primary justify-center" disabled={busy}>{busy ? "Adding…" : "Add seller"}</button>
      </form>
      <div className="mt-3"><ErrorNote error={error} /></div>
    </section>
  );
}

function SellerPanel({ id }: { id: string }) {
  const { data, error } = useLoad(async () => {
    const [detail, payments] = await Promise.all([api.seller(id), api.payments(0, 10, id)]);
    return { detail, payments };
  }, [id]);

  if (error) return <ErrorNote error={error} />;
  if (!data) return <aside className="sheet p-5 text-ink-soft">Loading…</aside>;

  return (
    <aside className="sheet p-5">
      <h2 className="text-lg font-bold">{data.detail.seller.name}</h2>
      <p className="text-sm text-ink-faint" title={data.detail.seller.id}>Seller {data.detail.seller.id.slice(0, 8)}</p>
      <dl className="mt-4 grid grid-cols-2 gap-3">
        {data.detail.balances.map((b) => (
          <div key={b.currency} className="rounded-md border border-rule px-3 py-2">
            <dt className="text-sm text-ink-soft">Owed in {b.currency}</dt>
            <dd className="num text-xl font-bold">{money(b.available, b.currency)}</dd>
          </div>
        ))}
      </dl>
      <h3 className="mt-6 text-sm font-semibold text-ink-soft">Recent payments</h3>
      {data.payments.items.length === 0
        ? <p className="mt-2 text-sm text-ink-soft">No payments for this seller yet.</p>
        : (
          <ul className="mt-2 divide-y divide-rule-soft text-sm">
            {data.payments.items.map((p) => (
              <li key={p.id} className="flex justify-between gap-3 py-2">
                <span className="text-ink-soft">{when(p.createdAt)}</span>
                <span className="num">+{money(p.sellerAmount, p.currency)}</span>
              </li>
            ))}
          </ul>
        )}
    </aside>
  );
}
