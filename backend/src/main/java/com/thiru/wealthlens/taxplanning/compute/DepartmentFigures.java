package com.thiru.wealthlens.taxplanning.compute;

import com.thiru.wealthlens.taxengine.rules.money.Money;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * What the department holds for a draft's tax year, read from confirmed statements without copying figures into the draft
 * ({@code DR 05} M4.2; W-455c1). When no Annual Information Statement (Form No. 168) is confirmed for the year, {@code statement}
 * is absent and {@code items} is empty.
 *
 * @param draftId the draft
 * @param revision the draft's current revision
 * @param taxYear the draft's tax year label (e.g. {@code 2026-27})
 * @param statement metadata of the latest confirmed AIS for the year; absent when none is confirmed
 * @param items the confirmed Part B items as printed, in statement order; empty when no AIS is confirmed
 */
public record DepartmentFigures(String draftId, int revision, String taxYear, Optional<Statement> statement, List<Item> items) {

    public DepartmentFigures {
        items = List.copyOf(items);
    }

    /**
     * The confirmed Annual Information Statement (Form No. 168) that {@code items} were read from.
     *
     * @param documentId the uploaded document's id
     * @param uploadedOn the day the file was uploaded
     * @param uploadedBeforeYearEnded whether {@code uploadedOn} is on or before the tax year's last day — a fact, not a
     *     verdict: Income-tax Rules, 2026 r.245(1) gives the department ninety days from the end of the month in which it
     *     receives information to upload it, so a later statement can still grow
     * @param note plain-language note when {@code uploadedBeforeYearEnded} is true, citing r.245(1) without a computed date;
     *     absent otherwise
     */
    public record Statement(String documentId, LocalDate uploadedOn, boolean uploadedBeforeYearEnded, Optional<String> note) {
    }

    /**
     * One Part B item as confirmed from the AIS, with no meaning added to its information code (W-455c1; W-324 maps codes to
     * heads).
     *
     * @param part the Part B section where the item was printed (e.g. {@code partB1}, {@code partB2}, {@code partB7})
     * @param category the category printed above the item, if any (e.g. {@code Salary}, {@code Dividend})
     * @param informationCode as printed (e.g. {@code TDS-392}, {@code SFT-2518(Pur)})
     * @param informationDescription as printed
     * @param informationSource as printed
     * @param count as printed
     * @param amount as confirmed
     * @param inactiveRows how many detail rows under this item print a status other than {@code "Active"} (matched as printed)
     */
    public record Item(String part, Optional<String> category, Optional<String> informationCode,
            Optional<String> informationDescription, Optional<String> informationSource, Optional<String> count,
            Optional<Money> amount, int inactiveRows) {
    }
}
