package com.thiru.wealthlens.tax.engine.rules.validate;

import com.thiru.wealthlens.tax.engine.rules.declaration.AnswerKind;
import com.thiru.wealthlens.tax.engine.rules.declaration.DeclarationDefinition;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.filing.FieldSource;
import com.thiru.wealthlens.tax.engine.rules.filing.ItrFormSpec;
import com.thiru.wealthlens.tax.engine.rules.filing.ItrSchedule;
import com.thiru.wealthlens.tax.engine.rules.filing.ScheduleCell;
import com.thiru.wealthlens.tax.engine.rules.id.CellCode;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import java.time.MonthDay;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * I21 (DR 21 I8; W-092, D-654) — every cell a form's schedules place reads what the year's pack holds: each rule of a
 * {@code FromRules} is a rule of the year, each {@code FromCapitalGainsPart} a part the year declares, and each term of
 * a {@code SumOf} a cell the same form places, and each {@code FromDeclaration} an amount question of the year's catalogue. A cell reading what the year lacks would always show "unavailable", which
 * hides a misspelt code behind a true-looking reason. A {@code FromNodes} node is checked against the shipped nodes by
 * {@code ItrSchedulesTest}, since a pack holds no node registry.
 */
final class ItrScheduleReferences {

    private ItrScheduleReferences() {
    }

    static void check(RulePack pack, List<String> problems) {
        Set<CapitalGainsPart> declared = ReturnFactReferences.declaredParts(pack);
        for (ItrFormSpec form : pack.itrForms().values()) {
            Set<CellCode> placed = new HashSet<>();
            form.schedules().forEach(schedule -> {
                schedule.fields().forEach(field -> placed.add(field.cell().code()));
                schedule.groups().forEach(group -> group.fields().forEach(field -> placed.add(field.cell().code())));
            });
            for (ItrSchedule schedule : form.schedules()) {
                String where = "form " + form.code() + " " + schedule.code() + " ";
                schedule.fields().forEach(field -> {
                    checkCell(pack, declared, placed, where + field.path(), field.cell(), problems);
                    if (field.cell().source() instanceof FieldSource.FromItemFigure) {
                        problems.add(where + field.path() + " (" + field.cell().code()
                                + ") reads an item's figure outside a group, where there is no item (I21)");
                    }
                });
                schedule.groups().forEach(group -> group.fields().forEach(field -> checkCell(pack, declared, placed,
                        where + group.path() + "." + field.path(), field.cell(), problems)));
            }
        }
    }

    private static void checkCell(RulePack pack, Set<CapitalGainsPart> declared,
            Set<CellCode> placed, String reader, ScheduleCell cell, List<String> problems) {
        switch (cell.source()) {
            case FieldSource.FromRules rules -> rules.rules().stream().filter(rule -> !pack.rules().containsKey(rule))
                    .forEach(rule -> problems.add(reader + " (" + cell.code() + ") reads rule " + rule
                            + ", which is not a rule of " + pack.taxYear().label() + " (I21)"));
            case FieldSource.FromCapitalGainsParts parts -> parts.parts().stream().filter(part -> !declared.contains(part))
                    .forEach(part -> problems.add(reader + " (" + cell.code() + ") reads capital-gains part " + part
                            + ", which the year's CapitalGainsParts does not declare (I21)"));
            case FieldSource.SumOf sum -> sum.terms().stream().filter(term -> !placed.contains(term.cell()))
                    .forEach(term -> problems.add(reader + " (" + cell.code() + ") sums cell " + term.cell()
                            + ", which the form does not place (I21)"));
            case FieldSource.FromNodes nodes -> {
                // checked against the shipped nodes by a test: a pack holds no node registry
            }
            case FieldSource.FromTaxBasis basis -> {
                // a special rate is a run's code, checked as the packs load (FormCellVocabulary, W-489a3)
            }
            case FieldSource.FromCapitalGainsBuckets buckets -> checkBuckets(pack, declared, reader + " (" + cell.code() + ")", buckets,
                    problems);
            case FieldSource.FromSetOff _, FieldSource.FromItemFigure _, FieldSource.FromOtherSourceKinds _ -> {
                // set-off rows and columns and other-source kinds are the computation's, checked as the packs load
                // (FormCellVocabulary, W-489a3); an item's figure names by the persona tests
            }
            case FieldSource.Accrual accrual -> checkAccrual(declared, reader + " (" + cell.code() + ")", accrual, problems);
            case FieldSource.FromDeclaration question -> checkDeclaration(pack, reader + " (" + cell.code() + ")", question,
                    problems);
            case FieldSource.ManualEntry manual -> {
                // reads nothing
            }
        }
    }

    /** A cell of capital-gains buckets reads the year's parts, and names term rows that are rules of the year (W-632). */
    private static void checkBuckets(RulePack pack, Set<CapitalGainsPart> declared, String reader,
            FieldSource.FromCapitalGainsBuckets buckets, List<String> problems) {
        buckets.parts().stream().filter(part -> !declared.contains(part)).forEach(part -> problems.add(reader
                + " reads capital-gains part " + part + ", which the year's CapitalGainsParts does not declare (I21)"));
        Stream.concat(buckets.termRows().stream(), buckets.exceptTermRows().stream())
                .filter(row -> !pack.rules().containsKey(row)).forEach(row -> problems.add(reader + " names term row " + row
                        + ", which is not a rule of " + pack.taxYear().label() + " (I21)"));
    }

    /** An accrual cell's parts are the year's, and its period runs forward within the financial year (W-323). */
    private static void checkAccrual(Set<CapitalGainsPart> declared, String reader, FieldSource.Accrual accrual,
            List<String> problems) {
        if (accrual instanceof FieldSource.FromCapitalGainsAccrual gains) {
            gains.parts().stream().filter(part -> !declared.contains(part)).forEach(part -> problems.add(reader
                    + " reads capital-gains part " + part + ", which the year's CapitalGainsParts does not declare (I21)"));
        }
        if (inYearOrder(accrual.period().to()) < inYearOrder(accrual.period().from())) {
            problems.add(reader + " runs from " + accrual.period().from() + " back to " + accrual.period().to()
                    + "; a period runs forward within the financial year (I21)");
        }
    }

    /** A declared amount a cell reads is an amount question of the year's catalogue (W-258a). */
    private static void checkDeclaration(RulePack pack, String reader, FieldSource.FromDeclaration question,
            List<String> problems) {
        DeclarationDefinition asked = pack.declarations().get(question.code());
        if (asked == null) {
            problems.add(reader + " reads declaration " + question.code() + ", which is not in the year's declaration"
                    + " catalogue (I21)");
        } else if (asked.answerKind() != AnswerKind.AMOUNT) {
            problems.add(reader + " reads declaration " + question.code() + " as an amount, but the catalogue asks it as "
                    + asked.answerKind() + " (I21)");
        }
    }

    /** A day's place in a financial year that begins on 1 April. */
    private static int inYearOrder(MonthDay day) {
        return (day.getMonthValue() + 8) % 12 * 100 + day.getDayOfMonth();
    }
}
