import { CircleAlert } from "lucide-react";
import { ApiError } from "../lib/api";

export function ErrorNote({ error }: { error: unknown }) {
  if (!error) return null;
  const msg = error instanceof ApiError ? error.problem.detail : "Kosh could not be reached. Check that the server is running.";
  const fields = error instanceof ApiError ? error.problem.fields : undefined;
  return (
    <div role="alert" className="flex gap-2 rounded-md border border-bad/30 bg-bad/5 px-3 py-2 text-sm text-bad">
      <CircleAlert className="mt-0.5 size-4 shrink-0" aria-hidden />
      <div>
        {msg}
        {fields && <ul className="mt-1 list-disc pl-4">{Object.entries(fields).map(([k, v]) => <li key={k}>{k}: {v}</li>)}</ul>}
      </div>
    </div>
  );
}
