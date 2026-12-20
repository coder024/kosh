import { useState } from "react";
import { Download, Upload } from "lucide-react";
import { api, tokenStore, type ReconRun } from "../../lib/api";
import { money, when } from "../../lib/format";
import { ErrorNote } from "../../components/ErrorNote";
import { Status } from "../../components/Status";
import { PageTitle } from "./Layout";
import { useLoad } from "./useLoad";

const kindLabel = { AMOUNT_MISMATCH: "Amount differs", MISSING_IN_BANK: "Missing from bank", UNEXPECTED_IN_BANK: "Not in Kosh" };

export function Reconciliation() {
  const runs = useLoad(() => api.reconciliations());
  const [selected, setSelected] = useState<string | null>(null);
  const [simulate, setSimulate] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);

  async function run() {
    setBusy(true); setError(null);
    try { const r = await api.reconcile(simulate); setSelected(r.id); runs.reload(); } catch (e) { setError(e); } finally { setBusy(false); }
  }

  async function download() {
    const res = await fetch("/v1/bank/statement.csv", { headers: { Authorization: `Bearer ${tokenStore.get()}` } });
    const url = URL.createObjectURL(await res.blob());
    const a = document.createElement("a");
    a.href = url; a.download = "bank-statement.csv"; a.click();
    URL.revokeObjectURL(url);
  }

  async function upload(file: File | undefined) {
    if (!file) return;
    setBusy(true); setError(null);
    try { const r = await api.reconcileCsv(await file.text()); setSelected(r.id); runs.reload(); } catch (e) { setError(e); } finally { setBusy(false); }
  }

  const current = runs.data?.find((r) => r.id === selected) ?? runs.data?.[0];

  return (
    <>
      <PageTitle title="Reconciliation" />
      <p className="-mt-3 mb-6 max-w-[44rem] text-ink-soft">
        Compares every payment, refund, payout and advance Kosh recorded in the last 7 days with your bank statement, line by line.
        Kosh also runs this every night for the previous day.
      </p>
      <section className="sheet flex flex-wrap items-center gap-4 p-5">
        <button className="btn btn-primary" onClick={run} disabled={busy}>{busy ? "Checking…" : "Reconcile with bank feed"}</button>
        <label className="flex items-center gap-2 text-sm">
          <input type="checkbox" checked={simulate} onChange={(e) => setSimulate(e.target.checked)} className="size-4 accent-khata" />
          Simulate a messy statement (one line missing, one amount off, one unknown transfer)
        </label>
        <span className="ml-auto flex gap-2">
          <button className="btn btn-quiet" onClick={download}><Download className="size-4" aria-hidden /> Statement CSV</button>
          <label className="btn btn-quiet cursor-pointer">
            <Upload className="size-4" aria-hidden /> Upload statement
            <input type="file" accept=".csv,text/csv" className="sr-only" onChange={(e) => upload(e.target.files?.[0])} />
          </label>
        </span>
      </section>
      <div className="mt-3"><ErrorNote error={error} /></div>

      <div className="mt-6 grid gap-6 xl:grid-cols-[20rem_1fr]">
        <section className="sheet">
          <h2 className="px-5 pt-4 font-semibold">Runs</h2>
          <ul className="mt-2 pb-2">
            {runs.data?.map((r) => (
              <li key={r.id}>
                <button onClick={() => setSelected(r.id)} aria-current={current?.id === r.id}
                        className={`flex w-full items-center justify-between gap-3 px-5 py-2.5 text-left text-sm ${current?.id === r.id ? "bg-khata/5" : "hover:bg-rule-soft"}`}>
                  <span>{when(r.createdAt)} <span className="text-ink-faint">{r.source === "UPLOAD" ? "upload" : r.source === "SCHEDULED" ? "nightly" : "bank feed"}</span></span>
                  <Status value={r.status} />
                </button>
              </li>
            ))}
            {runs.data?.length === 0 && <li className="px-5 py-3 text-sm text-ink-soft">No runs yet.</li>}
          </ul>
        </section>
        {current && <RunDetail run={current} />}
      </div>
    </>
  );
}

function RunDetail({ run }: { run: ReconRun }) {
  const figures: [string, number][] = [["Matched", run.matched], ["Amount differs", run.amountMismatches], ["Missing from bank", run.missingInBank], ["Not in Kosh", run.unexpectedInBank]];
  return (
    <section className="sheet overflow-x-auto">
      <div className="px-5 pt-4">
        <h2 className="font-semibold">{run.from} to {run.to}</h2>
        <dl className="mt-3 flex flex-wrap gap-x-8 gap-y-2">
          {figures.map(([k, v]) => <div key={k}><dt className="text-sm text-ink-soft">{k}</dt><dd className="num text-xl font-bold">{v}</dd></div>)}
        </dl>
      </div>
      {run.discrepancies.length === 0
        ? <p className="px-5 py-5 text-sm text-ok">Every line matches. The books and the bank agree.</p>
        : (
          <table className="table mt-4">
            <thead><tr><th>Problem</th><th>Reference</th><th className="r">Kosh</th><th className="r">Bank</th><th>What it means</th></tr></thead>
            <tbody>
              {run.discrepancies.map((d, i) => (
                <tr key={i}>
                  <td className="font-semibold text-bad">{kindLabel[d.kind]}</td>
                  <td className="num">{d.reference}{d.recordType && <div className="text-xs text-ink-faint">{d.recordType.toLowerCase()}</div>}</td>
                  <td className="num r">{d.expectedAmount !== null ? money(d.expectedAmount, d.currency) : ""}</td>
                  <td className="num r">{d.bankAmount !== null ? money(d.bankAmount, d.currency) : ""}</td>
                  <td className="text-ink-soft">{d.note}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
    </section>
  );
}
