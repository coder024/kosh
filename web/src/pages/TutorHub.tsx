import { useCallback, useEffect, useRef, useState } from "react";
import { Link } from "react-router";
import { CircleCheck, GraduationCap, RotateCcw, Send, Wifi, WifiOff } from "lucide-react";
import { api, type Account, type Payment, type Seller, type TrialLine } from "../lib/api";
import { money } from "../lib/format";
import { createDemoMarketplace, DEMO_TUTORS, useSession } from "../lib/session";
import { Wordmark } from "../components/Wordmark";
import { ErrorNote } from "../components/ErrorNote";

/*
  TutorHub is a pretend customer of Kosh: a tutoring marketplace. The left side is
  TutorHub's own app (its own look). The right side shows what happens inside Kosh
  for every booking: the API calls, the journal entry and the balances.
*/

type Tutor = Seller & { subject: string; rate: number; city: string };
type LogLine = { kind: "call" | "ok" | "replay" | "net" | "err"; text: string };
type EntryRow = [string, number | null, number | null];
type Entry = { title: string; rows: EntryRow[] };
type Snapshot = { accounts: Account[]; trial: TrialLine[] };

const TEAL = "#0f5e63";

export function TutorHub() {
  const { me, loading, signIn } = useSession();
  const [tutors, setTutors] = useState<Tutor[] | null>(null);
  const [snap, setSnap] = useState<Snapshot | null>(null);
  const [last, setLast] = useState<Payment | null>(null);
  const [entry, setEntry] = useState<Entry | null>(null);
  const [log, setLog] = useState<LogLine[]>([]);
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);

  const loadAll = useCallback(async () => {
    const [sellers, accounts, trial] = await Promise.all([api.sellers(0, 50), api.accounts(), api.trialBalance()]);
    setTutors(sellers.items.map((s) => {
      const meta = DEMO_TUTORS.find((t) => t.ref === s.externalRef);
      return { ...s, subject: meta?.subject ?? "Private tutor", rate: meta?.rate ?? 50000, city: meta?.city ?? "Online" };
    }).reverse());
    setSnap({ accounts, trial });
  }, []);

  useEffect(() => { if (me?.merchant) loadAll().catch(setError); }, [me, loadAll]);

  async function startDemo() {
    setBusy(true); setError(null);
    try { await signIn(await createDemoMarketplace()); } catch (e) { setError(e); } finally { setBusy(false); }
  }

  async function addDemoTutors() {
    setBusy(true); setError(null);
    try { for (const t of DEMO_TUTORS) await api.createSeller({ name: t.name, externalRef: t.ref }); await loadAll(); }
    catch (e) { setError(e); } finally { setBusy(false); }
  }

  async function book(tutor: Tutor, flaky: boolean) {
    const key = `booking-${Math.random().toString(36).slice(2, 8)}`;
    const body = { sellerId: tutor.id, amount: tutor.rate, currency: "INR", description: `${tutor.subject} with ${tutor.name}, 1 hour` };
    const lines: LogLine[] = [{ kind: "call", text: `TutorHub → Kosh: POST /v1/payments, Idempotency-Key ${key}, ${money(tutor.rate)}` }];
    setLog(lines); setBusy(true); setError(null);
    try {
      const first = await api.createPayment(key, body);
      if (flaky) {
        lines.push({ kind: "net", text: "The response is lost on the way back. TutorHub can't tell if the student was charged." });
        setLog([...lines]);
        await new Promise((r) => setTimeout(r, 900));
        lines.push({ kind: "call", text: `TutorHub retries with the same key ${key}` });
        setLog([...lines]);
        const retry = await api.createPayment(key, body);
        lines.push({ kind: "replay", text: `Kosh: 201, Idempotent-Replayed: ${retry.replayed}. Same payment ${retry.payment.id.slice(0, 8)}, so the student is charged once.` });
      } else {
        lines.push({ kind: "ok", text: `Kosh: 201 Created, payment ${first.payment.id.slice(0, 8)}. ${tutor.name} is owed ${money(first.payment.sellerAmount)}, TutorHub earns ${money(first.payment.commissionAmount)}.` });
      }
      setLog([...lines]);
      setLast(first.payment);
      setEntry({ title: "Journal entry for the booking", rows: [
        ["Customer funds", first.payment.amount, null],
        [`Payable to ${tutor.name}`, null, first.payment.sellerAmount],
        ["TutorHub revenue", null, first.payment.commissionAmount],
      ] });
      await loadAll();
    } catch (e) {
      lines.push({ kind: "err", text: "Kosh refused the payment." });
      setLog([...lines]); setError(e);
    } finally { setBusy(false); }
  }

  async function refundLast() {
    if (!last) return;
    const tutor = tutors?.find((t) => t.id === last.sellerId);
    const key = `cancel-${last.id.slice(0, 8)}`;
    const lines: LogLine[] = [{ kind: "call", text: `The student cancels. TutorHub → Kosh: POST /v1/payments/${last.id.slice(0, 8)}…/refunds, Idempotency-Key ${key}` }];
    setLog(lines); setBusy(true); setError(null);
    try {
      const r = await api.refund(last.id, key, undefined, "Class cancelled by student");
      lines.push({ kind: "ok", text: `Kosh: 201 Created. ${money(r.refund.amount)} back to the student: ${money(r.refund.sellerReversal)} from ${tutor?.name ?? "the tutor"}'s balance, ${money(r.refund.commissionReversal)} of TutorHub's commission.` });
      setLog([...lines]);
      setEntry({ title: "Journal entry for the refund", rows: [
        [`Payable to ${tutor?.name ?? "tutor"}`, r.refund.sellerReversal, null],
        ["TutorHub revenue", r.refund.commissionReversal, null],
        ["Customer funds", null, r.refund.amount],
      ] });
      setLast(r.payment);
      await loadAll();
    } catch (e) {
      lines.push({ kind: "err", text: "Kosh refused the refund." });
      setLog([...lines]); setError(e);
    } finally { setBusy(false); }
  }

  async function payTutors() {
    const lines: LogLine[] = [{ kind: "call", text: "TutorHub → Kosh: POST /v1/payouts/run (pay every tutor their balance)" }];
    setLog(lines); setBusy(true); setError(null);
    try {
      const sent = await api.runPayouts();
      const total = sent.reduce((s, p) => s + p.netAmount, 0);
      lines.push({ kind: "ok", text: sent.length === 0 ? "Kosh: nobody is owed more than the ₹100 minimum yet."
        : `Kosh: sent ${sent.length} payout${sent.length === 1 ? "" : "s"} (${money(total)}) to the bank. They show as in transit until the bank confirms, in a few seconds.` });
      setLog([...lines]);
      if (sent.length) setEntry({ title: "Journal entry for the payouts", rows: [
        ...sent.map((p): EntryRow => [`Payable to ${tutors?.find((t) => t.id === p.sellerId)?.name ?? "tutor"}`, p.grossAmount, null]),
        ["Payouts in transit", null, total],
      ] });
      await loadAll();
      setTimeout(() => { loadAll().catch(() => {}); }, 7000);
    } catch (e) { setError(e); } finally { setBusy(false); }
  }

  return (
    <div className="min-h-screen bg-page">
      <div className="flex items-center justify-between border-b border-rule bg-sheet px-5 py-3 text-sm">
        <span className="text-ink-soft">Live demo: a pretend tutoring marketplace running on Kosh. No real money moves.</span>
        <span className="flex items-center gap-4">
          {me?.merchant && <Link to="/dashboard" className="font-semibold text-khata">Open the Kosh dashboard</Link>}
          <Wordmark />
        </span>
      </div>

      <div className="mx-auto grid max-w-7xl gap-6 px-5 py-8 lg:grid-cols-[1.15fr_1fr]">
        {/* ---------------- TutorHub's own app ---------------- */}
        <section className="overflow-hidden rounded-2xl border border-rule bg-white shadow-sm">
          <header className="flex items-center gap-2 px-6 py-4 text-white" style={{ background: TEAL }}>
            <GraduationCap className="size-6" aria-hidden />
            <span className="text-lg font-bold">TutorHub</span>
            <span className="ml-auto text-sm opacity-80">Find a tutor near you</span>
          </header>
          <div className="p-6">
            {loading ? <p className="text-ink-soft">Loading…</p>
              : !me?.merchant ? (
                <div className="py-8">
                  <h1 className="text-2xl font-bold">Book a class and watch the money move</h1>
                  <p className="mt-2 max-w-[34rem] leading-relaxed text-ink-soft">
                    Starting the demo creates a fresh TutorHub account on Kosh with three tutors. Each booking is a real API call,
                    and the panel on the right shows the ledger entry Kosh writes for it.
                  </p>
                  <button className="btn mt-6 text-white" style={{ background: TEAL }} onClick={startDemo} disabled={busy}>
                    {busy ? "Setting up TutorHub…" : "Start the demo"}
                  </button>
                  <div className="mt-4"><ErrorNote error={error} /></div>
                </div>
              ) : tutors === null ? <p className="text-ink-soft">Loading tutors…</p>
              : tutors.length === 0 ? (
                <div className="py-8">
                  <p className="font-medium">This marketplace has no tutors yet.</p>
                  <button className="btn mt-4 text-white" style={{ background: TEAL }} onClick={addDemoTutors} disabled={busy}>Add three demo tutors</button>
                </div>
              ) : (
                <>
                  <h1 className="text-2xl font-bold">Tutors available today</h1>
                  <ul className="mt-5 grid gap-4">
                    {tutors.map((t) => <TutorRow key={t.id} tutor={t} busy={busy} onBook={book} />)}
                  </ul>
                  <div className="mt-4"><ErrorNote error={error} /></div>
                </>
              )}
          </div>
        </section>

        {/* ---------------- Inside Kosh ---------------- */}
        <section aria-live="polite" className="grid content-start gap-4">
          <h2 className="text-lg font-bold">Inside Kosh</h2>
          <div className="sheet p-4">
            <h3 className="text-sm font-semibold text-ink-soft">API calls</h3>
            {log.length === 0
              ? <p className="mt-2 text-sm text-ink-soft">Book a class to see TutorHub's request and Kosh's answer.</p>
              : <ol className="mt-2 space-y-2 text-sm">{log.map((l, i) => <LogRow key={i} line={l} />)}</ol>}
          </div>

          <div className="sheet overflow-hidden">
            <h3 className="px-4 pt-4 text-sm font-semibold text-ink-soft">{entry?.title ?? "Journal entry"}</h3>
            {entry ? <EntryTable rows={entry.rows} /> : <p className="px-4 pb-4 pt-2 text-sm text-ink-soft">No bookings yet.</p>}
            {me?.merchant && (
              <div className="flex flex-wrap gap-2 border-t border-rule px-4 py-3">
                <button className="btn btn-quiet h-9!" disabled={busy || !last || last.status === "REFUNDED"} onClick={refundLast}>Student cancels: refund the last booking</button>
                <button className="btn btn-quiet h-9!" disabled={busy} onClick={payTutors}>Pay the tutors now</button>
              </div>
            )}
          </div>

          {snap && <Balances snap={snap} tutors={tutors ?? []} />}
        </section>
      </div>
    </div>
  );
}

function TutorRow({ tutor, busy, onBook }: { tutor: Tutor; busy: boolean; onBook: (t: Tutor, flaky: boolean) => void }) {
  const [flaky, setFlaky] = useState(false);
  const initials = tutor.name.split(" ").map((p) => p[0]).join("").slice(0, 2);
  return (
    <li className="rounded-xl border border-rule p-4">
      <div className="flex flex-wrap items-center gap-4">
        <span className="grid size-12 place-items-center rounded-full text-lg font-bold text-white" style={{ background: TEAL }} aria-hidden>{initials}</span>
        <div className="min-w-0 flex-1">
          <div className="font-semibold">{tutor.name}</div>
          <div className="text-sm text-ink-soft">{tutor.subject}, {tutor.city}</div>
        </div>
        <div className="text-right">
          <div className="num text-lg font-bold">{money(tutor.rate)}</div>
          <div className="text-sm text-ink-faint">per hour</div>
        </div>
      </div>
      <div className="mt-4 flex flex-wrap items-center justify-between gap-3">
        <label className="flex items-center gap-2 text-sm text-ink-soft">
          <input type="checkbox" checked={flaky} onChange={(e) => setFlaky(e.target.checked)} className="size-4" style={{ accentColor: TEAL }} />
          Simulate a dropped response, so the app retries
        </label>
        <button className="btn text-white" style={{ background: TEAL }} disabled={busy} onClick={() => onBook(tutor, flaky)}>
          Book and pay {money(tutor.rate)}
        </button>
      </div>
    </li>
  );
}

function LogRow({ line }: { line: LogLine }) {
  const icon = {
    call: <Send className="size-4 text-ink-soft" />,
    ok: <CircleCheck className="size-4 text-ok" />,
    replay: <RotateCcw className="size-4 text-ok" />,
    net: <WifiOff className="size-4 text-bad" />,
    err: <Wifi className="size-4 text-bad" />,
  }[line.kind];
  return <li className="flex gap-2"><span className="mt-0.5 shrink-0" aria-hidden>{icon}</span><span>{line.text}</span></li>;
}

function EntryTable({ rows }: { rows: EntryRow[] }) {
  return (
    <table className="ruled mt-2 w-full text-sm" style={{ boxShadow: "inset 3px 0 0 var(--color-khata)" }}>
      <thead><tr className="h-10 text-left text-ink-soft"><th className="pl-4 font-semibold">Account</th><th className="pr-3 text-right font-semibold">Debit</th><th className="pr-4 text-right font-semibold">Credit</th></tr></thead>
      <tbody>
        {rows.filter(([, d, c]) => (d ?? c ?? 0) > 0).map(([a, d, c]) => (
          <tr key={a} className="h-10">
            <td className="pl-4">{a}</td>
            <td className="num pr-3 text-right">{d !== null ? money(d) : ""}</td>
            <td className="num pr-4 text-right">{c !== null ? money(c) : ""}</td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}

function Balances({ snap, tutors }: { snap: Snapshot; tutors: Tutor[] }) {
  const inr = snap.accounts.filter((a) => a.currency === "INR");
  const trial = snap.trial.find((t) => t.currency === "INR");
  const rows: [string, number][] = [
    ["Money at the bank", inr.find((a) => a.type === "CUSTOMER_FUNDS")?.balance ?? 0],
    ["Payouts in transit", inr.find((a) => a.type === "PAYOUTS_IN_TRANSIT")?.balance ?? 0],
    ["TutorHub revenue", inr.find((a) => a.type === "PLATFORM_REVENUE")?.balance ?? 0],
    ...tutors.map((t): [string, number] => [`Owed to ${t.name}`, inr.find((a) => a.sellerId === t.id)?.balance ?? 0]),
  ];
  return (
    <div className="sheet p-4">
      <h3 className="text-sm font-semibold text-ink-soft">Balances</h3>
      <dl className="mt-2 divide-y divide-rule-soft text-sm">
        {rows.map(([k, v]) => <BalanceRow key={k} label={k} value={v} />)}
      </dl>
      {trial && (
        <p className={`mt-3 flex items-center gap-2 text-sm font-semibold ${trial.balanced ? "text-ok" : "text-bad"}`}>
          <CircleCheck className="size-4" aria-hidden />
          {trial.balanced ? "Books balance" : "Books out of balance"}: <span className="num font-normal text-ink-soft">{money(trial.totalDebits)} debits, {money(trial.totalCredits)} credits</span>
        </p>
      )}
    </div>
  );
}

function BalanceRow({ label, value }: { label: string; value: number }) {
  const ref = useRef<HTMLElement>(null);
  const prev = useRef(value);
  useEffect(() => {
    if (prev.current !== value && ref.current) {
      ref.current.animate([{ backgroundColor: "rgba(29,107,76,.18)" }, { backgroundColor: "transparent" }], { duration: 900 });
    }
    prev.current = value;
  }, [value]);
  return (
    <div className="flex justify-between gap-3 py-2">
      <dt>{label}</dt>
      <dd ref={ref} className="num rounded px-1 font-semibold">{money(value)}</dd>
    </div>
  );
}
