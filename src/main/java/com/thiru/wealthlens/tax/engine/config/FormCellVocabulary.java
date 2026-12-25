package com.thiru.wealthlens.tax.engine.config;

import com.thiru.wealthlens.tax.engine.input.OtherSourceKind;
import com.thiru.wealthlens.tax.engine.pipeline.OtherSourcesHead;
import com.thiru.wealthlens.tax.engine.pipeline.SetOffRows;
import com.thiru.wealthlens.tax.engine.pipeline.SpecialRateId;
import com.thiru.wealthlens.tax.engine.rules.condition.HeadCode;
import com.thiru.wealthlens.tax.engine.rules.filing.FieldSource;
import com.thiru.wealthlens.tax.engine.rules.filing.ItrFormSpec;
import com.thiru.wealthlens.tax.engine.rules.filing.ItrSchedule;
import com.thiru.wealthlens.tax.engine.rules.filing.ScheduleCell;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleSet;
import com.thiru.wealthlens.tax.engine.rules.validate.PackValidationException;
import com.thiru.wealthlens.tax.engine.rules.validate.PackValidator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Every name a form's cell reads from a computation is one the engine produces (W-489a3, W-351c C-13): a set-off row and
 * its column, an other-source kind, a special rate. A run reads a name it did not produce as nil, which is right for a
 * part not held or a kind not received but would hide a misspelt name behind a true-looking ₹0, so the names are checked
 * once, as the packs load. The pack validator cannot: these names are the runner's, which {@code rules} may not see.
 */
final class FormCellVocabulary {

    private FormCellVocabulary() {
    }

    /**
     * @throws PackValidationException naming each cell that reads a name the engine never produces
     */
    static void check(RulePack pack) {
        Names names = Names.of(pack);
        List<String> problems = new ArrayList<>();
        for (ItrFormSpec form : pack.itrForms().values()) {
            for (ItrSchedule schedule : form.schedules()) {
                String where = "form " + form.code() + " " + schedule.code() + " ";
                schedule.fields().forEach(field -> check(names, where + field.path(), field.cell(), problems));
                schedule.groups().forEach(group -> group.fields().forEach(field -> check(names,
                        where + group.path() + "." + field.path(), field.cell(), problems)));
            }
        }
        if (!problems.isEmpty()) {
            throw new PackValidationException(pack.taxYear().label() + "'s forms read names the engine never produces:\n"
                    + String.join("\n", problems));
        }
    }

    private static void check(Names names, String where, ScheduleCell cell, List<String> problems) {
        String reader = where + " (" + cell.code() + ") reads ";
        switch (cell.source()) {
            case FieldSource.FromSetOff setOff -> setOff.rows().forEach(row -> {
                Set<String> columns = names.setOffRows().get(row);
                if (columns == null) {
                    problems.add(reader + "set-off row " + row + ", which no head, declared part or total is");
                } else if (!columns.contains(setOff.column())) {
                    problems.add(reader + "set-off column " + setOff.column() + " on row " + row + ", which has " + columns);
                }
            });
            case FieldSource.FromOtherSourceKinds kinds -> kinds.kinds().stream()
                    .filter(kind -> !names.otherSourceKinds().contains(kind))
                    .forEach(kind -> problems.add(reader + "other-source kind " + kind + ", which no item or sum is"));
            case FieldSource.FromTaxBasis basis -> basis.specialRate()
                    .filter(rate -> !names.specialRates().contains(rate))
                    .ifPresent(rate -> problems.add(reader + "special rate " + rate + ", which no rule of "
                            + RuleSetIds.RS_RATE_CG_SPECIAL + " charges"));
            default -> {
                // every other source names what the pack holds, checked by the pack validator (I21)
            }
        }
    }

    /** What a run of the year can produce, by the names a cell reads. */
    private record Names(Map<String, Set<String>> setOffRows, Set<String> otherSourceKinds, Set<String> specialRates) {

        static Names of(RulePack pack) {
            Set<String> headColumns = Set.copyOf(SetOffRows.ROW_COLUMNS);
            Map<String, Set<String>> rows = new HashMap<>(SetOffRows.TOTALS_ROWS);
            Arrays.stream(HeadCode.values()).filter(head -> head != HeadCode.CAPITAL_GAINS)
                    .forEach(head -> rows.put(head.name(), headColumns));
            rows.put(SetOffRows.SPECULATION_BUSINESS, headColumns);
            PackValidator.declaredParts(pack).forEach(part -> rows.put(part.value(), headColumns));
            Set<String> kinds = new HashSet<>(OtherSourcesHead.SUMS_APART_FROM_ITEMS);
            Arrays.stream(OtherSourceKind.values()).map(OtherSourceKind::name).forEach(kinds::add);
            Set<String> rates = Optional.ofNullable(pack.ruleSets().get(RuleSetIds.RS_RATE_CG_SPECIAL)).map(RuleSet::members)
                    .orElse(List.of()).stream().map(rule -> SpecialRateId.of(rule).value()).collect(Collectors.toSet());
            return new Names(Map.copyOf(rows), Set.copyOf(kinds), rates);
        }
    }
}
