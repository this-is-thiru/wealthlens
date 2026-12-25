package com.thiru.wealthlens.tax.engine.rules.definition;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.util.Set;

/**
 * What a row of {@code RS-CG-EXEMPTION} says of a gain put into a residential house: the periods within which the new
 * house must be bought or built, and the most of its cost that counts (2025 s.86(1), (8); 1961 s.54F(1) and its second
 * proviso; W-088i).
 *
 * <p>The periods and the cap are the law's, so they are data: a change in any of them is a new version of the row, not
 * a code change. How the months are counted is the step's, as {@link ShortTermHoldingPeriod}'s are.
 *
 * @param monthsBeforePurchase how long before the transfer a purchase of the new house still serves
 * @param monthsAfterPurchase how long after it one does
 * @param monthsBeforeConstruction how long before the transfer construction of the new house still serves (0 where it counts only from the transfer)
 * @param monthsAfterConstruction how long after it construction of the new house must be done
 * @param newAssetCostCap the most of the new house's cost that may be taken into account
 * @param depositBy the days a deposit for the new house may not come after, every one of them, for it to count as cost
 *     (2025 s.86(2)(b), (3); 1961 s.54F(4); W-088i2)
 */
public record ExemptReinvestment(
        int monthsBeforePurchase,
        int monthsAfterPurchase,
        int monthsBeforeConstruction,
        int monthsAfterConstruction,
        Money newAssetCostCap,
        Set<DepositDeadline> depositBy) implements RuleDefinition {

    /** A day of the return that a deposit may be bound by. */
    public enum DepositDeadline {
        /** The day the return is due. */
        RETURN_DUE,
        /** The day the return is furnished, where it has been. */
        RETURN_FURNISHED
    }

    public ExemptReinvestment {
        if (monthsBeforePurchase <= 0 || monthsAfterPurchase <= 0 || monthsAfterConstruction <= 0) {
            throw new IllegalArgumentException("A reinvestment row's periods must each be positive months, but were "
                    + monthsBeforePurchase + " before a purchase, " + monthsAfterPurchase + " after one and "
                    + monthsAfterConstruction + " after construction");
        }
        if (monthsBeforeConstruction < 0) {
            throw new IllegalArgumentException(
                    "A reinvestment row's months before construction may not be negative: " + monthsBeforeConstruction);
        }
        if (newAssetCostCap == null || newAssetCostCap.isLessThan(Money.ZERO)) {
            throw new IllegalArgumentException(
                    "A reinvestment row's cost cap may not be negative: " + newAssetCostCap);
        }
        if (depositBy == null || !depositBy.contains(DepositDeadline.RETURN_DUE)) {
            throw new IllegalArgumentException("A reinvestment row must bind a deposit by the day the return is due, the one"
                    + " day every return has, but gave " + depositBy);
        }
        depositBy = Set.copyOf(depositBy);
    }
}
