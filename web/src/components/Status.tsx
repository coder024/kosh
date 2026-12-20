import { CircleAlert, CircleCheck, CircleDashed, CircleX, Clock, Undo2 } from "lucide-react";

/** Status always shows as icon + words, never colour alone. */
const styles: Record<string, { cls: string; icon: typeof CircleCheck; label?: string }> = {
  SUCCEEDED: { cls: "text-ok", icon: CircleCheck, label: "Succeeded" },
  PARTIALLY_REFUNDED: { cls: "text-ink-soft", icon: Undo2, label: "Partly refunded" },
  REFUNDED: { cls: "text-ink-soft", icon: Undo2, label: "Refunded" },
  PROCESSING: { cls: "text-bar", icon: Clock, label: "Processing" },
  PAID: { cls: "text-ok", icon: CircleCheck, label: "Paid" },
  FAILED: { cls: "text-bad", icon: CircleX, label: "Failed" },
  APPLIED: { cls: "text-bar", icon: CircleDashed, label: "Applied" },
  APPROVED: { cls: "text-bar", icon: CircleCheck, label: "Approved" },
  REJECTED: { cls: "text-ink-soft", icon: CircleX, label: "Rejected" },
  DISBURSED: { cls: "text-khata", icon: Clock, label: "Being repaid" },
  REPAID: { cls: "text-ok", icon: CircleCheck, label: "Repaid" },
  CLEAN: { cls: "text-ok", icon: CircleCheck, label: "Clean" },
  DISCREPANCIES: { cls: "text-bad", icon: CircleAlert, label: "Discrepancies" },
};

export function Status({ value }: { value: string }) {
  const s = styles[value] ?? { cls: "text-ink-soft", icon: CircleDashed };
  const Icon = s.icon;
  return (
    <span className={`inline-flex items-center gap-1.5 whitespace-nowrap font-medium ${s.cls}`}>
      <Icon className="size-3.5" aria-hidden /> {s.label ?? value}
    </span>
  );
}
