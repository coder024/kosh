import { useState, type FormEvent } from "react";
import { api, type Schedule } from "../../lib/api";
import { money, when } from "../../lib/format";
import { ErrorNote } from "../../components/ErrorNote";
import { Status } from "../../components/Status";
import { PageTitle } from "./Layout";
import { useLoad } from "./useLoad";

export function Payouts() {
  const sellers = useLoad(() => api.sellers(0, 200));
  const payouts = useLoad(() => api.payouts(0, 50));
  const schedule = useLoad(() => api.schedule());
  const [error, setError] = useState<unknown>(null);
  const [note, setNote] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const names = new Map((sellers.data?.items ?? []).map((s) => [s.id, s.name]));

  async function runNow() {
    setBusy(true); setError(null); setNote(null);
    try {
      const created = await api.runPayouts();
      setNote(created.length === 0 ? "Nobody is owed more than the minimum right now." : `Sent ${created.length} payout${created.length === 1 ? "" : "s"} to the bank. They settle in a few seconds.`);
      payouts.reload();
      setTimeout(payouts.reload, 7000);
    } catch (e) { setError(e); } finally { setBusy(false); }
  }

  return (
    <>
      <PageTitle title="Payouts">
        <div className="flex gap-2">
          <button className="btn btn-quiet" onClick={payouts.reload}>Refresh</button>
          <button className="btn btn-primary" onClick={runNow} disabled={busy}>{busy ? "Sending…" : "Pay out everyone now"}</button>
        </div>
      </PageTitle>
      {note && <p className="mb-4 text-sm text-ink-soft" role="status">{note}</p>}
      <ErrorNote error={error} />

      {schedule.data && <ScheduleForm schedule={schedule.data} onSaved={schedule.reload} />}

      <section className="sheet mt-6 overflow-x-auto">
        <h2 className="px-5 pt-4 font-semibold">Recent payouts</h2>
        <p className="px-5 text-sm text-ink-soft">A payout sends a seller's whole balance. If they have an advance, part of it repays the advance first.</p>
        <table className="table mt-2">
          <thead><tr><th>Sent</th><th>Seller</th><th>Status</th><th>Bank reference</th><th className="r">Owed</th><th className="r">Advance repayment</th><th className="r">To bank</th></tr></thead>
          <tbody>
            {payouts.data?.items.map((p) => (
              <tr key={p.id}>
                <td className="whitespace-nowrap text-ink-soft">{when(p.createdAt)}<div className="text-xs text-ink-faint">{p.trigger === "SCHEDULED" ? "Scheduled" : "Manual"}</div></td>
                <td>{names.get(p.sellerId) ?? p.sellerId.slice(0, 8)}</td>
                <td><Status value={p.status} />{p.failureReason && <div className="text-xs text-bad">{p.failureReason}</div>}</td>
                <td className="num text-ink-soft">{p.bankReference ?? ""}</td>
                <td className="num r">{money(p.grossAmount, p.currency)}</td>
                <td className="num r">{p.advanceRepayment ? money(p.advanceRepayment, p.currency) : ""}</td>
                <td className="num r font-semibold">{money(p.netAmount, p.currency)}</td>
              </tr>
            ))}
            {payouts.data?.items.length === 0 && <tr><td colSpan={7} className="py-8! text-center text-ink-soft">No payouts yet. Sellers are paid on your schedule, or when you click “Pay out everyone now”.</td></tr>}
          </tbody>
        </table>
      </section>
    </>
  );
}

function ScheduleForm({ schedule, onSaved }: { schedule: Schedule; onSaved: () => void }) {
  const [error, setError] = useState<unknown>(null);
  const [saved, setSaved] = useState(false);

  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    setError(null); setSaved(false);
    try {
      await api.setSchedule(String(f.get("frequency")), Math.round(parseFloat(String(f.get("minimum"))) * 100));
      setSaved(true); onSaved();
    } catch (err) { setError(err); }
  }

  return (
    <section className="sheet p-5">
      <h2 className="font-semibold">Payout schedule</h2>
      <form onSubmit={submit} className="mt-4 flex flex-wrap items-end gap-4">
        <label className="field w-48">How often
          <select name="frequency" defaultValue={schedule.frequency}>
            <option value="DAILY">Every day, 10:00 IST</option>
            <option value="WEEKLY">Every Monday, 10:00 IST</option>
            <option value="MANUAL">Only when I click</option>
          </select>
        </label>
        <label className="field w-40">Minimum payout (₹)
          <input name="minimum" type="number" min="1" step="1" defaultValue={schedule.minimumAmount / 100} className="num" />
        </label>
        <button className="btn btn-quiet">Save schedule</button>
        {saved && <span className="text-sm text-ok" role="status">Saved</span>}
      </form>
      <p className="mt-3 text-sm text-ink-soft">
        {schedule.nextRunAt ? <>Next run {when(schedule.nextRunAt)}.</> : <>No automatic runs.</>}
        {schedule.lastRunAt && <> Last run {when(schedule.lastRunAt)}.</>}
      </p>
      <div className="mt-2"><ErrorNote error={error} /></div>
    </section>
  );
}
