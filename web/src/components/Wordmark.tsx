import { Link } from "react-router";

export function Wordmark({ to = "/", light = false }: { to?: string; light?: boolean }) {
  return (
    <Link to={to} className={`inline-flex items-baseline gap-2 ${light ? "text-white" : "text-ink"}`} aria-label="Kosh home">
      <span className="font-deva text-2xl leading-none text-khata" style={light ? { color: "#fff" } : undefined}>कोष</span>
      <span className="text-lg font-extrabold tracking-tight">Kosh</span>
    </Link>
  );
}
