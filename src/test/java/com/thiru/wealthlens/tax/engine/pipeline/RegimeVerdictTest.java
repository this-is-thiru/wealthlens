package com.thiru.wealthlens.tax.engine.pipeline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.rules.generated.RuleIds;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.json.JsonPackAssembler;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonFact;
import com.thiru.wealthlens.tax.engine.rules.regime.DisallowanceSetId;
import com.thiru.wealthlens.tax.engine.rules.timeline.ClasspathRulePackProvider;
import com.thiru.wealthlens.tax.engine.test.LockedInstruments;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * {@link NodeContext#inRegime} against the shipped packs (D-165): a rule the regime forbids is {@code Disallowed}
 * naming its set, a row written for other regimes is {@code ExcludedByRow}, and anything else applies.
 */
class RegimeVerdictTest {

    private static final RegimeCode NEW_TAX_REGIME = new RegimeCode("NEW_TAX_REGIME");
    private static final RegimeCode FIRST_SCHEDULE_RATES = new RegimeCode("FIRST_SCHEDULE_RATES");

    private static RegimeVerdict verdict(int year, RegimeCode regime, RuleId rule) {
        TaxYearId taxYear = TaxYearId.of(year);
        RulePack pack = new ClasspathRulePackProvider(
                        "rulepacks", Set.of(taxYear), new JsonPackAssembler(LockedInstruments.of(taxYear)))
                .load(taxYear);
        NodeContext ctx = NodeContext.forRun(pack, pack.regimes().get(regime), NodeHarness.plainTaxpayer());
        return ctx.inRegime(rule, pack.rule(rule).versions().getFirst());
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void inRegime_whenTheRegimesSetListsTheRule_isDisallowedNamingTheSetAndItsBasis(int year) {
        // When
        RegimeVerdict verdict = verdict(year, NEW_TAX_REGIME, RuleIds.SAL_TAX_ON_EMPLOYMENT);

        // Then — the set's version for the year rests on s.115BAC(2)(i) (TY 2025-26) or s.202(2)(a)
        assertThat(verdict.applies()).isFalse();
        assertThat(verdict).isInstanceOfSatisfying(RegimeVerdict.Disallowed.class, disallowed -> {
            assertThat(disallowed.set().id()).isEqualTo(new DisallowanceSetId("DIS-NEW-TAX-REGIME-NO-EXEMPTION"));
            assertThat(disallowed.whyNot())
                    .startsWith("disallowed in the NEW_TAX_REGIME regime: ")
                    .contains(year == 2025 ? "s.115BAC(2)(i)" : "s.202(2)(a)")
                    .endsWith("(" + RuleIds.REG_NEW_TAX_REGIME_NO_EXEMPTION + ")");
        });
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void inRegime_whenTheRowIsWrittenForOtherRegimes_isExcludedByTheRow(int year) {
        // When — s.19 Table Sl. 2(b) keys the amount on the regime; nothing forbids it
        RegimeVerdict verdict = verdict(year, NEW_TAX_REGIME, RuleIds.SAL_STANDARD_DEDUCTION_ANY_OTHER_CASE);

        // Then
        assertThat(verdict).isInstanceOf(RegimeVerdict.ExcludedByRow.class);
        assertThat(verdict.applies()).isFalse();
        assertThat(verdict.whyNot()).isEqualTo("not in the NEW_TAX_REGIME regime");
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void reason_whenTheRegimeForbidsTheRule_isRegimeDisallowsNamingTheRegimeOnly(int year) {
        // When
        Reason reason = verdict(year, NEW_TAX_REGIME, RuleIds.SAL_TAX_ON_EMPLOYMENT).reason();

        // Then — the provision stays in whyNot; the reason carries the regime alone (W-327a C3a)
        assertThat(reason).isEqualTo(new Reason(ReasonCodes.REGIME_DISALLOWS,
                Map.of("regime", new ReasonFact.RegimeFact(NEW_TAX_REGIME))));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void reason_whenTheRowIsWrittenForOtherRegimes_isRegimeExcludesRow(int year) {
        // When
        Reason reason = verdict(year, NEW_TAX_REGIME, RuleIds.SAL_STANDARD_DEDUCTION_ANY_OTHER_CASE).reason();

        // Then
        assertThat(reason).isEqualTo(new Reason(ReasonCodes.REGIME_EXCLUDES_ROW,
                Map.of("regime", new ReasonFact.RegimeFact(NEW_TAX_REGIME))));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void inRegime_whenTheRegimeReferencesNoSetListingIt_applies(int year) {
        // When — the regime outside s.202 references no disallowance set
        RegimeVerdict verdict = verdict(year, FIRST_SCHEDULE_RATES, RuleIds.SAL_TAX_ON_EMPLOYMENT);

        // Then
        assertThat(verdict).isInstanceOf(RegimeVerdict.Applies.class);
        assertThat(verdict.applies()).isTrue();
        assertThatThrownBy(verdict::whyNot).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no reason for not applying");
        assertThatThrownBy(verdict::reason).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no reason for not applying");
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void inRegime_whenTheRunWithholdsTheRule_isWithheldBeforeTheRegimeIsAsked(int year) {
        // Given — a rule the new regime would disallow, withheld in a run of it (W-118 C1a)
        TaxYearId taxYear = TaxYearId.of(year);
        RulePack pack = new ClasspathRulePackProvider(
                        "rulepacks", Set.of(taxYear), new JsonPackAssembler(LockedInstruments.of(taxYear)))
                .load(taxYear);
        NodeContext ctx = NodeContext.forRun(pack, pack.regimes().get(NEW_TAX_REGIME), NodeHarness.plainTaxpayer(),
                Set.of(RuleIds.SAL_TAX_ON_EMPLOYMENT));

        // When
        RegimeVerdict withheld = ctx.inRegime(RuleIds.SAL_TAX_ON_EMPLOYMENT,
                pack.rule(RuleIds.SAL_TAX_ON_EMPLOYMENT).versions().getFirst());
        RegimeVerdict other = ctx.inRegime(RuleIds.SAL_STANDARD_DEDUCTION_ANY_OTHER_CASE,
                pack.rule(RuleIds.SAL_STANDARD_DEDUCTION_ANY_OTHER_CASE).versions().getFirst());

        // Then — withholding answers first, says so in words and as a reason; another rule is asked as before
        assertThat(withheld).isInstanceOf(RegimeVerdict.Withheld.class);
        assertThat(withheld.applies()).isFalse();
        assertThat(withheld.whyNot()).isEqualTo("left out of this run to measure what the claim is worth");
        assertThat(withheld.reason()).isEqualTo(new Reason(ReasonCodes.CLAIM_WITHHELD, Map.of()));
        assertThat(other).isInstanceOf(RegimeVerdict.ExcludedByRow.class);
    }

    @Test
    void forRun_whenTheWithheldRulesAreNull_isRefused() {
        // Given
        TaxYearId taxYear = TaxYearId.of(2026);
        RulePack pack = new ClasspathRulePackProvider(
                        "rulepacks", Set.of(taxYear), new JsonPackAssembler(LockedInstruments.of(taxYear)))
                .load(taxYear);

        // When / Then
        assertThatThrownBy(() -> NodeContext.forRun(pack, pack.regimes().get(NEW_TAX_REGIME),
                NodeHarness.plainTaxpayer(), (Set<RuleId>) null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("the rules withheld (an empty set for none)");
    }
}
