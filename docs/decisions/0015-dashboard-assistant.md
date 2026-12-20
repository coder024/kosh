# 0015. The dashboard assistant answers from the ledger and hands investigations to Munim

## Context
Merchants ask the same questions every day: how much is at the bank, what we owe a seller, when the
next payout runs, how to issue a refund. A few questions need real work: a customer says they were
charged twice, a payout bounced, a seller sent a bank statement for an advance, the API is returning errors.

Munim answers the hard ones with an LLM, tools and a human approval step. Sending every
"what's my balance?" through that loop would be slow, cost tokens and make exact numbers depend on a model.

## Decision
- `POST /v1/assistant/messages` answers inside Kosh with **no language model**. It matches the question
  to a small set of intents (balances, payments for a period, a named seller, payouts, advances,
  reconciliation, how-to) and reads the merchant's own rows. Numbers come straight from the ledger.
- It is **read-only**. It never creates, changes or moves anything, and only sees the signed-in merchant's data.
- Questions that need an investigation, and anything it doesn't recognise, get a **handoff**: a link to
  `KOSH_MUNIM_URL/?desk=support|credit|oncall&ticket=<question>`. Munim opens that desk with the question
  filled in, and nothing runs until a person clicks. Munim removes the question from the address bar after reading it.
- If `KOSH_MUNIM_URL` is not set, the assistant says Munim isn't connected instead of linking nowhere.

## Consequences
- Answers are instant, free and exactly match the dashboard.
- The assistant only understands what its patterns cover; unmatched questions go to Munim rather than
  getting a guessed answer. New intents are added in `AssistantService` with a test in `AssistantIT`.
- The question travels in a URL, so it can appear in browser history on the merchant's own machine.
  It holds what the merchant typed and nothing Kosh adds.
