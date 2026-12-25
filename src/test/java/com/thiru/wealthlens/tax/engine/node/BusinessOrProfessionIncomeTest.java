package com.thiru.wealthlens.tax.engine.node;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.thiru.wealthlens.tax.engine.input.Declaration;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.FilingFacts;
import com.thiru.wealthlens.tax.engine.pipeline.HeadsAfterSetOff;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.id.DeclarationCode;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.json.JsonPackAssembler;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.timeline.ClasspathRulePackProvider;
import com.thiru.wealthlens.tax.engine.test.LockedInstruments;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import com.thiru.wealthlens.tax.engine.trace.Notice;
import com.thiru.wealthlens.tax.engine.trace.Severity;
import com.thiru.wealthlens.tax.engine.trace.TraceAnnotation;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Business or profession income is asked, not computed (W-390b): a yes is refused, since a figure without that head would be
 * short (2025 s.26; 1961 s.28); an unanswered question is computed and said beside the slab line; a no is computed as before.
 */
class BusinessOrProfessionIncomeTest {

    private static final RegimeCode NEW_TAX_REGIME = new RegimeCode("NEW_TAX_REGIME");
    private static final DeclarationCode BUSINESS = new DeclarationCode("BUSINESS_OR_PROFESSION_INCOME");

    private static RulePack pack(int year) {
        TaxYearId taxYear = TaxYearId.of(year);
        return new ClasspathRulePackProvider(
                        "rulepacks", Set.of(taxYear), new JsonPackAssembler(LockedInstruments.of(taxYear)))
                .load(taxYear);
    }

    private static EngineInputs answering(Optional<Boolean> business) {
        EngineInputs plain = NodeHarness.plainTaxpayer();
        Map<DeclarationCode, Declaration> answers = business
                .<Map<DeclarationCode, Declaration>>map(yes -> Map.of(BUSINESS, new Declaration.YesNo(yes))).orElse(Map.of());
        FilingFacts filing = new FilingFacts(plain.filing().dueDate(), Optional.empty(), List.of(), Money.ZERO, List.of(),
                answers, Optional.empty(), Optional.empty());
        return new EngineInputs(plain.taxYear(), plain.regime(), plain.temporal(), plain.entered(), plain.assessee(),
                plain.family(), plain.ledgers(), plain.elections(), plain.capitalGains(), filing);
    }

    /** The set-off heads total 9,00,000, nothing at special rates. */
    private static NodeHarness harness(int year, Optional<Boolean> business) {
        return NodeHarness.with(pack(year)).regime(NEW_TAX_REGIME).inputs(answering(business))
                .given(NodeIds.SETOFF, new HeadsAfterSetOff(Money.of("900000"), Map.of()));
    }

    /** The slab node reads the rounded total income too. */
    private static NodeResult slab(Optional<Boolean> business) {
        return harness(2026, business).given(NodeIds.ROUND_TOTALINCOME, Money.of("900000")).run(new TaxByBasisNode());
    }

    @Test
    void grossTotalIncome_whenBusinessIncomeIsDeclared_isRefused() {
        // When / Then — no business but intraday share trades is computed (W-622), so the figure would leave the income out
        for (int year : List.of(2025, 2026)) {
            assertThatThrownBy(() -> harness(year, Optional.of(true)).run(new GrossTotalIncomeNode()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Income from a business or profession is not computed yet")
                    .hasMessageContaining("(W-622)");
        }
    }

    @Test
    void grossTotalIncome_whenNoBusinessIncomeIsDeclared_isTheSetOffTotal() {
        // When
        NodeResult result = harness(2026, Optional.of(false)).run(new GrossTotalIncomeNode());

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of("900000")));
    }

    @Test
    void grossTotalIncome_whenTheQuestionIsUnanswered_isTheSetOffTotal() {
        // When
        NodeResult result = harness(2026, Optional.empty()).run(new GrossTotalIncomeNode());

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of("900000")));
    }

    @Test
    void taxByBasis_whenTheQuestionIsUnanswered_saysSoOnTheSlabLine() {
        // When
        NodeResult result = slab(Optional.empty());

        // Then
        assertThat(result.annotations()).extracting(TraceAnnotation::sequence).containsExactly(1);
        assertThat(result.annotations().getFirst().notices()).extracting(Notice::severity, Notice::message)
                .contains(tuple(Severity.ACTION_REQUIRED,
                        "Business or profession income is not answered, so this tax assumes none; answer"
                                + " BUSINESS_OR_PROFESSION_INCOME to be told whether it can be computed."));
    }

    @Test
    void taxByBasis_whenTheQuestionIsAnswered_hasNoNoticeAboutIt() {
        // When
        NodeResult result = slab(Optional.of(false));

        // Then
        assertThat(result.annotations()).flatExtracting(TraceAnnotation::notices).extracting(Notice::message)
                .noneMatch(text -> text.contains("BUSINESS_OR_PROFESSION_INCOME"));
    }
}
