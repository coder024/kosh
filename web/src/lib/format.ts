const symbols: Record<string, string> = { INR: "₹", USD: "$" };

/** 100000 + "INR" -> "₹1,000.00". Amounts arrive in minor units (paise, cents). */
export function money(minor: number, currency = "INR"): string {
  const locale = currency === "INR" ? "en-IN" : "en-US";
  const major = (minor / 100).toLocaleString(locale, { minimumFractionDigits: 2, maximumFractionDigits: 2 });
  return `${symbols[currency] ?? currency + " "}${major}`;
}

export function shortId(id: string): string {
  return id.slice(0, 8);
}

export function when(iso: string): string {
  return new Date(iso).toLocaleString("en-IN", { day: "numeric", month: "short", hour: "2-digit", minute: "2-digit" });
}

export function percent(bps: number): string {
  return `${(bps / 100).toLocaleString("en-IN", { maximumFractionDigits: 2 })}%`;
}
