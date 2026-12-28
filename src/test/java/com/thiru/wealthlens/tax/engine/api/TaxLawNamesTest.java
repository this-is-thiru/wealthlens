package com.thiru.wealthlens.tax.engine.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.timeline.ClasspathRulePackProvider;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** What the shipped years call their rules and what they let a person choose (W-813, W-814), read by hand from the timeline's own files. */
class TaxLawNamesTest {

    private static final Set<TaxYearId> YEARS = ClasspathRulePackProvider.shippedYears("rulepacks");
    private static final TaxLaw LAW = new TaxLaw(ShippedRulePacks.compile("rulepacks", YEARS));

    /** An answer that names the rule of a line would fail on a rule without a name. */
    @Test
    void ruleName_whenARuleCanMakeALine_isInEveryShippedYear() throws IOException {
        // Given — the rules the content says never make a line
        Set<String> notALine;
        try (InputStream content = getClass().getResourceAsStream("/rulepacks/timeline/content/explanations.json")) {
            notALine = StreamSupport.stream(JsonMapper.builder().build().readTree(content).get("notALine").spliterator(), false)
                    .map(entry -> entry.get("rule").asString()).collect(Collectors.toSet());
        }

        // When / Then
        assertThat(YEARS).isNotEmpty().allSatisfy(year -> assertThat(LAW.pack(year).rules().keySet().stream().map(RuleId::value)
                .filter(rule -> !notALine.contains(rule))).isNotEmpty().allSatisfy(rule -> assertThat(LAW.ruleName(year, rule)).isNotBlank()));
    }

    @Test
    void ruleName_whenTwoRulesAreJoined_namesBoth() {
        assertThat(LAW.ruleName(TaxYearId.of(2026), "DED-HEALTH-FAMILY + DED-HEALTH-PARENTS"))
                .isEqualTo("Health insurance and care for you and your family and Health insurance and care for your parents");
    }

    /** W-818: an answer of the pay change names whatever may move, and the provident fund that follows basic pay. */
    @Test
    void payNames_whenAYearShips_nameEveryAmountThatMayMove() {
        assertThat(YEARS).isNotEmpty().allSatisfy(year -> {
            PayChoices choices = LAW.payChoices(year);
            assertThat(LAW.payNames(year).keySet()).containsAll(Stream.of(choices.pay(), choices.funds(), choices.contributions())
                    .flatMap(List::stream).map(PayChoices.Choice::code).toList()).contains("RECOGNISED_PROVIDENT_FUND");
        });
        // exec/components/BASIC.json and exec/funds/RECOGNISED_PROVIDENT_FUND.json
        assertThat(LAW.payNames(TaxYearId.of(2026))).containsEntry("BASIC", "Basic salary")
                .containsEntry("RECOGNISED_PROVIDENT_FUND", "The employer's contribution to a recognised provident fund");
    }

    @Test
    void payChoices_whenAYearShips_listsPayFundsAndOwnContributionsApart() {
        // When
        PayChoices choices = LAW.payChoices(TaxYearId.of(2026));

        // Then — exec/components: BASIC and HRA are SALARY; PROFESSIONAL_TAX is STATUTORY_DEDUCTION, so in no list
        assertThat(choices.pay()).contains(new PayChoices.Choice("BASIC", "Basic salary"), new PayChoices.Choice("HRA", "House rent allowance"))
                .extracting(PayChoices.Choice::code).doesNotContain("EMPLOYEE_NPS", "PROFESSIONAL_TAX");
        // exec/funds, less the provident fund, which follows basic pay
        assertThat(choices.funds()).containsExactly(
                new PayChoices.Choice("APPROVED_SUPERANNUATION_FUND", "The employer's contribution to an approved superannuation fund"),
                new PayChoices.Choice("NOTIFIED_PENSION_SCHEME", "The employer's contribution to your NPS account"));
        assertThat(choices.contributions()).extracting(PayChoices.Choice::code).containsExactlyInAnyOrder("EMPLOYEE_NPS", "EMPLOYEE_PF",
                "EMPLOYEE_SUPERANNUATION", "GOVERNMENT_DEFERRED_ANNUITY");
    }
}
