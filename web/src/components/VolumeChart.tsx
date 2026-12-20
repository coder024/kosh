import { useMemo, useState } from "react";
import type { Payment } from "../lib/api";
import { money } from "../lib/format";

/**
 * Daily payment volume for the last 14 days, one series, so no legend.
 * Bars: thin, 4px rounded tops anchored to the baseline, 2px gaps. Hover any day for the exact figure.
 */
export function VolumeChart({ payments, currency = "INR" }: { payments: Payment[]; currency?: string }) {
  const days = useMemo(() => {
    const out: { key: string; label: string; total: number; count: number }[] = [];
    const today = new Date();
    for (let i = 13; i >= 0; i--) {
      const d = new Date(today);
      d.setDate(today.getDate() - i);
      out.push({ key: d.toDateString(), label: d.toLocaleDateString("en-IN", { day: "numeric", month: "short" }), total: 0, count: 0 });
    }
    const index = new Map(out.map((d, i) => [d.key, i]));
    for (const p of payments) {
      if (p.currency !== currency) continue;
      const i = index.get(new Date(p.createdAt).toDateString());
      if (i !== undefined) { out[i].total += p.amount; out[i].count += 1; }
    }
    return out;
  }, [payments, currency]);

  const [hover, setHover] = useState<number | null>(null);
  const W = 1000, H = 220, padL = 8, padB = 26, padT = 12;
  const max = Math.max(...days.map((d) => d.total), 1);
  const slot = (W - padL) / days.length;
  const barW = Math.min(36, slot - 12);
  const y = (v: number) => H - padB - (v / max) * (H - padB - padT);

  return (
    <div className="relative">
      <svg viewBox={`0 0 ${W} ${H}`} className="w-full" role="img" aria-label={`Daily payment volume in ${currency}, last 14 days`}>
        <line x1={padL} x2={W} y1={H - padB} y2={H - padB} stroke="var(--color-rule)" />
        {days.map((d, i) => {
          const x = padL + i * slot + (slot - barW) / 2;
          const top = y(d.total);
          return (
            <g key={d.key} onMouseEnter={() => setHover(i)} onMouseLeave={() => setHover(null)}>
              <rect x={padL + i * slot} y={padT} width={slot} height={H - padB - padT} fill="transparent" />
              {d.total > 0 && (
                <path
                  d={`M${x},${H - padB} V${top + 4} Q${x},${top} ${x + 4},${top} H${x + barW - 4} Q${x + barW},${top} ${x + barW},${top + 4} V${H - padB} Z`}
                  fill="var(--color-bar)" opacity={hover === null || hover === i ? 1 : 0.45}
                />
              )}
              {(i % 2 === 1 || days.length <= 7) && (
                <text x={padL + i * slot + slot / 2} y={H - 6} textAnchor="middle" fontSize="12" fill="var(--color-ink-faint)">{d.label}</text>
              )}
            </g>
          );
        })}
      </svg>
      {hover !== null && (
        <div className="pointer-events-none absolute top-0 rounded-md border border-rule bg-sheet px-3 py-2 text-sm shadow-sm"
             style={{ left: `clamp(0px, calc(${((padL + hover * slot + slot / 2) / W) * 100}% - 70px), calc(100% - 150px))` }}>
          <div className="font-semibold">{days[hover].label}</div>
          <div className="num">{money(days[hover].total, currency)}</div>
          <div className="text-ink-soft">{days[hover].count} payment{days[hover].count === 1 ? "" : "s"}</div>
        </div>
      )}
    </div>
  );
}
