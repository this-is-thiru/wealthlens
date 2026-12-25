package com.thiru.wealthlens.tax.engine.input;

import com.thiru.wealthlens.tax.engine.rules.id.DeclarationCode;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What was filed, when, and what had already been paid.
 *
 * <p>{@code DR 23} A3. These are the facts the interest and fee provisions read — ss.423 (late
 * filing), 424 (advance tax below ninety per cent), 425 (deferment) and 428 (late fee). None of
 * them can be computed without a due date and a furnishing date, and none of them may read a clock:
 * {@code taxengine_has_no_clock} holds because both arrive here as inputs.
 *
 * <h2>Dated instalments, not a total</h2>
 *
 * <p>A3 says "advance tax paid". A single total is <b>lossy</b>, for the same reason a derived age
 * is lossy in {@link Individual}: two of the rules turn on <i>when</i> the money was paid.
 * {@code ADV-MAR31-001} ({@code 01-rulebook.md:1159}) treats any amount paid on or before 31 March
 * as advance tax for that year, and s.425 charges deferment by instalment. So the payments are
 * carried with their dates and the total is derived — a subtraction the engine can always do, from
 * a fact it could never recover.
 *
 * @param dueDate the date by which the return was due
 * @param furnishedOn the date it was actually furnished; empty where it has not been filed yet,
 *     which is the ordinary case when someone is planning rather than filing. Where the return was revised it stays the date of
 *     the first one, which is what lateness turns on
 * @param advanceTaxPaid the payments, with their dates; may be empty, never null
 * @param taxAtSource the year's tax deducted or collected at source (2025 s.390(5); 1961 s.199(1)), nil where none
 * @param selfAssessmentPaid tax paid on the return (2025 s.266; 1961 s.140A), with dates; may be empty, never null
 * @param declarations the person's answers to the questions the return asks and the engine cannot compute, by
 *     question (W-090a1, D-517); a question not answered is absent; may be empty, never null
 * @param refundGrantedOn the date a refund was granted, which ends the interest on it (2025 s.437; 1961 s.244A; W-112b);
 *     empty where none has been, and the interest then runs to the as-of date
 * @param revisedReturn the return furnished in place of the first one (2025 s.263(5); 1961 s.139(5); W-631); empty where none was
 */
public record FilingFacts(
        LocalDate dueDate, Optional<LocalDate> furnishedOn, List<Payment> advanceTaxPaid, Money taxAtSource,
        List<Payment> selfAssessmentPaid, Map<DeclarationCode, Declaration> declarations, Optional<LocalDate> refundGrantedOn,
        @OmittedFromFingerprintWhenEmpty Optional<RevisedReturn> revisedReturn) {

    /**
     * A return furnished in place of one already furnished.
     *
     * @param furnishedOn the date the revised return was, or will be, furnished
     * @param firstReturnRegime the regime the first return was computed under, since a regime that had to be chosen by the due date
     *     was chosen, or not, in that return
     */
    public record RevisedReturn(LocalDate furnishedOn, RegimeCode firstReturnRegime) {

        public RevisedReturn {
            if (furnishedOn == null || firstReturnRegime == null) {
                throw new IllegalArgumentException("A revised return needs the day it is furnished and the regime the first return used");
            }
        }

        /** @throws IllegalArgumentException if no first return was furnished, or it was furnished after this one */
        public void requireFollows(Optional<LocalDate> firstFurnishedOn) {
            if (firstFurnishedOn.filter(first -> !first.isAfter(furnishedOn)).isEmpty()) {
                throw new IllegalArgumentException("A return revised on " + furnishedOn + " needs the day the first one was furnished,"
                        + " on or before that day, but was " + firstFurnishedOn.map(LocalDate::toString).orElse("not given"));
            }
        }
    }

    /**
     * One advance-tax payment.
     *
     * @param paidOn the date of payment — {@code ADV-MAR31-001} and s.425 both read it
     * @param amount the amount paid
     */
    public record Payment(LocalDate paidOn, Money amount) {

        public Payment {
            if (paidOn == null) {
                throw new IllegalArgumentException(
                        "An advance-tax payment must carry its date; ADV-MAR31-001 and s.425"
                                + " deferment both turn on when it was paid");
            }
            if (amount == null || !amount.isGreaterThan(Money.ZERO)) {
                throw new IllegalArgumentException("The payment of " + paidOn + " needs an amount above nil, but was "
                        + amount);
            }
        }
    }

    public FilingFacts {
        if (dueDate == null) {
            throw new IllegalArgumentException(
                    "FilingFacts must carry a due date; ss.423 and 428 are computed against it");
        }
        if (furnishedOn == null) {
            throw new IllegalArgumentException(
                    "FilingFacts.furnishedOn may not be null; pass Optional.empty() for a return"
                            + " not yet furnished, which is different from one furnished today");
        }
        if (advanceTaxPaid == null) {
            throw new IllegalArgumentException(
                    "FilingFacts.advanceTaxPaid may not be null; pass an empty list where nothing"
                            + " was paid");
        }
        advanceTaxPaid = List.copyOf(advanceTaxPaid);
        if (taxAtSource == null || taxAtSource.isLessThan(Money.ZERO)) {
            throw new IllegalArgumentException("FilingFacts.taxAtSource must be nil or more, but was " + taxAtSource);
        }
        if (selfAssessmentPaid == null) {
            throw new IllegalArgumentException(
                    "FilingFacts.selfAssessmentPaid may not be null; pass an empty list where nothing was paid");
        }
        selfAssessmentPaid = List.copyOf(selfAssessmentPaid);
        if (declarations == null) {
            throw new IllegalArgumentException(
                    "FilingFacts.declarations may not be null; pass an empty map where nothing was answered");
        }
        declarations = Map.copyOf(declarations);
        if (refundGrantedOn == null) {
            throw new IllegalArgumentException(
                    "FilingFacts.refundGrantedOn may not be null; pass Optional.empty() where no refund has been granted");
        }
        if (revisedReturn == null) {
            throw new IllegalArgumentException(
                    "FilingFacts.revisedReturn may not be null; pass Optional.empty() where the return was not revised");
        }
        if (revisedReturn.isPresent()) {
            revisedReturn.get().requireFollows(furnishedOn);
        }
    }

    /** A return not yet furnished, with nothing paid in advance. */
    public static FilingFacts notYetFurnished(LocalDate dueDate) {
        return new FilingFacts(dueDate, Optional.empty(), List.of(), Money.ZERO, List.of(), Map.of(), Optional.empty(),
                Optional.empty());
    }

    /** Everything paid on the return, whenever paid. */
    public Money totalSelfAssessmentPaid() {
        return selfAssessmentPaid.stream().map(Payment::amount).reduce(Money.ZERO, Money::plus);
    }

    /** Everything paid in advance, whenever paid. */
    public Money totalAdvanceTaxPaid() {
        return advanceTaxPaid.stream().map(Payment::amount).reduce(Money.ZERO, Money::plus);
    }

    /**
     * Advance tax paid on or before a date.
     *
     * <p>{@code ADV-MAR31-001}'s shape: the year's advance tax is what was paid by 31 March, not
     * what was paid at any time.
     */
    public Money advanceTaxPaidBy(LocalDate date) {
        return advanceTaxPaid.stream()
                .filter(p -> !p.paidOn().isAfter(date))
                .map(Payment::amount)
                .reduce(Money.ZERO, Money::plus);
    }

    /**
     * Why the return is late as {@code asOf} sees it; empty where it is not. One not furnished by then cannot be furnished sooner, so
     * it is late once that day is past the due date, as its interest and fee take it to be (W-626).
     */
    public Optional<String> lateBecause(LocalDate asOf) {
        if (!furnishedOn.orElse(asOf).isAfter(dueDate)) {
            return Optional.empty();
        }
        return Optional.of(furnishedOn.map(on -> "this return was furnished on " + on)
                .orElseGet(() -> "this return was not furnished by " + asOf + ", so it is late; if it was, enter the day"));
    }

    /** Whether the return was furnished after it was due — the trigger for ss.423 and 428. */
    public boolean furnishedLate() {
        return furnishedOn.isPresent() && furnishedOn.get().isAfter(dueDate);
    }
}
