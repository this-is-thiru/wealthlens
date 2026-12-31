package com.thiru.wealthlens.tax.engine.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CarriedCapitalLoss;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.FilingFacts;
import com.thiru.wealthlens.tax.engine.input.LedgerSnapshot;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.tax.engine.test.CapitalGainsHarness;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** What of the year's untaxed long-term gain is unused: 1,25,000 less the gain left after losses (W-967). */
class TaxFreeGainTest {

    private static final TaxYearId THIS_YEAR = TaxYearId.of(2026);
    private static final TaxCalculator CALCULATOR = new TaxCalculator(new TaxLaw(ShippedRulePacks.compile("rulepacks", Set.of(THIS_YEAR))));
    private static final LocalDate DUE = LocalDate.of(2027, 7, 31);

    private static EngineInputs year(EnteredFacts entered, Map<TaxYearId, CarriedCapitalLoss> brought, CapitalGainsInput gains, LocalDate asOf) {
        EngineInputs plain = NodeHarness.plainTaxpayer();
        LedgerSnapshot none = LedgerSnapshot.empty();
        LedgerSnapshot ledgers = new LedgerSnapshot(none.leaveTravelByBlock(), none.deductionAllowedIn(), none.retirementAllowedBefore(),
                none.housePropertyLossCarriedForward(), none.educationLoanInterestFirstYear(), brought);
        return new EngineInputs(THIS_YEAR, plain.regime(), TemporalContext.forTaxYear(THIS_YEAR, asOf), entered, plain.assessee(),
                plain.family(), ledgers, plain.elections(), gains, FilingFacts.notYetFurnished(DUE));
    }

    private static CapitalGainsInput longTermSale(String value, String cost) {
        CapitalGainsInput.SideVenue venue = new CapitalGainsInput.SideVenue(Optional.of("NSE"), Optional.of("DELIVERY"));
        return CapitalGainsHarness.inputOf(new CapitalGainsInput.Bucket(Money.of(value), Money.of(cost), List.of(),
                new CapitalGainsInput.BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE", Optional.empty(), LocalDate.of(2024, 5, 1),
                        LocalDate.of(2026, 5, 2), venue, venue, Map.of(), Optional.empty(), Optional.empty(),
                        CapitalGainsInput.DateBound.EXACT, "UNSTATED"),
                Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()));
    }

    private static Money left(Map<TaxYearId, CarriedCapitalLoss> brought, CapitalGainsInput gains) {
        List<TaxFreeGain> free = CALCULATOR.taxFreeGains(year(EnteredFacts.none(), brought, gains, LocalDate.of(2026, 9, 21)));
        assertThat(free).extracting(TaxFreeGain::rule).containsExactly("RATE-CG-LONG-LISTED-EQUITY");
        return free.getFirst().left();
    }

    @Test
    void taxFreeGains_whenPartIsUsed_leavesTheRest() {
        // When / Then
        assertThat(left(Map.of(), NodeHarness.plainTaxpayer().capitalGains())).isEqualTo(Money.of("125000"));
        assertThat(left(Map.of(), longTermSale("130000", "100000"))).isEqualTo(Money.of("95000"));
        assertThat(left(Map.of(), longTermSale("400000", "100000"))).isEqualTo(Money.ZERO);
    }

    @Test
    void taxFreeGains_whenACarriedLossTakesTheGain_leavesItUnused() {
        // Given — 20,000 of an earlier long-term loss leaves 10,000 of the 30,000 gained
        CarriedCapitalLoss loss = new CarriedCapitalLoss(Money.ZERO, Money.of("20000"), Money.ZERO, Money.ZERO, true);

        // When / Then
        assertThat(left(Map.of(TaxYearId.of(2025), loss), longTermSale("130000", "100000"))).isEqualTo(Money.of("115000"));
    }
}
