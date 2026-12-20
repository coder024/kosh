package io.kosh.ledger;

/**
 * Chart of accounts for one merchant, per currency.
 *
 * CUSTOMER_FUNDS       asset      money held at the bank for the merchant
 * SELLER_PAYABLE       liability  what the merchant owes one seller (per seller)
 * PLATFORM_REVENUE     revenue    the merchant's commission
 * PAYOUTS_IN_TRANSIT   liability  payouts sent to the bank but not yet confirmed
 * SELLER_ADVANCE       asset      what one seller still owes on an advance (per seller)
 * ADVANCE_FEE_REVENUE  revenue    fees earned on seller advances
 * FX_CLEARING          clearing   the two sides of currency conversions; may go negative
 */
public enum AccountType {
    CUSTOMER_FUNDS(Direction.DEBIT, false, false),
    SELLER_PAYABLE(Direction.CREDIT, true, false),
    PLATFORM_REVENUE(Direction.CREDIT, false, false),
    PAYOUTS_IN_TRANSIT(Direction.CREDIT, false, false),
    SELLER_ADVANCE(Direction.DEBIT, true, false),
    ADVANCE_FEE_REVENUE(Direction.CREDIT, false, false),
    FX_CLEARING(Direction.DEBIT, false, true);

    private final Direction normalSide;
    private final boolean perSeller;
    private final boolean allowNegative;

    AccountType(Direction normalSide, boolean perSeller, boolean allowNegative) {
        this.normalSide = normalSide;
        this.perSeller = perSeller;
        this.allowNegative = allowNegative;
    }

    public Direction normalSide() { return normalSide; }
    public boolean perSeller() { return perSeller; }
    public boolean allowNegative() { return allowNegative; }
}
