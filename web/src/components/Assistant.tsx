import { useEffect, useRef, useState } from "react";
import { Link } from "react-router";
import { ArrowUpRight, LoaderCircle, SendHorizontal, X } from "lucide-react";
import { api, type AssistantReply } from "../lib/api";

type Turn = { from: "you"; text: string } | { from: "munim"; reply: AssistantReply } | { from: "error"; text: string };

const STARTERS = [
  "How much money is at the bank?",
  "How many payments this week?",
  "When is the next payout?",
  "Any advance applications?",
];

/**
 * "Ask Munim": the right-hand assistant panel in the dashboard.
 * Quick questions are answered by Kosh from the merchant's own data; anything that needs an
 * investigation comes back with a link that opens the full Munim console with the question filled in.
 */
export function AssistantPanel({ open, onClose }: { open: boolean; onClose: () => void }) {
  const [turns, setTurns] = useState<Turn[]>([]);
  const [draft, setDraft] = useState("");
  const [busy, setBusy] = useState(false);
  const input = useRef<HTMLTextAreaElement>(null);
  const end = useRef<HTMLDivElement>(null);

  useEffect(() => { if (open) input.current?.focus(); }, [open]);
  useEffect(() => { end.current?.scrollIntoView({ block: "end" }); }, [turns, busy]);
  useEffect(() => {
    if (!open) return;
    const onKey = (e: KeyboardEvent) => { if (e.key === "Escape") onClose(); };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [open, onClose]);

  async function send(text: string) {
    const q = text.trim();
    if (!q || busy) return;
    setDraft("");
    setTurns((t) => [...t, { from: "you", text: q }]);
    setBusy(true);
    try {
      const reply = await api.ask(q);
      setTurns((t) => [...t, { from: "munim", reply }]);
    } catch (e) {
      setTurns((t) => [...t, { from: "error", text: e instanceof Error ? e.message : "Munim couldn't answer. Try again." }]);
    } finally {
      setBusy(false);
      input.current?.focus();
    }
  }

  return (
    <aside id="munim-panel" aria-label="Ask Munim" hidden={!open}
           className="fixed inset-y-0 right-0 z-40 flex w-full flex-col border-l border-rule bg-sheet shadow-[-8px_0_24px_-12px_rgb(20_33_61/0.18)] sm:w-[24rem]">
      <header className="flex items-start justify-between border-b border-rule px-5 py-4">
        <div>
          <div className="flex items-baseline gap-2">
            <span className="font-deva text-xl leading-none text-khata">मुनीम</span>
            <h2 className="text-base font-bold">Munim</h2>
          </div>
          <p className="mt-1 text-sm text-ink-faint">Answers from your account. Changes nothing.</p>
        </div>
        <button onClick={onClose} className="rounded-md p-1.5 text-ink-soft hover:bg-rule-soft hover:text-ink" aria-label="Close Munim">
          <X className="size-5" aria-hidden />
        </button>
      </header>

      <div className="flex-1 space-y-4 overflow-y-auto px-5 py-5" aria-live="polite">
        {turns.length === 0 && (
          <div>
            <p className="leading-relaxed text-ink-soft">
              Ask about balances, payments, payouts, advances or reconciliation. For a disputed charge,
              a bank statement or an incident, Munim opens a full investigation.
            </p>
            <div className="mt-4 flex flex-col items-start gap-2">
              {STARTERS.map((s) => (
                <button key={s} onClick={() => send(s)} className="rounded-full border border-rule px-3 py-1.5 text-left text-sm hover:border-khata hover:text-khata">
                  {s}
                </button>
              ))}
            </div>
          </div>
        )}

        {turns.map((t, i) => t.from === "you"
          ? <p key={i} className="ml-8 rounded-lg bg-page px-3.5 py-2.5 leading-relaxed">{t.text}</p>
          : t.from === "error"
            ? <p key={i} role="alert" className="text-sm text-bad">{t.text}</p>
            : <Answer key={i} reply={t.reply} onAsk={send} onNavigate={() => { if (window.innerWidth < 640) onClose(); }} />)}

        {busy && <LoaderCircle className="size-5 animate-spin text-ink-faint" aria-label="Munim is looking it up" />}
        <div ref={end} />
      </div>

      <form className="border-t border-rule p-3" onSubmit={(e) => { e.preventDefault(); send(draft); }}>
        <label htmlFor="munim-input" className="sr-only">Ask Munim</label>
        <div className="flex items-end gap-2 rounded-lg border border-rule bg-sheet px-3 py-2 focus-within:border-ink-faint">
          <textarea id="munim-input" ref={input} rows={1} maxLength={500} value={draft}
                    onChange={(e) => setDraft(e.target.value)}
                    onKeyDown={(e) => { if (e.key === "Enter" && !e.shiftKey) { e.preventDefault(); send(draft); } }}
                    placeholder="Ask about your account"
                    className="max-h-32 min-h-6 flex-1 resize-none bg-transparent leading-6 outline-none placeholder:text-ink-faint" />
          <button type="submit" disabled={busy || !draft.trim()} className="rounded-md p-1 text-khata disabled:text-ink-faint" aria-label="Send">
            <SendHorizontal className="size-5" aria-hidden />
          </button>
        </div>
      </form>
    </aside>
  );
}

function Answer({ reply, onAsk, onNavigate }: { reply: AssistantReply; onAsk: (q: string) => void; onNavigate: () => void }) {
  return (
    <div>
      <p className="leading-relaxed">{reply.text}</p>
      {reply.facts.length > 0 && (
        <dl className="mt-3 divide-y divide-rule-soft border-y border-rule">
          {reply.facts.map((f) => (
            <div key={f.label} className="flex justify-between gap-4 py-2 text-sm">
              <dt className="text-ink-soft">{f.label}</dt>
              <dd className="num text-right font-semibold">{f.value}</dd>
            </div>
          ))}
        </dl>
      )}
      {(reply.actions.length > 0 || reply.handoff) && (
        <div className="mt-3 flex flex-wrap gap-2">
          {reply.actions.map((a) => a.path.startsWith("?ask=")
            ? <button key={a.path} onClick={() => onAsk(a.label)} className="rounded-full border border-rule px-3 py-1.5 text-sm hover:border-khata hover:text-khata">{a.label}</button>
            : <Link key={a.path} to={a.path} onClick={onNavigate} className="btn btn-quiet h-8 px-3 text-sm">{a.label}</Link>)}
          {reply.handoff && (
            <a href={reply.handoff.url} target="_blank" rel="noopener" className="btn btn-primary h-8 gap-1.5 px-3 text-sm">
              {reply.handoff.label} <ArrowUpRight className="size-4" aria-hidden />
            </a>
          )}
        </div>
      )}
    </div>
  );
}
