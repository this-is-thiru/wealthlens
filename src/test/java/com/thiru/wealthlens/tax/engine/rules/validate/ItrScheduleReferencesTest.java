package com.thiru.wealthlens.tax.engine.rules.validate;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.rules.condition.PersonType;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.filing.FieldSource;
import com.thiru.wealthlens.tax.engine.rules.filing.FurnishingOption;
import com.thiru.wealthlens.tax.engine.rules.filing.ItrFormSpec;
import com.thiru.wealthlens.tax.engine.rules.filing.ItrSchedule;
import com.thiru.wealthlens.tax.engine.rules.filing.ScheduleCell;
import com.thiru.wealthlens.tax.engine.rules.filing.ScheduleField;
import com.thiru.wealthlens.tax.engine.rules.id.CellCode;
import com.thiru.wealthlens.tax.engine.rules.id.DeclarationCode;
import com.thiru.wealthlens.tax.engine.rules.id.FurnishingManner;
import com.thiru.wealthlens.tax.engine.rules.id.ItrFormCode;
import com.thiru.wealthlens.tax.engine.rules.id.NodeId;
import com.thiru.wealthlens.tax.engine.rules.id.ReturnKind;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.ScheduleCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.pack.Explanations;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.registry.Provenance;
import com.thiru.wealthlens.tax.engine.rules.registry.VerificationLevel;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import java.net.URI;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** I21 (W-092, D-654): a schedule cell reads only what the year's pack holds, and sums only cells its form places. */
class ItrScheduleReferencesTest {

    private static final TaxYearId TY_2025_26 = TaxYearId.of(2025);
    private static final RulePack PACK = ShippedRulePacks.compile("rulepacks", Set.of(TY_2025_26)).load(TY_2025_26);
    private static final Provenance SOURCE = new Provenance(URI.create("https://example.invalid/w-092"),
            "Synthetic, tests only", LocalDate.of(2026, 11, 13), VerificationLevel.UNVERIFIED, "Nothing: synthetic");

    private static ScheduleCell cell(String code, FieldSource source) {
        return new ScheduleCell(new CellCode(code), code, source, ScheduleCell.Sign.AS_COMPUTED);
    }

    private static List<String> problems(ScheduleCell... cells) {
        List<ScheduleField> fields = new ArrayList<>();
        for (ScheduleCell cell : cells) {
            fields.add(new ScheduleField(cell.code().value(), cell));
        }
        ItrFormSpec form = new ItrFormSpec(new ItrFormCode("SYN-1"), "Synthetic", 1, Set.of(PersonType.INDIVIDUAL),
                Set.of(new ReturnKind("SYN_ORIGINAL")), List.of(), List.of(), Set.of(),
                List.of(new FurnishingOption(new FurnishingManner("SYN_ELECTRONIC"), List.of(), SOURCE)),
                List.of(new ItrSchedule(new ScheduleCode("S"), "Synthetic", fields, List.of(), SOURCE)), SOURCE);
        RulePack pack = new RulePack(PACK.taxYear(), PACK.layers(), PACK.instruments(), PACK.rules(), PACK.ruleSets(),
                PACK.components(), PACK.regimes(), PACK.disallowanceSets(), PACK.conditionSets(), PACK.funds(),
                PACK.declarations(), Map.of(form.code(), form), Explanations.none(), Map.of(), List.of());
        List<String> problems = new ArrayList<>();
        ItrScheduleReferences.check(pack, problems);
        return problems;
    }

    @Test
    void check_whenEveryCellReadsWhatTheYearHolds_findsNothing() {
        // When — a node, a rule of the year, a declared part, a sum of placed cells, an entry by hand
        List<String> problems = problems(
                cell("SYN_GROSS", new FieldSource.FromNodes(List.of(new NodeId("salary.gross")))),
                cell("SYN_DEDUCTION", new FieldSource.FromRules(List.of(new RuleId("SAL-STANDARD-DEDUCTION-NEW-TAX-REGIME")),
                        Optional.empty(), FieldSource.FromRules.NoneApplied.UNAVAILABLE)),
                cell("SYN_FARMING", new FieldSource.FromDeclaration(new DeclarationCode("NET_AGRICULTURAL_INCOME"))),
                cell("SYN_GAIN", new FieldSource.FromCapitalGainsParts(List.of(new CapitalGainsPart("LONG_TERM_LISTED_EQUITY")))),
                cell("SYN_NET", new FieldSource.SumOf(List.of(new FieldSource.SumOf.Term(new CellCode("SYN_GROSS"), false)))),
                cell("SYN_TAN", new FieldSource.ManualEntry("Enter it")));

        // Then
        assertThat(problems).isEmpty();
    }

    @Test
    void check_whenACellReadsARuleOrPartTheYearLacksOrSumsAnUnplacedCell_namesEach() {
        // When
        List<String> problems = problems(
                cell("SYN_RULE", new FieldSource.FromRules(List.of(new RuleId("SYN-NOT-A-RULE")), Optional.empty(),
                        FieldSource.FromRules.NoneApplied.UNAVAILABLE)),
                cell("SYN_PART", new FieldSource.FromCapitalGainsParts(List.of(new CapitalGainsPart("SYN_NOT_A_PART")))),
                cell("SYN_SUM", new FieldSource.SumOf(List.of(new FieldSource.SumOf.Term(new CellCode("SYN_ABSENT"), true)))));

        // Then
        assertThat(problems).containsExactly(
                "form SYN-1 S SYN_RULE (SYN_RULE) reads rule SYN-NOT-A-RULE, which is not a rule of 2025-26 (I21)",
                "form SYN-1 S SYN_PART (SYN_PART) reads capital-gains part SYN_NOT_A_PART, which the year's"
                        + " CapitalGainsParts does not declare (I21)",
                "form SYN-1 S SYN_SUM (SYN_SUM) sums cell SYN_ABSENT, which the form does not place (I21)");
    }
    @Test
    void check_whenACellReadsAQuestionTheYearDoesNotAskOrAsksYesOrNo_namesEach() {
        // When — W-258a: a declared amount must be an amount question of the year's catalogue
        List<String> problems = problems(
                cell("SYN_UNASKED", new FieldSource.FromDeclaration(new DeclarationCode("SYN_NOT_ASKED"))),
                cell("SYN_YES_NO", new FieldSource.FromDeclaration(new DeclarationCode("DIRECTOR_IN_COMPANY"))));

        // Then
        assertThat(problems).containsExactly(
                "form SYN-1 S SYN_UNASKED (SYN_UNASKED) reads declaration SYN_NOT_ASKED, which is not in the year's"
                        + " declaration catalogue (I21)",
                "form SYN-1 S SYN_YES_NO (SYN_YES_NO) reads declaration DIRECTOR_IN_COMPANY as an amount, but the catalogue"
                        + " asks it as YES_NO (I21)");
    }

    @Test
    void check_whenABucketCellNamesATermRowTheYearLacks_namesIt() {
        // When — W-632: a row read and a row left out, each beside one the year has
        List<CapitalGainsPart> parts = List.of(new CapitalGainsPart("LONG_TERM_OTHER"));
        List<RuleId> rows = List.of(new RuleId("CG-TERM-BOND-LISTED"), new RuleId("SYN-NOT-A-RULE"));
        List<String> problems = problems(
                cell("SYN_ONLY", new FieldSource.FromCapitalGainsBuckets(parts, "gain", rows, List.of())),
                cell("SYN_BUT", new FieldSource.FromCapitalGainsBuckets(parts, "gain", List.of(), rows)));

        // Then
        assertThat(problems).containsExactly(
                "form SYN-1 S SYN_ONLY (SYN_ONLY) names term row SYN-NOT-A-RULE, which is not a rule of 2025-26 (I21)",
                "form SYN-1 S SYN_BUT (SYN_BUT) names term row SYN-NOT-A-RULE, which is not a rule of 2025-26 (I21)");
    }

    @Test
    void check_whenAnItemFigureIsPlacedOutsideAGroup_refusesIt() {
        // When
        List<String> problems = problems(cell("SYN_AV", new FieldSource.FromItemFigure("annualValue", Optional.empty())));

        // Then
        assertThat(problems).containsExactly(
                "form SYN-1 S SYN_AV (SYN_AV) reads an item's figure outside a group, where there is no item (I21)");
    }

    @Test
    void check_whenAnAccrualCellReadsAnUndeclaredPartOrRunsBackwards_namesEach() {
        // When — the form's own periods pass, across the year's turn too (16/12 to 15/3); a part the year lacks, and a
        // period from 16/9 back to 15/6, do not (W-323)
        List<String> problems = problems(
                cell("SYN_F_IV", new FieldSource.FromCapitalGainsAccrual(List.of(new CapitalGainsPart("SHORT_TERM_LISTED_EQUITY")),
                        new FieldSource.Period(MonthDay.of(12, 16), MonthDay.of(3, 15)), "afterBroughtForward")),
                cell("SYN_F_PART", new FieldSource.FromCapitalGainsAccrual(List.of(new CapitalGainsPart("SYN_NOT_A_PART")),
                        new FieldSource.Period(MonthDay.of(4, 1), MonthDay.of(6, 15)), "afterBroughtForward")),
                cell("SYN_OS_BACK", new FieldSource.FromOtherSourceAccrual(List.of("DIVIDEND"),
                        new FieldSource.Period(MonthDay.of(9, 16), MonthDay.of(6, 15)))));

        // Then
        assertThat(problems).containsExactly(
                "form SYN-1 S SYN_F_PART (SYN_F_PART) reads capital-gains part SYN_NOT_A_PART, which the year's"
                        + " CapitalGainsParts does not declare (I21)",
                "form SYN-1 S SYN_OS_BACK (SYN_OS_BACK) runs from --09-16 back to --06-15; a period runs forward within the"
                        + " financial year (I21)");
    }
}
