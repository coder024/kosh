import { Link } from "react-router";
import { FolderGit2 } from "lucide-react";
import { Wordmark } from "../components/Wordmark";
import { JournalEntry } from "../components/JournalEntry";
import { useSession } from "../lib/session";
import { GITHUB_URL } from "../lib/site";

const features = [
  ["Split payments", "One customer payment becomes the seller's share and your commission, recorded the moment it lands. Commission rounds down, so sellers never lose a paisa to rounding."],
  ["Safe retries", "Send an Idempotency-Key with every payment. If your server times out and retries, Kosh returns the original payment instead of charging twice."],
  ["Books that balance", "Every rupee moves through a double-entry ledger. Postgres itself rejects an unbalanced entry, and past entries can never be edited."],
  ["Statements for every seller", "Each seller has their own payable account with a running balance, so “where did my ₹850 come from?” has a one-click answer."],
  ["Refunds", "Full or partial. The seller's share and your commission are reversed in proportion, and several partial refunds always add back to the exact original split."],
  ["Payouts on a schedule", "Daily, weekly or on demand. Each payout sends the seller's current balance, so running it twice never pays twice."],
  ["Seller advances", "Lend sellers working capital from your own revenue, never from money you hold for others. Repaid automatically from a share of each payout."],
  ["Bank reconciliation", "Every night, each payment, refund, payout and advance is matched against the bank statement. Missing lines and wrong amounts are flagged."],
  ["Paid in dollars, settled in rupees", "A US customer pays in USD; the Indian tutor is owed in INR at the day's rate. Both sides balance in the ledger."],
  ["Events and API keys", "Every change becomes an event, delivered to Kafka and readable from a feed. Server keys, rate limits and feature flags come built in."],
  ["Ask Munim", "An assistant in your dashboard answers “how much do we owe Asha?” from your own books. For a disputed charge or a bounced payout, it opens a full investigation in Munim with the question filled in."],
  ["Your data stays yours", "Each marketplace sees only its own sellers, payments and accounts. Another merchant's ids simply don't exist for you."],
];

export function Landing() {
  const { me } = useSession();
  return (
    <div className="bg-sheet">
      <header className="mx-auto flex max-w-6xl items-center justify-between px-6 py-5">
        <Wordmark />
        <nav className="flex items-center gap-2 text-[0.9375rem]">
          <Link to="/tutorhub" className="hidden px-3 py-2 font-medium hover:text-khata sm:block">Live demo</Link>
          <a href={GITHUB_URL} className="hidden px-3 py-2 font-medium hover:text-khata sm:block">GitHub</a>
          {me?.merchant
            ? <Link to="/dashboard" className="btn btn-primary">Open dashboard</Link>
            : <>
                <Link to="/signin" className="px-3 py-2 font-medium hover:text-khata">Sign in</Link>
                <Link to="/signup" className="btn btn-primary">Create account</Link>
              </>}
        </nav>
      </header>

      <main>
        <section className="mx-auto grid max-w-6xl items-center gap-12 px-6 pb-20 pt-10 lg:grid-cols-[1.05fr_1fr] lg:pt-16">
          <div>
            <h1 className="text-[2.75rem] font-extrabold leading-[1.04] tracking-[-0.03em] sm:text-[3.5rem] xl:text-[4rem]">
              Know where every paisa in your marketplace went.
            </h1>
            <p className="mt-6 max-w-[34rem] text-lg leading-relaxed text-ink-soft">
              Kosh takes your customers' payments, splits them between your sellers and you,
              and writes every movement into a double-entry ledger that always balances.
              Built for tutoring platforms, home-services apps and other small marketplaces.
            </p>
            <div className="mt-8 flex flex-wrap gap-3">
              <Link to="/tutorhub" className="btn btn-primary h-12 px-5 text-base">Try the demo storefront</Link>
              <Link to={me?.merchant ? "/dashboard/developers" : "/signup"} className="btn btn-quiet h-12 px-5 text-base">Read the API</Link>
            </div>
          </div>
          <div>
            <JournalEntry />
            <p className="mt-3 text-sm text-ink-faint">This is the exact entry Kosh writes for a payment. Try changing the numbers.</p>
          </div>
        </section>

        <section className="border-y border-rule bg-page">
          <div className="mx-auto grid max-w-6xl gap-10 px-6 py-20 lg:grid-cols-[1fr_2fr]">
            <h2 className="text-3xl font-bold tracking-tight">What Kosh does for a marketplace</h2>
            <dl className="divide-y divide-rule border-y border-rule">
              {features.map(([title, body]) => (
                <div key={title} className="grid gap-2 py-5 sm:grid-cols-[14rem_1fr]">
                  <dt className="font-semibold">{title}</dt>
                  <dd className="max-w-[36rem] leading-relaxed text-ink-soft">{body}</dd>
                </div>
              ))}
            </dl>
          </div>
        </section>

        <section className="mx-auto grid max-w-6xl items-start gap-10 px-6 py-20 lg:grid-cols-2">
          <div>
            <h2 className="text-3xl font-bold tracking-tight">A retry is not a second charge</h2>
            <p className="mt-4 max-w-[34rem] leading-relaxed text-ink-soft">
              Networks drop responses. Your server can't tell whether the payment failed or the reply got lost,
              so it retries. Kosh remembers each Idempotency-Key with a fingerprint of the request: the same
              request gets the original payment back, and a different request with a reused key is refused.
            </p>
            <p className="mt-4 max-w-[34rem] leading-relaxed text-ink-soft">
              The integration tests fire 20 identical requests at the same instant. Exactly one payment is created.
            </p>
          </div>
          <pre className="overflow-x-auto rounded-lg bg-ink p-5 text-[0.8125rem] leading-relaxed text-[#dfe6f2]"><code>{`POST /v1/payments
Idempotency-Key: booking-5001

{ "sellerId": "a65e…", "amount": 100000, "currency": "INR" }

HTTP/1.1 201 Created
Idempotent-Replayed: false
{ "id": "fd20…", "sellerAmount": 85000, "commissionAmount": 15000 }

# same request again, after a timeout
HTTP/1.1 201 Created
Idempotent-Replayed: true
{ "id": "fd20…", … }          ← same payment, charged once`}</code></pre>
        </section>

      </main>

      <footer className="mx-auto flex max-w-6xl flex-wrap items-center justify-between gap-4 px-6 py-8 text-sm text-ink-soft">
        <span>Sandbox: payments are simulated and no real money moves.</span>
        <a href={GITHUB_URL} className="inline-flex items-center gap-2 font-medium text-ink hover:text-khata">
          <FolderGit2 className="size-4" aria-hidden /> Source on GitHub
        </a>
      </footer>
    </div>
  );
}
