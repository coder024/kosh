#!/usr/bin/env bash
# End-to-end demo of Kosh Week 1: sign up a marketplace, add a tutor, take a payment,
# retry it (no double charge), and check that the books balance.
#
# Usage: ./scripts/demo.sh            (expects Kosh on http://localhost:8080)
#        KOSH_URL=http://host:port ./scripts/demo.sh
# Needs: curl, jq  (macOS: brew install jq)
set -euo pipefail

URL="${KOSH_URL:-http://localhost:8080}"
EMAIL="owner+$(date +%s)@tutorhub.example"
step() { printf '\n\033[1;34m== %s\033[0m\n' "$*"; }

step "1. TutorHub signs up for Kosh"
SIGNUP=$(curl -sf -X POST "$URL/v1/auth/signup" -H 'Content-Type: application/json' \
  -d "{\"businessName\":\"TutorHub\",\"email\":\"$EMAIL\",\"password\":\"correct-horse-battery\"}")
echo "$SIGNUP" | jq '{merchantId, businessName, commissionBps}'
TOKEN=$(echo "$SIGNUP" | jq -r .token.accessToken)
AUTH=(-H "Authorization: Bearer $TOKEN")

step "2. TutorHub onboards a tutor (Kosh opens her payable account)"
SELLER=$(curl -sf -X POST "$URL/v1/sellers" "${AUTH[@]}" -H 'Content-Type: application/json' \
  -d '{"name":"Asha Verma","email":"asha@example.com","externalRef":"tutor-101"}')
echo "$SELLER" | jq .
SELLER_ID=$(echo "$SELLER" | jq -r .id)

step "3. A student pays ₹1,000.00 for a maths class (amount is in paise)"
BODY="{\"sellerId\":\"$SELLER_ID\",\"amount\":100000,\"currency\":\"INR\",\"description\":\"Maths, 1 hour\"}"
curl -s -D /tmp/kosh_h1 -X POST "$URL/v1/payments" "${AUTH[@]}" -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: booking-5001' -d "$BODY" | jq '{id, amount, commissionAmount, sellerAmount, status}'
grep -i idempotent-replayed /tmp/kosh_h1

step "4. The app times out and retries with the same Idempotency-Key"
curl -s -D /tmp/kosh_h2 -X POST "$URL/v1/payments" "${AUTH[@]}" -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: booking-5001' -d "$BODY" | jq '{id, amount}'
grep -i idempotent-replayed /tmp/kosh_h2
echo "Same payment id, replayed=true: the student is charged once."

step "5. Same key, different amount: rejected"
curl -s -X POST "$URL/v1/payments" "${AUTH[@]}" -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: booking-5001' \
  -d "{\"sellerId\":\"$SELLER_ID\",\"amount\":999,\"currency\":\"INR\"}" | jq '{status, code, detail}'

step "6. Tutor's balance (₹850 after 15% commission)"
curl -sf "$URL/v1/sellers/$SELLER_ID" "${AUTH[@]}" | jq '.balances'

step "7. TutorHub's ledger accounts"
curl -sf "$URL/v1/accounts" "${AUTH[@]}" | jq -r '.[] | select(.currency=="INR") | "\(.type)\t\(.balance)"'

step "8. Trial balance: total debits must equal total credits"
curl -sf "$URL/v1/ledger/trial-balance" "${AUTH[@]}" | jq .
