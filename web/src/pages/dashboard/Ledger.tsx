import { useMemo, useState } from "react";
import { CircleAlert, CircleCheck } from "lucide-react";
import { api, type Account } from "../../lib/api";
import { money, when } from "../../lib/format";
import { ErrorNote } from "../../components/ErrorNote";
import { PageTitle } from "./Layout";
import { useLoad } from "./useLoad";

const typeLabel: Record<Account["type"], string> = {
  CUSTOMER_FUNDS: "Money at the bank",
  PLATFORM_REVENUE: "Commission revenue",
  SELLER_PAYABLE: "Payable to seller",
  PAYOUTS_IN_TRANSIT: "Payouts in transit",
  SELLER_ADVANCE: "Advance owed by seller",
  ADVANCE_FEE_REVENUE: "Advance fee revenue",
  FX_CLEARING: "Currency conversion",
};

export function Ledger() {
  const [currency, setCurrency] = useState("INR");
  const { data, error } = useLoad(async () => {
    const [accounts, sellers, trial] = await Promise.all([api.accounts(), api.sellers(0, 200), api.trialBalance()]);
    return { accounts, sellers, trial };
  });
  const [selected, setSelected] = useState<string | null>(null);

  const names = useMemo(() => new Map((data?.sellers.items ?? []).map((s) => [s.id, s.name])), [data]);
  const accounts = (data?.accounts ?? []).filter((a) => a.currency === currency);
  const trial = data?.trial.find((t) => t.currency === currency);
  const label = (a: Account) => a.sellerId ? `${typeLabel[a.type]}: ${names.get(a.sellerId) ?? a.sellerId.slice(0, 8)}` : typeLabel[a.type];
  const current = accounts.find((a) => a.id === selected) ?? accounts[0];

  if (error) return <ErrorNote error={error} />;

  return (
    <>
      <PageTitle title="Ledger">
        <div className="inline-flex rounded-md border border-rule bg-sheet p-0.5" role="group" aria-label="Currency">
          {["INR", "USD"].map((c) => (
            <button key={c} onClick={() => { setCurrency(c); setSelected(null); }} aria-pressed={currency === c}
                    className={`rounded px-3 py-1 text-sm font-semibold ${currency === c ? "bg-ink text-white" : "text-ink-soft"}`}>{c}</button>
          ))}
        </div>
      </PageTitle>

      <section className="sheet flex flex-wrap items-center gap-x-8 gap-y-2 px-5 py-4">
        <span className={`inline-flex items-center gap-2 font-semibold ${trial?.balanced === false ? "text-bad" : "text-ok"}`}>
          {trial?.balanced === false ? <CircleAlert className="size-4" aria-hidden /> : <CircleCheck className="size-4" aria-hidden />}
          {trial ? (trial.balanced ? "Trial balance: balanced" : "Trial balance: OUT OF BALANCE") : "No entries yet"}
        </span>
        {trial && <>
          <span className="num text-ink-soft">Total debits <strong className="text-ink">{money(trial.totalDebits, currency)}</strong></span>
          <span className="num text-ink-soft">Total credits <strong className="text-ink">{money(trial.totalCredits, currency)}</strong></span>
        </>}
      </section>

      <div className="mt-6 grid gap-6 xl:grid-cols-[22rem_1fr]">
        <section className="sheet">
          <h2 className="px-5 pt-4 font-semibold">Accounts</h2>
          <ul className="mt-2 pb-2">
            {accounts.map((a) => (
              <li key={a.id}>
                <button onClick={() => setSelected(a.id)} aria-current={current?.id === a.id}
                        className={`flex w-full items-baseline justify-between gap-3 px-5 py-2.5 text-left text-sm ${current?.id === a.id ? "bg-khata/5 font-semibold" : "hover:bg-rule-soft"}`}>
                  <span>{label(a)} <span className="font-normal text-ink-faint">{a.normalSide === "DEBIT" ? "Dr" : "Cr"}</span></span>
                  <span className="num">{money(a.balance, currency)}</span>
                </button>
              </li>
            ))}
          </ul>
        </section>
        {current && <Statement key={current.id} account={current} title={label(current)} />}
      </div>
    </>
  );
}

function Statement({ account, title }: { account: Account; title: string }) {
  const [page, setPage] = useState(0);
  const { data, error } = useLoad(() => api.postings(account.id, page, 25), [account.id, page]);

  return (
    <section className="sheet overflow-x-auto">
      <div className="px-5 pt-4">
        <h2 className="font-semibold">{title}</h2>
        <p className="text-sm text-ink-faint">Statement, newest first. Postings can never be edited; corrections are new entries.</p>
      </div>
      <ErrorNote error={error} />
      <table className="ruled mt-3 w-full text-sm" style={{ boxShadow: "inset 3px 0 0 var(--color-khata)" }}>
        <thead>
          <tr className="h-10 text-left text-ink-soft">
            <th className="pl-5 font-semibold">When</th>
            <th className="font-semibold">Entry</th>
            <th className="pr-4 text-right font-semibold">Debit</th>
            <th className="pr-4 text-right font-semibold">Credit</th>
            <th className="pr-5 text-right font-semibold">Balance</th>
          </tr>
        </thead>
        <tbody>
          {data?.items.map((p) => (
            <tr key={p.id} className="h-10">
              <td className="whitespace-nowrap pl-5 text-ink-soft">{when(p.createdAt)}</td>
              <td className="num text-ink-soft" title={p.entryId}>{p.entryId.slice(0, 8)}</td>
              <td className="num pr-4 text-right">{p.direction === "DEBIT" ? money(p.amount, p.currency) : ""}</td>
              <td className="num pr-4 text-right">{p.direction === "CREDIT" ? money(p.amount, p.currency) : ""}</td>
              <td className="num pr-5 text-right font-semibold">{money(p.balanceAfter, p.currency)}</td>
            </tr>
          ))}
          {data?.items.length === 0 && <tr className="h-10"><td colSpan={5} className="pl-5 text-ink-soft">No postings on this account yet.</td></tr>}
        </tbody>
      </table>
      {data && data.totalPages > 1 && (
        <div className="flex items-center justify-end gap-2 px-5 py-3 text-sm">
          <button className="btn btn-quiet h-8!" disabled={page === 0} onClick={() => setPage(page - 1)}>Newer</button>
          <span className="text-ink-soft">Page {page + 1} of {data.totalPages}</span>
          <button className="btn btn-quiet h-8!" disabled={page + 1 >= data.totalPages} onClick={() => setPage(page + 1)}>Older</button>
        </div>
      )}
    </section>
  );
}
