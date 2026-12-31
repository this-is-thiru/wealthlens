package com.thiru.wealthlens.tax.engine.node;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.input.AdditionalSalaryShare;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.LumpSumReceipt;
import com.thiru.wealthlens.tax.engine.input.LumpSumReceipt.Nature;
import com.thiru.wealthlens.tax.engine.pipeline.TaxByBasis;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleSet;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * A year whose pack holds no relief row refuses what was entered for the relief rather than tax it without the relief
 * unasked (W-089a, W-089a1). Both shipped years hold rows since W-089a2, so the year here is TY 2026-27's pack with the
 * relief sets emptied — a law that lapses, as data.
 */
class ArrearsReliefNodeTest {

    private static final TaxYearId TY_2026_27 = TaxYearId.of(2026);

    @Test
    void evaluate_whenTheYearHoldsNoArrearsRow_refusesTheShareNamingTheYear() {
        // Given
        AdditionalSalaryShare share = new AdditionalSalaryShare(TaxYearId.of(2024), Money.of("200000"),
                Money.of("100000"), Money.of("130000"));

        // When / Then
        assertThatThrownBy(() -> harness(List.of(share), List.of()).run(new ArrearsReliefNode()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("salary received in arrears or in advance is not computed for " + TY_2026_27.label());
    }

    @Test
    void evaluate_whenTheYearHoldsNoReceiptRow_refusesTheReceiptNamingTheYear() {
        // Given
        LumpSumReceipt pension = new LumpSumReceipt(Nature.COMMUTED_PENSION, Money.of("300000"), Optional.empty(),
                Optional.empty(), false, List.of());

        // When / Then
        assertThatThrownBy(() -> harness(List.of(), List.of(pension)).run(new ArrearsReliefNode()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("received in one sum is not computed for " + TY_2026_27.label());
    }

    /** TY 2026-27, tax payable 1,92,400 on 19,25,000, with the relief sets emptied. */
    private static NodeHarness harness(List<AdditionalSalaryShare> shares, List<LumpSumReceipt> receipts) {
        return NodeHarness.with(withoutReliefRows(ShippedRulePacks.compile("rulepacks", Set.of(TY_2026_27)).load(TY_2026_27)))
                .regime(new RegimeCode("NEW_TAX_REGIME"))
                .inputs(inputs(shares, receipts))
                .given(NodeIds.TAX_AFTERREBATE, TaxByBasis.atSlabRatesOnly(Money.of("185000")))
                .given(NodeIds.TAX_SURCHARGE, Money.ZERO)
                .given(NodeIds.TAX_CESS, Money.of("7400"))
                .given(NodeIds.ROUND_TOTALINCOME, Money.of("1925000"));
    }

    private static RulePack withoutReliefRows(RulePack whole) {
        Map<RuleSetId, RuleSet> sets = new LinkedHashMap<>(whole.ruleSets());
        for (RuleSetId id : List.of(RuleSetIds.RS_REL_ARREARS, RuleSetIds.RS_REL_ARREARS_RECEIPT)) {
            RuleSet set = sets.get(id);
            sets.put(id, new RuleSet(id, set.selection(), set.ground(), List.of()));
        }
        return new RulePack(whole.taxYear(), whole.layers(), whole.instruments(), whole.rules(), sets, whole.components(),
                whole.regimes(), whole.disallowanceSets(), whole.conditionSets(), whole.funds(), whole.declarations(),
                whole.itrForms(), whole.explanations(), whole.certificates(), whole.claims());
    }

    private static EngineInputs inputs(List<AdditionalSalaryShare> shares, List<LumpSumReceipt> receipts) {
        EngineInputs plain = NodeHarness.plainTaxpayer();
        EnteredFacts entered = new EnteredFacts(List.of(), List.of(), List.of(), List.of(), Optional.empty(), List.of(),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of(), Optional.empty(), List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of(), Optional.empty(), Optional.empty(), List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of(), List.of(), Optional.empty(), List.of(), shares, receipts, List.of(), List.of(), List.of(), List.of());
        return new EngineInputs(TY_2026_27, plain.regime(), TemporalContext.forTaxYear(TY_2026_27, TY_2026_27.startsOn()),
                entered, plain.assessee(), plain.family(), plain.ledgers(), plain.elections(), plain.capitalGains(),
                plain.filing());
    }
}
