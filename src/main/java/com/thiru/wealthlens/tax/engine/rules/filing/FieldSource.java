package com.thiru.wealthlens.tax.engine.rules.filing;

import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.id.CellCode;
import com.thiru.wealthlens.tax.engine.rules.id.DeclarationCode;
import com.thiru.wealthlens.tax.engine.rules.id.NodeId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import java.time.MonthDay;
import java.util.List;
import java.util.Optional;

/**
 * Where a schedule cell's figure comes from (DR 21 I5; W-092 C3a, D-654). Data, not code: a new form that reuses a cell
 * needs no mapping code. A cell the computation cannot produce says so, as {@link ManualEntry}.
 */
public sealed interface FieldSource {

    /**
     * The sum of computed nodes' amounts — one node, or several where the form's figure is a total the engine keeps
     * apart, as gross salary is {@code salary.gross} and the medical-travel perquisite (Q1a, D-654).
     */
    record FromNodes(List<NodeId> nodes) implements FieldSource {
        public FromNodes {
            if (nodes == null || nodes.isEmpty()) {
                throw new IllegalArgumentException("FromNodes names at least one node");
            }
            nodes = List.copyOf(nodes);
        }
    }

    /**
     * Tax before rebate on one basis, as {@code tax.bybasis} keeps it (Q3a, D-654; Q7a, D-655): at the slab rates, at one
     * special rate, at every special rate together, or at every rate — slab and special — together (ITR-1 D1).
     *
     * @param basis which of the three
     * @param specialRate the rate, present exactly for {@link Basis#SPECIAL_RATE}
     */
    record FromTaxBasis(Basis basis, Optional<String> specialRate) implements FieldSource {

        /** The part of the tax by basis a cell reads. */
        public enum Basis { SLAB_RATES, SPECIAL_RATE, ALL_SPECIAL_RATES, ALL_RATES }

        public FromTaxBasis {
            if (basis == null || specialRate == null || specialRate.isPresent() != (basis == Basis.SPECIAL_RATE)) {
                throw new IllegalArgumentException("FromTaxBasis names a special rate exactly when its basis is SPECIAL_RATE");
            }
        }
    }

    /**
     * The sum of the trace's figures for these rules. A list, because one cell can be filled by a different row in
     * each regime — the standard deduction is one row in the new regime and another in the old. Where {@code kind} is
     * present only lines of that step kind are added: a set-off row writes a MEASURE line for the amount allowed and a
     * SET_OFF line for the amount taken, the same figure, so a cell reads one (D-658).
     *
     * @param rules the rows
     * @param kind the step kind of the lines read, such as {@code SET_OFF}; empty for every line
     * @param noneApplied what the cell reads where none of the rows applied in the run
     */
    record FromRules(List<RuleId> rules, Optional<String> kind, NoneApplied noneApplied) implements FieldSource {

        /**
         * What a cell reads where none of its rows applied. {@link #UNAVAILABLE} by default: the figure is then not
         * computed. {@link #NIL} where a row not applying is itself the computed answer — the rebate on agricultural income
         * is nil when no row of {@code RS-RATE-AGRICULTURAL} holds (W-258a C1a, D-779).
         */
        public enum NoneApplied { UNAVAILABLE, NIL }

        public FromRules {
            if (rules == null || rules.isEmpty() || kind == null || noneApplied == null) {
                throw new IllegalArgumentException("FromRules names at least one rule, its kind or none, and what it reads"
                        + " where none applied");
            }
            rules = List.copyOf(rules);
        }
    }

    /**
     * An amount the person declared, such as net agricultural income (ITR-2 Part B-TI 14, Schedule EI 2(iv); W-258a C2a,
     * D-779). A question left unanswered leaves the cell unavailable, never nil.
     *
     * @param code an amount question of the year's declaration catalogue (I21)
     */
    record FromDeclaration(DeclarationCode code) implements FieldSource {
        public FromDeclaration {
            if (code == null) {
                throw new IllegalArgumentException("FromDeclaration names the question");
            }
        }
    }

    /**
     * The sum of parts of the year's capital gains, as the computed return states them — several where the form groups
     * them by rate, as "long-term chargeable @ 12.5%" holds s.112A's part and s.112's (Q8a, D-655).
     */
    record FromCapitalGainsParts(List<CapitalGainsPart> parts) implements FieldSource {
        public FromCapitalGainsParts {
            if (parts == null || parts.isEmpty()) {
                throw new IllegalArgumentException("FromCapitalGainsParts names at least one part");
            }
            parts = List.copyOf(parts);
        }
    }

    /** The sum of other cells of the same form, each added or, where {@code subtract}, taken away. */
    record SumOf(List<Term> terms) implements FieldSource {
        public SumOf {
            if (terms == null || terms.isEmpty()) {
                throw new IllegalArgumentException("SumOf names at least one cell");
            }
            terms = List.copyOf(terms);
        }

        /** One cell of a sum. */
        public record Term(CellCode cell, boolean subtract) {
            public Term {
                if (cell == null) {
                    throw new IllegalArgumentException("A SumOf term names a cell");
                }
            }
        }
    }

    /**
     * One figure of the item a {@link ScheduleGroup} is repeating over, such as a house property's {@code annualValue}
     * (W-093a C1a, D-658). Read only inside a group (I21).
     *
     * @param figure the figure
     * @param ifNone what the person is told where the item has no such figure, such as a sale the cap on tax does not reach (W-635)
     */
    record FromItemFigure(String figure, Optional<String> ifNone) implements FieldSource {
        public FromItemFigure {
            if (figure == null || figure.isBlank()) {
                throw new IllegalArgumentException("FromItemFigure names the item's figure");
            }
            if (ifNone == null || ifNone.filter(String::isBlank).isPresent()) {
                throw new IllegalArgumentException("FromItemFigure's ifNone is a sentence or absent");
            }
        }
    }

    /**
     * The gross income from other sources of these kinds, added together — Schedule OS's rows are by kind, not by item
     * (W-093a, D-658).
     */
    record FromOtherSourceKinds(List<String> kinds) implements FieldSource {
        public FromOtherSourceKinds {
            if (kinds == null || kinds.isEmpty()) {
                throw new IllegalArgumentException("FromOtherSourceKinds names at least one kind");
            }
            kinds = List.copyOf(kinds);
        }
    }

    /**
     * A figure of the capital-gains buckets whose gain went to these parts, added together — Schedule CG's rows are totals
     * by category, each category a part (W-093a Q1a, D-658). Where a form divides a part by the kind of asset, as it asks for listed
     * securities apart, a cell names the holding-period rows that tell the kinds apart (W-632).
     *
     * @param parts the parts
     * @param figure {@code consideration}, {@code costOfAcquisition}, {@code costOfImprovement}, {@code transferExpenditure},
     *     {@code gain}, {@code exemption}, {@code gainAfterExemption} or {@code excessTax}
     * @param termRows only the buckets whose term one of these {@code RS-CG-TERM} rows decided; empty for every bucket
     * @param exceptTermRows every bucket but those whose term one of these rows decided; empty for none left out
     */
    record FromCapitalGainsBuckets(List<CapitalGainsPart> parts, String figure, List<RuleId> termRows,
            List<RuleId> exceptTermRows) implements FieldSource {

        /** The kind under which the buckets of a part are handed to the mapper. */
        public static String itemKindOf(CapitalGainsPart part) {
            return "CAPITAL_GAINS_BUCKET " + part.value();
        }

        /** The kind under which the buckets of a part whose term this row decided are handed to the mapper. */
        public static String itemKindOf(CapitalGainsPart part, RuleId termRow) {
            return itemKindOf(part) + " " + termRow.value();
        }

        public FromCapitalGainsBuckets {
            if (parts == null || parts.isEmpty() || figure == null || figure.isBlank()) {
                throw new IllegalArgumentException("FromCapitalGainsBuckets names at least one part and its figure");
            }
            if (termRows == null || exceptTermRows == null || !termRows.isEmpty() && !exceptTermRows.isEmpty()) {
                throw new IllegalArgumentException("FromCapitalGainsBuckets names the term rows it reads or those it leaves out,"
                        + " not both; an empty list for none");
            }
            parts = List.copyOf(parts);
            termRows = List.copyOf(termRows);
            exceptTermRows = List.copyOf(exceptTermRows);
        }
    }

    /**
     * A column of set-off, added over rows — Schedules CYLA, BFLA and CFL (W-093a Q4a, Q5a; D-658). A row is a head by
     * its name or a capital-gains part by its code, or one of the loss rows; a row the run does not hold adds nothing.
     *
     * @param rows the rows added together, such as both long-term parts for "long-term capital gain @ 12.5%"
     * @param column the column, such as {@code afterCurrentYear}
     */
    record FromSetOff(List<String> rows, String column) implements FieldSource {
        public FromSetOff {
            if (rows == null || rows.isEmpty() || column == null || column.isBlank()) {
                throw new IllegalArgumentException("FromSetOff names at least one row and its column");
            }
            rows = List.copyOf(rows);
        }
    }

    /**
     * A figure for one period of the year, as ITR-2's accrual tables print them — Schedule CG item F and Schedule OS item
     * 10, the break-up the s.425(4) / s.234C relief rests on (W-323, D-662). The period is the form's, held in the cell.
     */
    sealed interface Accrual extends FieldSource {

        /** The days of the financial year the figure covers. */
        Period period();
    }

    /**
     * The days from {@code from} to {@code to}, both included, within one financial year — "From 16/6 to 15/9".
     *
     * @param from the first day; a day before 1 April falls in the year's last three months
     * @param to the last day, on or after {@code from} in the year's order
     */
    record Period(MonthDay from, MonthDay to) {
        public Period {
            if (from == null || to == null) {
                throw new IllegalArgumentException("A period names its first and last day");
            }
        }
    }

    /**
     * The gains of the capital-gains buckets of these parts transferred in the period — a CG F row. The form takes the row
     * from BFLA, after set-off, so it is read only where the parts' {@code settledColumn} of set-off equals their gains
     * (W-323 C1a).
     *
     * @param parts the parts the row holds
     * @param period the period
     * @param settledColumn the set-off column the row is taken from, such as {@code afterBroughtForward}
     */
    record FromCapitalGainsAccrual(List<CapitalGainsPart> parts, Period period, String settledColumn) implements Accrual {
        public FromCapitalGainsAccrual {
            if (parts == null || parts.isEmpty() || period == null || settledColumn == null || settledColumn.isBlank()) {
                throw new IllegalArgumentException("FromCapitalGainsAccrual names its parts, its period and the set-off"
                        + " column the row is taken from");
            }
            parts = List.copyOf(parts);
        }
    }

    /**
     * The gross income from other sources of these kinds received in the period — an OS 10 row; read only where every such
     * item carries the date it was received (W-323 C2a).
     */
    record FromOtherSourceAccrual(List<String> kinds, Period period) implements Accrual {
        public FromOtherSourceAccrual {
            if (kinds == null || kinds.isEmpty() || period == null) {
                throw new IllegalArgumentException("FromOtherSourceAccrual names its kinds and its period");
            }
            kinds = List.copyOf(kinds);
        }
    }

    /** Deliberately not derived: the person enters it, and is told why and what. */
    record ManualEntry(String guidance) implements FieldSource {
        public ManualEntry {
            if (guidance == null || guidance.isBlank()) {
                throw new IllegalArgumentException("A ManualEntry tells the person what to enter and why");
            }
        }
    }
}
