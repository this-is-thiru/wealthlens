package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.ComputedTax;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Whether a draft ends in a refund after filing or an amount payable now, and the three figures it is the difference of
 * (PRD F29; {@code DR 20} F29; W-113, D-664). {@code liability − byEmployer − otherCredits + rounding = net}, where
 * {@code rounding} is s.516 / s.288B's to the nearest ₹10 and {@code net} is the computation's final amount.
 *
 * @param liability the bill with the interest and fees owed on it, unrounded: {@code bill + interest + fees}
 * @param bill the tax alone, before any credit (W-764)
 * @param interest the interest owed for paying or filing late
 * @param fees the fees owed for filing late or revising
 * @param byEmployer the part of tax at source the employer deducts for the full year: the employer's projection where
 *     every employment's year with its employer is entered and the person states the employer's part, which it then
 *     replaces (W-465), else the stated part; empty where not stated, and then all tax at source is in
 *     {@code otherCredits}
 * @param byEmployerBasis where {@code byEmployer} came from; empty where it is
 * @param byEmployment each employment's projected part, where {@code byEmployer} is projected; none otherwise
 * @param otherCredits every other credit: the rest of tax at source, advance tax and self-assessment tax
 * @param rounding what rounding the final amount to the nearest ₹10 added or took away
 * @param net above nil payable, below nil refundable
 * @param settlement which of the two, or neither
 * @param payableBy where payable, the earliest advance-tax instalment on or after {@code asOf} with tax still owed, or else
 *     the return's due date; empty otherwise
 * @param interestOnRefund the interest the Government adds to a refund, never in {@code net} (W-112b)
 * @param regime the regime computed: the draft's election, or the year's default where none is made
 * @param asOf the day it was computed on
 * @param revision the draft revision it read
 * @param notIncluded what no figure here includes yet
 * @param drivers for each employment, the rules whose figures differ most between that employer's view of the year and
 *     the return (F29.3; W-113a); none where the draft has no employment
 */
public record DraftForecast(Money liability, Money bill, Money interest, Money fees, Optional<Money> byEmployer, Optional<Basis> byEmployerBasis,
        List<EmployerPart> byEmployment, Money otherCredits, Money rounding, Money net,
        Settlement settlement, Optional<LocalDate> payableBy, List<ComputedTax.Owed> interestOnRefund, String regime,
        LocalDate asOf, int revision, List<String> notIncluded, List<EmployerDrivers> drivers) {

    public DraftForecast {
        byEmployment = List.copyOf(byEmployment);
        interestOnRefund = List.copyOf(interestOnRefund);
        notIncluded = List.copyOf(notIncluded);
        drivers = List.copyOf(drivers);
    }

    /** This forecast with its drivers. */
    DraftForecast withDrivers(List<EmployerDrivers> ranked) {
        return new DraftForecast(liability, bill, interest, fees, byEmployer, byEmployerBasis, byEmployment, otherCredits, rounding, net, settlement,
                payableBy, interestOnRefund, regime, asOf, revision, notIncluded, ranked);
    }

    /** Where the employer's part of tax at source came from (W-465). */
    public enum Basis {
        /** The figure the person states in the draft. */
        STATED,
        /** The sum of each employment's runs, paid and projected (F12). */
        PROJECTED
    }

    /**
     * One employment's part of the employer's deduction: what its runs take from pay, paid and projected, with the tax the
     * employer bears itself on perquisites, which counts as deducted (W-458, W-463). An eligible start-up's deferred tax
     * is not deducted in the year and is not in it (W-459).
     */
    public record EmployerPart(String employmentId, Money amount) {
    }

    /**
     * One employer's drivers: the regimes are facts side by side, never a rule of their own (W-113a C4a).
     *
     * @param employmentId the employment's id in the draft (W-504b)
     * @param employerRegime the regime the employer deducts under
     * @param returnRegime the regime the return is computed under
     * @param rules at most three, the largest difference first, ties by rule id
     */
    public record EmployerDrivers(String employmentId, String employerRegime, String returnRegime, List<Driver> rules) {

        public EmployerDrivers {
            rules = List.copyOf(rules);
        }
    }

    /**
     * A rule whose lines add up differently on the two sides. Amounts are the lines' own — income, a claim, interest or a
     * fee — not the tax they move.
     *
     * @param rule the rule id
     * @param plainName what a page calls the rule (W-765)
     * @param kind the lines' kind
     * @param onReturn the lines' total on the return
     * @param inEmployersView the lines' total in the employer's view; nil where it has none
     */
    public record Driver(String rule, String plainName, String kind, Money onReturn, Money inEmployersView) {
    }

    /** How the year settles, as the draft stands. */
    public enum Settlement {
        /** More is owed than has been or will be credited: pay it, by {@code payableBy}. */
        PAYABLE_NOW,
        /** More is credited than is owed: the difference comes back once the return is furnished. */
        REFUND_AFTER_FILING,
        /** Nothing either way. */
        NIL
    }
}
