package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * A draft's dated actions for the year, each with what missing it costs (PRD F30; {@code DR 20} F30; W-114, D-665). A cost is
 * measured, not assumed: the draft computed with the action taken against the draft as it stands, both as of
 * {@code measuredAsOf} ({@code D-MARGINAL}). For a payment or the return the cost is the change in interest and fees; for a
 * deduction's last day, or for opting out of the default regime, it is the tax that would have been saved (W-114a C3a,
 * D-666; W-114b C3a, D-667). Entries are separate actions; their
 * costs overlap and are not to be added.
 *
 * @param asOf the day it was computed on; an entry dated before it has passed, and shows what was paid or furnished
 * @param measuredAsOf the later of the return's due date and {@code asOf}: interest is measured to it, the return taken as
 *     furnished on its due date unless the draft states when
 * @param regime the regime computed: the draft's election, else the one that applies with nothing done
 * @param revision the draft revision it read
 * @param entries in date order
 * @param notIncluded what no entry here covers yet
 */
public record DraftCalendar(LocalDate asOf, LocalDate measuredAsOf, String regime, int revision, List<Entry> entries,
        List<String> notIncluded) {

    public DraftCalendar {
        entries = List.copyOf(entries);
        notIncluded = List.copyOf(notIncluded);
    }

    /**
     * One dated action.
     *
     * @param on the date
     * @param kind what is due then
     * @param rule the row that dates it or charges for missing it
     * @param plainName what a page calls that row, or for a change of regime the regime moved to (W-765)
     * @param amountToPay what paying it in full takes; empty where nothing is to be paid
     * @param paidByThen advance tax paid by the date, or for a deduction what counted under its ceiling; empty for the return
     * @param furnishedOn for the return, the day it was furnished; empty otherwise, and where not yet furnished
     * @param costOfMissing the interest and fees missing it adds, or added, or for a deduction the tax its room would save; nil
     *     where nothing is left to miss
     * @param note for the return, how the date stated differs from the law's (W-628); empty where it does not, and otherwise
     * @param regimeChange for a change of regime, what {@code rule} joins in one text, each apart (W-900); empty for every other kind
     */
    public record Entry(LocalDate on, Kind kind, String rule, String plainName, Optional<Money> amountToPay, Optional<Money> paidByThen,
            Optional<LocalDate> furnishedOn, Money costOfMissing, Optional<String> note, Optional<RegimeChange> regimeChange) {
    }

    /**
     * A change of regime the person may still make.
     *
     * @param movesTo the regime moved to, by code; the entry's {@code plainName} names it
     * @param withdraws the regime whose earlier choice the change withdraws, by code; empty where it opts out of the default
     * @param withdrawsName what a page calls the regime withdrawn
     * @param form the prescribed form's number, where the choice is made in one
     */
    public record RegimeChange(String movesTo, Optional<String> withdraws, Optional<String> withdrawsName, Optional<String> form) {
    }

    /** The kinds of entry (W-114 C1a, W-114a – W-114d). */
    public enum Kind {
        /** An advance-tax instalment date (2025 s.408; 1961 s.211). */
        ADVANCE_TAX_INSTALMENT,
        /** The day by which tax on income arising after an instalment date must be paid to be relieved (s.425(4); s.234C). */
        DEFERMENT_RELIEF_PAID_BY,
        /** The return's due date (2025 s.263(1); 1961 s.139(1)), after which late-return interest and the fee run. */
        RETURN_DUE,
        /**
         * The tax year's last day, by which a sum must be paid to count for a deduction paid in the year: one entry for each priced
         * deduction room that would save tax (s.123, W-114a; s.126, W-114c; own NPS under s.124(3), W-114d).
         */
        DEDUCTION_PAID_BY,
        /**
         * The last day to opt out of the default regime, or to withdraw an earlier choice that continues, where moving costs less
         * (2025 s.202(4); 1961 s.115BAC(6); W-114b, W-082e): {@code rule} names the regime moved to, the one withdrawn, and the
         * form where the choice is made in one.
         */
        REGIME_ELECTION
    }
}
