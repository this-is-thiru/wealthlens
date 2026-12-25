package com.thiru.wealthlens.tax.engine.input;

import com.thiru.wealthlens.tax.engine.rules.money.Money;

/**
 * A recognised provident fund's accumulated balance, become payable in the tax year because the person's employment ended
 * (2025 Schedule II Table Sl. 4, Schedule XI Part A paras 8 – 10; 1961 s.10(12), Fourth Schedule Part A rr.8 – 10;
 * W-460). Whether it is excluded from income, and what the fund should deduct from it, are the rows' to say; this record
 * holds only the facts they read.
 *
 * <p>An advance or a withdrawal while still employed is not entered here: the fund's own scheme governs it (W-238e2).
 *
 * @param fund the fund that paid it
 * @param paid what was paid to the person, before any tax the fund deducted
 * @param movedToRecognisedFund what was moved to the person's account in a new employer's recognised provident fund
 * @param movedToPensionScheme what was moved to the person's account under the notified pension scheme
 * @param serviceYears completed years of continuous service with the employer, together with those with earlier employers
 *     whose fund balance had been moved into this one
 * @param endedBy why the service ended
 * @param taxDeducted the tax the fund deducted; nil where none
 */
public record ProvidentFundPayout(
        Fund fund,
        Money paid,
        Money movedToRecognisedFund,
        Money movedToPensionScheme,
        int serviceYears,
        EndOfService endedBy,
        Money taxDeducted) {

    /** The fund that paid the balance: who runs it decides which provision its deduction is under. */
    public enum Fund {

        /** The Employees' Provident Funds Scheme (EPF). */
        EPF_SCHEME,

        /** A recognised provident fund run by an employer's own trustees. */
        EMPLOYER_TRUST
    }

    /** Why the service ended. */
    public enum EndOfService {
        ILL_HEALTH,
        EMPLOYER_BUSINESS_CLOSED,
        OTHER_CAUSE_BEYOND_CONTROL,
        ANY_OTHER_REASON
    }

    public ProvidentFundPayout {
        if (fund == null || endedBy == null) {
            throw new IllegalArgumentException("A provident fund payout needs its fund and why the service ended");
        }
        for (Money figure : new Money[] {paid, movedToRecognisedFund, movedToPensionScheme, taxDeducted}) {
            if (figure == null || figure.isLessThan(Money.ZERO)) {
                throw new IllegalArgumentException("A provident fund payout needs every figure, none negative; enter 0 where nil");
            }
        }
        if (serviceYears < 0) {
            throw new IllegalArgumentException("A provident fund payout's years of service may not be negative");
        }
        if (!paid.plus(movedToRecognisedFund).plus(movedToPensionScheme).isGreaterThan(Money.ZERO)) {
            throw new IllegalArgumentException("A provident fund payout needs an amount paid or moved");
        }
        if (taxDeducted.isGreaterThan(paid)) {
            throw new IllegalArgumentException("The tax a provident fund deducted may not exceed what it paid; enter the"
                    + " amount before the tax");
        }
    }
}
