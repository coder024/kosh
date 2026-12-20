import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from "react";
import { api, tokenStore, type Me } from "./api";

type Session = {
  me: Me | null;
  loading: boolean;
  signIn: (token: string) => Promise<void>;
  signOut: () => void;
  refresh: () => Promise<void>;
};

const Ctx = createContext<Session | null>(null);

export function SessionProvider({ children }: { children: ReactNode }) {
  const [me, setMe] = useState<Me | null>(null);
  const [loading, setLoading] = useState(true);

  const refresh = useCallback(async () => {
    if (!tokenStore.get()) { setMe(null); setLoading(false); return; }
    try { setMe(await api.me()); } catch { setMe(null); } finally { setLoading(false); }
  }, []);

  useEffect(() => {
    refresh();
    const onOut = () => setMe(null);
    window.addEventListener("kosh:signed-out", onOut);
    return () => window.removeEventListener("kosh:signed-out", onOut);
  }, [refresh]);

  const signIn = useCallback(async (token: string) => { tokenStore.set(token); setLoading(true); await refresh(); }, [refresh]);
  const signOut = useCallback(() => { tokenStore.clear(); setMe(null); }, []);

  return <Ctx.Provider value={{ me, loading, signIn, signOut, refresh }}>{children}</Ctx.Provider>;
}

export function useSession(): Session {
  const s = useContext(Ctx);
  if (!s) throw new Error("useSession outside SessionProvider");
  return s;
}

/** Creates a throwaway demo marketplace with three tutors. Used by the TutorHub demo and "Try the demo". */
export async function createDemoMarketplace(): Promise<string> {
  const email = `demo-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 7)}@tutorhub.demo`;
  const { token } = await api.signup("TutorHub", email, crypto.randomUUID());
  tokenStore.set(token.accessToken);
  for (const t of DEMO_TUTORS) await api.createSeller({ name: t.name, externalRef: t.ref });
  return token.accessToken;
}

export const DEMO_TUTORS = [
  { name: "Asha Verma", ref: "tutor-asha", subject: "Class 10 Maths", rate: 80000, city: "Pune" },
  { name: "Imran Qureshi", ref: "tutor-imran", subject: "Spoken English", rate: 60000, city: "Lucknow" },
  { name: "Lakshmi Iyer", ref: "tutor-lakshmi", subject: "Carnatic Vocals", rate: 120000, city: "Chennai" },
];
