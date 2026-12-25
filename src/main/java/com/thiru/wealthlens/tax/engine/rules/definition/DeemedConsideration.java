package com.thiru.wealthlens.tax.engine.rules.definition;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.money.Rate;
import java.time.LocalDate;
import java.util.Set;

/**
 * When a land or building sale's stamp duty value is deemed its full value of consideration (2025 s.78(1); 1961
 * s.50C(1); W-088g6): where the consideration is less than that value and the value exceeds the tolerance's share of the
 * consideration (2025 s.78(1)(b); 1961 s.50C(1) third proviso). The share is the year's, so a tolerance the law moves is
 * a new version of the row, not code.
 *
 * <p>The value on the date of the agreement that fixed the price may be taken in place of the one on the registration
 * where the two dates differ and part of the price was received on or before the agreement in a mode the law lists (2025
 * s.78(1)(a), s.66(32); 1961 s.50C(1) first and second provisos; W-088g6b). Which modes count is the year's — the Act's
 * cheque, draft and clearing system and the Rules' electronic modes — so a list the Rules change is a new version too.
 *
 * @param tolerance the share of the consideration the stamp duty value may reach and the consideration still stand, as
 *     the Act states it
 * @param agreementPaymentModes the payment modes, by code, a payment made by the agreement date must be in for the value
 *     on that date to be taken; never empty
 */
public record DeemedConsideration(Rate tolerance, Set<String> agreementPaymentModes) implements RuleDefinition {

    public DeemedConsideration {
        if (tolerance == null || tolerance.compareTo(Rate.percent("100")) < 0) {
            throw new IllegalArgumentException("A deemed consideration needs a tolerance of one hundred per cent or more,"
                    + " but was " + tolerance);
        }
        if (agreementPaymentModes == null || agreementPaymentModes.isEmpty()) {
            throw new IllegalArgumentException("A deemed consideration needs the payment modes that let the value on the"
                    + " date of the agreement be taken");
        }
        agreementPaymentModes = Set.copyOf(agreementPaymentModes);
    }

    /**
     * The full value of the consideration: the stamp duty value where it exceeds the tolerance's share of the
     * consideration — "does not exceed", so equal leaves the consideration — and the consideration otherwise.
     */
    public Money fullValue(Money consideration, Money stampDutyValue) {
        return stampDutyValue.isGreaterThan(tolerance.of(consideration)) ? stampDutyValue : consideration;
    }

    /** Whether the agreement fixing the price and the registration fall on different days — "are not the same". */
    public boolean isAgreementApart(LocalDate agreedOn, LocalDate registeredOn) {
        return !agreedOn.equals(registeredOn);
    }

    /** Whether a payment counts towards taking the agreement date's value: "on or before" that date, in a listed mode. */
    public boolean isPaidByAgreement(LocalDate agreedOn, LocalDate paidOn, String mode) {
        return !paidOn.isAfter(agreedOn) && agreementPaymentModes.contains(mode);
    }
}
