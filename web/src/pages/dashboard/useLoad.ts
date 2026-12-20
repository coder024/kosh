import { useCallback, useEffect, useState } from "react";

/** Loads data on mount and exposes reload(). Keeps pages free of fetch boilerplate. */
export function useLoad<T>(fn: () => Promise<T>, deps: unknown[] = []) {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [loading, setLoading] = useState(true);
  // eslint-disable-next-line react-hooks/exhaustive-deps
  const load = useCallback(fn, deps);
  const reload = useCallback(async () => {
    setLoading(true);
    try { setData(await load()); setError(null); } catch (e) { setError(e); } finally { setLoading(false); }
  }, [load]);
  useEffect(() => { reload(); }, [reload]);
  return { data, error, loading, reload };
}
