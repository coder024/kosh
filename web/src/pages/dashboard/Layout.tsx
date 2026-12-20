import { useCallback, useState } from "react";
import { NavLink, Outlet, useNavigate } from "react-router";
import { Activity, BookOpen, Code2, HandCoins, Landmark, LayoutDashboard, LogOut, MessageCircleQuestion, ReceiptIndianRupee, Scale, Store, Users } from "lucide-react";
import { Wordmark } from "../../components/Wordmark";
import { useSession } from "../../lib/session";
import { percent } from "../../lib/format";
import { AssistantPanel } from "../../components/Assistant";

const nav = [
  { to: "/dashboard", label: "Overview", icon: LayoutDashboard, end: true },
  { to: "/dashboard/payments", label: "Payments", icon: ReceiptIndianRupee },
  { to: "/dashboard/sellers", label: "Sellers", icon: Users },
  { to: "/dashboard/payouts", label: "Payouts", icon: Landmark },
  { to: "/dashboard/advances", label: "Advances", icon: HandCoins },
  { to: "/dashboard/ledger", label: "Ledger", icon: BookOpen },
  { to: "/dashboard/reconciliation", label: "Reconciliation", icon: Scale },
  { to: "/dashboard/events", label: "Events", icon: Activity },
  { to: "/dashboard/developers", label: "Developers", icon: Code2 },
];

export function DashboardLayout() {
  const { me, signOut } = useSession();
  const navigate = useNavigate();
  const m = me!.merchant!;
  const [askOpen, setAskOpen] = useState(false);
  const closeAsk = useCallback(() => setAskOpen(false), []);

  return (
    <div className="min-h-screen md:grid md:grid-cols-[15rem_1fr]">
      <aside className="border-b border-rule bg-sheet md:sticky md:top-0 md:h-screen md:border-b-0 md:border-r">
        <div className="flex items-center justify-between px-5 py-5 md:block">
          <Wordmark to="/dashboard" />
          <div className="mt-0 text-sm md:mt-6">
            <div className="font-semibold">{m.name}</div>
            <div className="text-ink-faint">{percent(m.commissionBps)} commission</div>
          </div>
        </div>
        <nav className="flex gap-1 overflow-x-auto px-3 pb-3 md:block md:space-y-0.5 md:pb-0" aria-label="Dashboard">
          {nav.map(({ to, label, icon: Icon, end }) => (
            <NavLink key={to} to={to} end={end}
              className={({ isActive }) =>
                `flex items-center gap-3 rounded-md px-3 py-2 text-[0.9375rem] font-medium ${isActive ? "bg-khata/8 text-khata" : "text-ink-soft hover:bg-rule-soft hover:text-ink"}`}>
              <Icon className="size-4" aria-hidden /> {label}
            </NavLink>
          ))}
          <NavLink to="/tutorhub" className="flex items-center gap-3 rounded-md px-3 py-2 text-[0.9375rem] font-medium text-ink-soft hover:bg-rule-soft hover:text-ink">
            <Store className="size-4" aria-hidden /> Test storefront
          </NavLink>
        </nav>
        <div className="flex items-center justify-between px-3 pb-3 md:absolute md:bottom-5 md:block md:w-60 md:pb-0">
          <div className="hidden truncate px-3 pb-2 text-sm text-ink-faint md:block">{me!.email}</div>
          <button onClick={() => { signOut(); navigate("/"); }}
                  className="flex w-full items-center gap-3 rounded-md px-3 py-2 text-[0.9375rem] font-medium text-ink-soft hover:bg-rule-soft hover:text-ink">
            <LogOut className="size-4" aria-hidden /> Sign out
          </button>
        </div>
      </aside>
      <main className={`min-w-0 px-5 py-8 md:px-10 ${askOpen ? "xl:pr-[26rem]" : ""}`}>
        <Outlet />
      </main>
      {!askOpen && (
        <button onClick={() => setAskOpen(true)} aria-controls="munim-panel" aria-expanded={askOpen}
                className="btn btn-primary fixed bottom-5 right-5 z-30 h-11 gap-2 rounded-full px-4 shadow-[0_6px_20px_-6px_rgb(163_18_43/0.55)]">
          <MessageCircleQuestion className="size-5" aria-hidden /> Ask Munim
        </button>
      )}
      <AssistantPanel open={askOpen} onClose={closeAsk} />
    </div>
  );
}

export function PageTitle({ title, children }: { title: string; children?: React.ReactNode }) {
  return (
    <div className="mb-6 flex flex-wrap items-end justify-between gap-4">
      <h1 className="text-2xl font-bold tracking-tight">{title}</h1>
      {children}
    </div>
  );
}
