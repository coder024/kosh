import { useEffect, useRef, useState } from "react";
import { CircleCheck } from "lucide-react";
import { money } from "../lib/format";

/**
 * The landing page's centrepiece: one real double-entry journal entry, written on a
 * ruled ledger sheet. Change the amount or the commission and watch both columns move
 * together. The maths matches the API exactly: commission rounds down to the paisa.
 */
export function JournalEntry() {
  const [rupees, setRupees] = useState("1000");
  const [bps, setBps] = useState(1500);

  const amount = Math.max(0, Math.round((parseFloat(rupees) || 0) * 100));
  const commission = Math.floor((amount * bps) / 10000);
  const seller = amount - commission;

  const rows = [
    { account: "Customer funds", note: "", dr: amount, cr: null },
    { account: "Payable to Asha Verma", note: "", dr: null, cr: seller },
    { account: "TutorHub revenue", note: `${(bps / 100).toLocaleString("en-IN")}%`, dr: null, cr: commission },
  ];

  return (
    <figure className="sheet overflow-hidden shadow-[0_1px_0_var(--color-rule),0_20px_40px_-24px_rgba(20,33,61,.35)]">
      <div className="flex flex-wrap items-end gap-4 border-b border-rule px-5 py-4">
        <label className="field w-40">
          Student pays
          <span className="relative">
            <span className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 text-ink-soft">₹</span>
            <input
              inputMode="decimal"
              className="num w-full pl-7!"
              value={rupees}
              onChange={(e) => setRupees(e.target.value.replace(/[^\d.]/g, ""))}
              aria-describedby="je-caption"
            />
          </span>
        </label>
        <label className="field min-w-48 flex-1">
          <span className="flex justify-between">
            Commission <span className="num text-ink-soft">{(bps / 100).toFixed(2)}%</span>
          </span>
          <input type="range" min={0} max={3000} step={25} value={bps} onChange={(e) => setBps(+e.target.value)}
                 className="h-2.5! border-0! p-0! accent-khata" />
        </label>
      </div>

      <table className="ruled w-full text-[0.9375rem]" style={{ boxShadow: "inset 3px 0 0 var(--color-khata)" }}>
        <thead>
          <tr className="h-10 text-left text-sm text-ink-soft">
            <th className="pl-5 font-semibold">Account</th>
            <th className="w-32 pr-4 text-right font-semibold">Debit</th>
            <th className="w-32 pr-5 text-right font-semibold">Credit</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((r) => (
            <tr key={r.account} className="h-10">
              <td className="whitespace-nowrap pl-5">
                <span className="font-medium">{r.account}</span>
                {r.note && <span className="ml-2 text-sm text-ink-faint">{r.note}</span>}
              </td>
              <Cell value={r.dr} className="pr-4" />
              <Cell value={r.cr} className="pr-5" />
            </tr>
          ))}
          <tr className="h-10 font-bold">
            <td className="pl-5">Total</td>
            <td className="num pr-4 text-right" style={{ borderTop: "2px solid var(--color-ink)" }}>{money(amount)}</td>
            <td className="num pr-5 text-right" style={{ borderTop: "2px solid var(--color-ink)" }}>{money(seller + commission)}</td>
          </tr>
        </tbody>
      </table>

      <figcaption id="je-caption" className="flex items-center gap-2 border-t border-rule px-5 py-3 text-sm">
        <CircleCheck className="size-4 text-ok" aria-hidden />
        <span><strong className="text-ok">Balanced.</strong> Debits equal credits, so no money appears or vanishes. Postgres refuses any entry where they don't.</span>
      </figcaption>
    </figure>
  );
}

function Cell({ value, className }: { value: number | null; className: string }) {
  const ref = useRef<HTMLTableCellElement>(null);
  const prev = useRef(value);
  useEffect(() => {
    if (prev.current !== value && ref.current) {
      ref.current.animate([{ backgroundColor: "rgba(163,18,43,.12)" }, { backgroundColor: "transparent" }], { duration: 500 });
    }
    prev.current = value;
  }, [value]);
  return (
    <td ref={ref} className={`num text-right ${className}`}>
      {value === null ? "" : money(value)}
    </td>
  );
}
