import { Link } from "react-router";
import { CircleAlert, CircleCheck } from "lucide-react";
import { api } from "../../lib/api";
import { money, when } from "../../lib/format";
import { VolumeChart } from "../../components/VolumeChart";
import { ErrorNote } from "../../components/ErrorNote";
import { PageTitle } from "./Layout";
import { useLoad } from "./useLoad";

export function Overview() {
  const { data, error } = useLoad(async () => {
    const [accounts, payments, sellers, trial] = await Promise.all([
      api.accounts(), api.payments(0, 200), api.sellers(0, 200), api.trialBalance(),
    ]);
    return { accounts, payments, sellers, trial };
  });

  if (error) return <ErrorNote error={error} />;
  if (!data) return <p className="text-ink-soft">Loading…</p>;

  const inr = data.accounts.filter((a) => a.currency === "INR");
  const sum = (t: string) => inr.filter((a) => a.type === t).reduce((s, a) => s + a.balance, 0);
  const names = new Map(data.sellers.items.map((s) => [s.id, s.name]));
  const inrTrial = data.trial.find((t) => t.currency === "INR");
  const balanced = data.trial.every((t) => t.balanced);

  const figures = [
    ["Money at the bank", money(sum("CUSTOMER_FUNDS"))],
    ["Owed to sellers", money(sum("SELLER_PAYABLE"))],
    ["Payouts in transit", money(sum("PAYOUTS_IN_TRANSIT"))],
    ["Your commission", money(sum("PLATFORM_REVENUE"))],
    ["Advances outstanding", money(sum("SELLER_ADVANCE"))],
    ["Payments", data.payments.totalItems.toLocaleString("en-IN")],
  ];

  return (
    <>
      <PageTitle title="Overview">
        <span className={`inline-flex items-center gap-2 text-sm font-medium ${balanced ? "text-ok" : "text-bad"}`}>
          {balanced ? <CircleCheck className="size-4" aria-hidden /> : <CircleAlert className="size-4" aria-hidden />}
          {balanced ? "Ledger balanced" : "Ledger out of balance"}
          {inrTrial && <span className="num text-ink-faint">({money(inrTrial.totalDebits)} Dr = {money(inrTrial.totalCredits)} Cr)</span>}
        </span>
      </PageTitle>

      <dl className="sheet grid grid-cols-2 lg:grid-cols-3 2xl:grid-cols-6">
        {figures.map(([label, value]) => (
          <div key={label} className="border-b border-r border-rule-soft px-5 py-4">
            <dt className="text-sm text-ink-soft">{label}</dt>
            <dd className="num mt-1 text-2xl font-bold tracking-tight">{value}</dd>
          </div>
        ))}
      </dl>

      <section className="sheet mt-6 p-5">
        <h2 className="font-semibold">Payment volume, last 14 days</h2>
        {data.payments.totalItems === 0
          ? <Empty />
          : <div className="mt-4"><VolumeChart payments={data.payments.items} /></div>}
      </section>

      {data.payments.totalItems > 0 && (
        <section className="sheet mt-6 overflow-x-auto">
          <div className="flex items-center justify-between px-5 pt-4">
            <h2 className="font-semibold">Latest payments</h2>
            <Link to="/dashboard/payments" className="text-sm font-semibold text-khata">All payments</Link>
          </div>
          <table className="table mt-2">
            <thead><tr><th>When</th><th>Seller</th><th>Description</th><th className="r">Amount</th><th className="r">Seller gets</th><th className="r">Commission</th></tr></thead>
            <tbody>
              {data.payments.items.slice(0, 6).map((p) => (
                <tr key={p.id}>
                  <td className="whitespace-nowrap text-ink-soft">{when(p.createdAt)}</td>
                  <td>{names.get(p.sellerId) ?? p.sellerId.slice(0, 8)}</td>
                  <td className="text-ink-soft">{p.description ?? ""}</td>
                  <td className="num r font-semibold">{money(p.amount, p.currency)}</td>
                  <td className="num r">{money(p.sellerAmount, p.currency)}</td>
                  <td className="num r">{money(p.commissionAmount, p.currency)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </section>
      )}
    </>
  );
}

function Empty() {
  return (
    <div className="mt-4 rounded-md border border-dashed border-rule px-5 py-10 text-center">
      <p className="font-medium">No payments yet</p>
      <p className="mt-1 text-sm text-ink-soft">Add a seller, then take a payment from the Payments page, the test storefront or the API.</p>
      <div className="mt-4 flex justify-center gap-3">
        <Link to="/dashboard/sellers" className="btn btn-quiet">Add a seller</Link>
        <Link to="/tutorhub" className="btn btn-primary">Open test storefront</Link>
      </div>
    </div>
  );
}
