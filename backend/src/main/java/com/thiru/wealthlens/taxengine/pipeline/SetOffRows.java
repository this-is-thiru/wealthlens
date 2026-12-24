package com.thiru.wealthlens.taxengine.pipeline;

import com.thiru.wealthlens.taxengine.rules.condition.HeadCode;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Set-off row by row, as Schedules CYLA and BFLA lay it out (W-093a Q4a, D-658): for each head, and each capital-gains
 * part, its income, what the year's house-property and other-sources losses took from it, what remained, what the
 * brought-forward losses took, and what remained after them.
 *
 * @param rows a row for each head other than capital gains, by its name, and for each capital-gains part, by its code
 * @param currentYearLoss each head's loss of the year before set-off
 * @param currentYearLossLeft each head's loss of the year not set off against another head
 */
public record SetOffRows(List<Row> rows, Map<HeadCode, Money> currentYearLoss, Map<HeadCode, Money> currentYearLossLeft) {

    /** A head's or a part's row's columns, by the name a form's cell reads, in {@link Row}'s order (W-489a3). */
    public static final List<String> ROW_COLUMNS = List.of("income", "housePropertyLossSetOff", "otherSourcesLossSetOff",
            "afterCurrentYear", "broughtForwardSetOff", "afterBroughtForward");

    public static final String CURRENT_YEAR_LOSS = "CURRENT_YEAR_LOSS";

    public static final String CURRENT_YEAR_LOSS_LEFT = "CURRENT_YEAR_LOSS_LEFT";

    public static final String CAPITAL_GAINS_LOSS_LEFT = "CAPITAL_GAINS_LOSS_LEFT";

    public static final String HOUSE_PROPERTY_LOSS = "housePropertyLoss";

    public static final String OTHER_SOURCES_LOSS = "otherSourcesLoss";

    public static final String SHORT_TERM = "shortTerm";

    public static final String LONG_TERM = "longTerm";

    public static final String SPECULATION_LOSS_LEFT = "SPECULATION_LOSS_LEFT";

    public static final String SPECULATION = "speculation";

    /**
     * The rows a form reads beside the heads' and parts', each with its columns (W-489a3): the year's losses, what of them
     * no other head took, and the capital-gains and intraday losses left to carry forward.
     */
    public static final Map<String, Set<String>> TOTALS_ROWS = Map.of(
            CURRENT_YEAR_LOSS, Set.of(HOUSE_PROPERTY_LOSS, OTHER_SOURCES_LOSS),
            CURRENT_YEAR_LOSS_LEFT, Set.of(HOUSE_PROPERTY_LOSS, OTHER_SOURCES_LOSS),
            CAPITAL_GAINS_LOSS_LEFT, Set.of(SHORT_TERM, LONG_TERM),
            SPECULATION_LOSS_LEFT, Set.of(SPECULATION));

    /** No rows: a value built without them, as a hand-built test value is. */
    public static final SetOffRows NONE = new SetOffRows(List.of(), Map.of(), Map.of());

    /**
     * One row.
     *
     * @param row the head's name or the part's code
     * @param income its income before set-off, nil where it is a loss
     * @param housePropertyLossSetOff the year's house-property loss set off against it
     * @param otherSourcesLossSetOff the year's other-sources loss set off against it
     * @param afterCurrentYear what remained after the year's losses
     * @param broughtForwardSetOff the brought-forward losses set off against it
     * @param afterBroughtForward what remained after them
     */
    public record Row(String row, Money income, Money housePropertyLossSetOff, Money otherSourcesLossSetOff,
            Money afterCurrentYear, Money broughtForwardSetOff, Money afterBroughtForward) {

        /** The row's figures by {@link #ROW_COLUMNS}' names. */
        public Map<String, Money> byColumn() {
            List<Money> figures = List.of(income, housePropertyLossSetOff, otherSourcesLossSetOff, afterCurrentYear,
                    broughtForwardSetOff, afterBroughtForward);
            Map<String, Money> columns = new HashMap<>();
            for (int column = 0; column < ROW_COLUMNS.size(); column++) {
                columns.put(ROW_COLUMNS.get(column), figures.get(column));
            }
            return Map.copyOf(columns);
        }
    }

    public SetOffRows {
        if (rows == null || currentYearLoss == null || currentYearLossLeft == null) {
            throw new IllegalArgumentException("Set-off rows need their rows and the year's losses, empty for none");
        }
        rows = List.copyOf(rows);
        currentYearLoss = Map.copyOf(currentYearLoss);
        currentYearLossLeft = Map.copyOf(currentYearLossLeft);
    }
}
