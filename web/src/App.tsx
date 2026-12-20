import { BrowserRouter, Navigate, Route, Routes } from "react-router";
import { SessionProvider, useSession } from "./lib/session";
import { Landing } from "./pages/Landing";
import { SignIn, SignUp } from "./pages/Auth";
import { TutorHub } from "./pages/TutorHub";
import { DashboardLayout } from "./pages/dashboard/Layout";
import { Overview } from "./pages/dashboard/Overview";
import { Payments } from "./pages/dashboard/Payments";
import { Sellers } from "./pages/dashboard/Sellers";
import { Ledger } from "./pages/dashboard/Ledger";
import { Developers } from "./pages/dashboard/Developers";
import { Payouts } from "./pages/dashboard/Payouts";
import { Advances } from "./pages/dashboard/Advances";
import { Reconciliation } from "./pages/dashboard/Reconciliation";
import { Events } from "./pages/dashboard/Events";
import { Ops } from "./pages/Ops";
import type { ReactNode } from "react";

function RequireMerchant({ children }: { children: ReactNode }) {
  const { me, loading } = useSession();
  if (loading) return <div className="p-10 text-ink-soft">Loading…</div>;
  if (!me) return <Navigate to="/signin" replace />;
  if (!me.merchant) return <Navigate to="/ops" replace />;
  return <>{children}</>;
}

function RequireStaff({ children }: { children: ReactNode }) {
  const { me, loading } = useSession();
  if (loading) return <div className="p-10 text-ink-soft">Loading…</div>;
  if (!me || (me.role !== "OPS" && me.role !== "ADMIN")) return <Navigate to="/signin" replace />;
  return <>{children}</>;
}

export function App() {
  return (
    <SessionProvider>
      <BrowserRouter>
        <Routes>
          <Route path="/" element={<Landing />} />
          <Route path="/signin" element={<SignIn />} />
          <Route path="/signup" element={<SignUp />} />
          <Route path="/tutorhub" element={<TutorHub />} />
          <Route path="/dashboard" element={<RequireMerchant><DashboardLayout /></RequireMerchant>}>
            <Route index element={<Overview />} />
            <Route path="payments" element={<Payments />} />
            <Route path="sellers" element={<Sellers />} />
            <Route path="ledger" element={<Ledger />} />
            <Route path="developers" element={<Developers />} />
            <Route path="payouts" element={<Payouts />} />
            <Route path="advances" element={<Advances />} />
            <Route path="reconciliation" element={<Reconciliation />} />
            <Route path="events" element={<Events />} />
          </Route>
          <Route path="/ops" element={<RequireStaff><Ops /></RequireStaff>} />
          <Route path="*" element={<Navigate to="/" replace />} />
        </Routes>
      </BrowserRouter>
    </SessionProvider>
  );
}
