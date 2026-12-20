import { useState, type FormEvent } from "react";
import { Link, useNavigate } from "react-router";
import { Wordmark } from "../components/Wordmark";
import { ErrorNote } from "../components/ErrorNote";
import { api } from "../lib/api";
import { useSession } from "../lib/session";

function Shell({ title, children, footer }: { title: string; children: React.ReactNode; footer: React.ReactNode }) {
  return (
    <div className="grid min-h-screen place-items-center px-4 py-10">
      <div className="w-full max-w-sm">
        <div className="mb-8"><Wordmark /></div>
        <h1 className="text-2xl font-bold tracking-tight">{title}</h1>
        <div className="sheet mt-6 p-6">{children}</div>
        <p className="mt-4 text-sm text-ink-soft">{footer}</p>
      </div>
    </div>
  );
}

export function SignIn() {
  const nav = useNavigate();
  const { signIn } = useSession();
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);

  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    setBusy(true); setError(null);
    try {
      const t = await api.login(String(f.get("email")), String(f.get("password")));
      await signIn(t.accessToken);
      const me = await api.me();
      nav(me.merchant ? "/dashboard" : "/ops");
    } catch (err) { setError(err); } finally { setBusy(false); }
  }

  return (
    <Shell title="Sign in to your marketplace" footer={<>New to Kosh? <Link className="font-semibold text-khata" to="/signup">Create an account</Link></>}>
      <form onSubmit={submit} className="grid gap-4">
        <label className="field">Email<input name="email" type="email" autoComplete="email" required /></label>
        <label className="field">Password<input name="password" type="password" autoComplete="current-password" required /></label>
        <ErrorNote error={error} />
        <button className="btn btn-primary justify-center" disabled={busy}>{busy ? "Signing in…" : "Sign in"}</button>
      </form>
    </Shell>
  );
}

export function SignUp() {
  const nav = useNavigate();
  const { signIn } = useSession();
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);

  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    setBusy(true); setError(null);
    try {
      const r = await api.signup(String(f.get("business")), String(f.get("email")), String(f.get("password")));
      await signIn(r.token.accessToken);
      nav("/dashboard");
    } catch (err) { setError(err); } finally { setBusy(false); }
  }

  return (
    <Shell title="Create your marketplace account" footer={<>Already have one? <Link className="font-semibold text-khata" to="/signin">Sign in</Link></>}>
      <form onSubmit={submit} className="grid gap-4">
        <label className="field">Marketplace name<input name="business" placeholder="TutorHub" required maxLength={200} /></label>
        <label className="field">Work email<input name="email" type="email" autoComplete="email" required /></label>
        <label className="field">
          Password
          <input name="password" type="password" autoComplete="new-password" minLength={10} maxLength={72} required />
          <span className="font-normal text-ink-faint">At least 10 characters.</span>
        </label>
        <ErrorNote error={error} />
        <button className="btn btn-primary justify-center" disabled={busy}>{busy ? "Creating account…" : "Create account"}</button>
      </form>
    </Shell>
  );
}
