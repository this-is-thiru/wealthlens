package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.documents.reconcile.ReconciliationLine;
import com.thiru.wealthlens.tax.planning.documents.reconcile.Verdict;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * What the department holds for a draft's tax year, read from confirmed statements without copying figures into the draft
 * ({@code DR 05} M4.2; W-455c1, W-455c2). When no Annual Information Statement (Form No. 168) is confirmed for the year,
 * {@code statement} is absent and {@code items} is empty. {@code credits} compares confirmed TRACES credits against the draft's
 * {@code /filing/taxAtSource} and each confirmed Form No. 130 by employer TAN.
 *
 * @param draftId the draft
 * @param revision the draft's current revision
 * @param taxYear the draft's tax year label (e.g. {@code 2026-27})
 * @param statement metadata of the latest confirmed AIS for the year; absent when none is confirmed
 * @param items the confirmed Part B items as printed, in statement order; empty when no AIS is confirmed
 * @param credits the TRACES credit comparison for the year and each employer with a confirmed Form No. 130 (W-455c2)
 */
public record DepartmentFigures(String draftId, int revision, String taxYear, Optional<Statement> statement, List<Item> items,
        Credits credits) {

    public DepartmentFigures {
        items = List.copyOf(items);
    }

    /**
     * Metadata of a confirmed department statement (Form No. 168 / AIS or TRACES Annual Tax Statement).
     *
     * @param documentId the uploaded document's id
     * @param uploadedOn the day the file was uploaded
     * @param uploadedBeforeYearEnded whether {@code uploadedOn} is on or before the tax year's last day — a fact, not a
     *     verdict
     * @param note plain-language note when {@code uploadedBeforeYearEnded} is true; absent otherwise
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

    /**
     * TRACES tax credits compared against the draft's {@code /filing/taxAtSource} and each employer's confirmed Form No. 130
     * (W-455c2 C5a; 2025 s.390(5), Income-tax Rules, 2026 r.203(1)(a),(b),(8)).
     *
     * @param statement metadata of the latest confirmed TRACES statement; absent when none is confirmed
     * @param verdict overall verdict across the credit lines ({@code CANNOT_COMPARE} when no TRACES statement is confirmed or
     *     {@code /filing/taxAtSource} is absent while TRACES holds credits)
     * @param lines the year line and one line per confirmed Form No. 130 matched by employer TAN
     * @param explanations plain-language explanations for the verdict and reasons
     */
    public record Credits(Optional<Statement> statement, Verdict verdict, List<ReconciliationLine> lines,
            List<String> explanations) {

        public Credits {
            lines = List.copyOf(lines);
            explanations = List.copyOf(explanations);
        }
    }
}
