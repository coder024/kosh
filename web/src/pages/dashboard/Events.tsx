import { useState } from "react";
import { CircleCheck, Clock } from "lucide-react";
import { api } from "../../lib/api";
import { when } from "../../lib/format";
import { ErrorNote } from "../../components/ErrorNote";
import { PageTitle } from "./Layout";
import { useLoad } from "./useLoad";

const types = ["", "payment.succeeded", "refund.created", "payout.created", "payout.paid", "payout.failed", "advance.disbursed", "advance.repaid", "reconciliation.completed"];

export function Events() {
  const [type, setType] = useState("");
  const [open, setOpen] = useState<number | null>(null);
  const feed = useLoad(async () => {
    // newest 100: walk the feed forward and keep the tail
    let after = 0, items: Awaited<ReturnType<typeof api.events>>["items"] = [];
    for (let i = 0; i < 20; i++) {
      const page = await api.events(after, type || undefined);
      items = items.concat(page.items).slice(-100);
      if (page.items.length < 100) break;
      after = page.nextAfter;
    }
    return items.reverse();
  }, [type]);

  return (
    <>
      <PageTitle title="Events">
        <div className="flex items-end gap-2">
          <label className="field">Type
            <select value={type} onChange={(e) => setType(e.target.value)}>
              {types.map((t) => <option key={t} value={t}>{t || "All events"}</option>)}
            </select>
          </label>
          <button className="btn btn-quiet" onClick={feed.reload}>Refresh</button>
        </div>
      </PageTitle>
      <p className="-mt-3 mb-6 max-w-[44rem] text-ink-soft">
        Every change Kosh makes is recorded as an event in the same database transaction, then delivered to Kafka (when it's connected).
        Poll <code className="rounded bg-rule-soft px-1">GET /v1/events?after=…</code> to sync your own systems.
      </p>
      <ErrorNote error={feed.error} />
      <section className="sheet overflow-x-auto">
        <table className="table">
          <thead><tr><th>#</th><th>When</th><th>Type</th><th>Delivery</th><th>Details</th></tr></thead>
          <tbody>
            {feed.data?.map((e) => (
              <tr key={e.sequence} className="align-top">
                <td className="num text-ink-faint">{e.sequence}</td>
                <td className="whitespace-nowrap text-ink-soft">{when(e.event.createdAt)}</td>
                <td className="num font-semibold">{e.type}</td>
                <td>{e.delivered
                  ? <span className="inline-flex items-center gap-1 text-ok"><CircleCheck className="size-3.5" aria-hidden /> Delivered</span>
                  : <span className="inline-flex items-center gap-1 text-ink-soft"><Clock className="size-3.5" aria-hidden /> Waiting</span>}</td>
                <td>
                  <button className="text-sm font-semibold text-khata" onClick={() => setOpen(open === e.sequence ? null : e.sequence)} aria-expanded={open === e.sequence}>
                    {open === e.sequence ? "Hide" : "Show"} JSON
                  </button>
                  {open === e.sequence && <pre className="mt-2 max-w-2xl overflow-x-auto rounded-md bg-ink p-3 text-[0.75rem] text-[#dfe6f2]">{JSON.stringify(e.event, null, 2)}</pre>}
                </td>
              </tr>
            ))}
            {feed.data?.length === 0 && <tr><td colSpan={5} className="py-8! text-center text-ink-soft">No events yet. Take a payment and it appears here.</td></tr>}
          </tbody>
        </table>
      </section>
    </>
  );
}
