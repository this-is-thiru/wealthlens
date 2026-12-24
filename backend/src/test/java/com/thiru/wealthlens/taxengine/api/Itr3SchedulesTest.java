package com.thiru.wealthlens.taxengine.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.taxengine.input.CapitalGainsInput;
import com.thiru.wealthlens.taxengine.input.CapitalGainsInput.Charge;
import com.thiru.wealthlens.taxengine.input.CapitalGainsInput.ChargeSide;
import com.thiru.wealthlens.taxengine.input.CarriedSpeculationLoss;
import com.thiru.wealthlens.taxengine.input.Declaration;
import com.thiru.wealthlens.taxengine.input.EngineInputs;
import com.thiru.wealthlens.taxengine.input.FilingFacts;
import com.thiru.wealthlens.taxengine.input.IntradayTrade;
import com.thiru.wealthlens.taxengine.input.LedgerSnapshot;
import com.thiru.wealthlens.taxengine.rules.id.DeclarationCode;
import com.thiru.wealthlens.taxengine.rules.id.RegimeCode;
import com.thiru.wealthlens.taxengine.rules.id.ReturnKind;
import com.thiru.wealthlens.taxengine.rules.id.TaxYearId;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxengine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.taxengine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.taxengine.test.Fixtures;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * ITR-3's boxes for a year of intraday trades, TY 2025-26 (W-627a; Gazette 2026/271436 pp.83 – 131). Every figure is worked by
 * hand in {@code docs/taxplanning-build/plans/W-627.md}: a salary of 20,00,000 after the 75,000 standard deduction, and shares
 * bought for 10,00,000 and sold the same day, with charges of 1,000.
 */
class Itr3SchedulesTest {

    private static final TaxYearId YEAR = TaxYearId.of(2025);
    private static final LocalDate DUE = LocalDate.of(2026, 8, 31);
    private static final TaxLaw LAW = new TaxLaw(ShippedRulePacks.compile("rulepacks", Set.of(YEAR)));
    private static final TaxCalculator CALCULATOR = new TaxCalculator(LAW);

    @ParameterizedTest(name = "sold for {0}, {1} brought in, furnished {2}")
    @CsvSource({
        // 10,50,000 − 10,00,000 − 1,000 = 49,000; 20,00,000 + 49,000 = 20,49,000
        "1050000, 0, 2026-08-31, "
                + "BP.A.1=49000 BP.A.2a=49000 BP.B.39=49000 BP.B.42=49000 BP.D=49000 BP.E.ii.1=49000 "
                + "BP.E.ii.3=49000 CYLA.v.1=49000 CYLA.v.2=0 CYLA.v.4=0 CYLA.v.5=49000 BFLA.iv.1=49000 BFLA.iv.2=0 "
                + "BFLA.iv.5=49000 BFLA.xv.2=0 BFLA.xvi.5=2049000 CFL.xix.6=0 B-TI.1=2000000 B-TI.3ii=49000 "
                + "B-TI.3v=49000 B-TI.6=2049000 B-TI.10=2049000 B-TI.14=2049000",
        // 9,52,000 − 10,00,000 − 1,000 = −49,000, kept from the salary and carried forward
        "952000, 0, 2026-08-31, "
                + "BP.A.1=-49000 BP.A.2a=-49000 BP.B.39=-49000 BP.B.42=-49000 BP.D=-49000 BP.E.ii.1=0 BP.E.ii.3=0 "
                + "CYLA.v.1=0 CYLA.v.2=0 CYLA.v.4=0 CYLA.v.5=0 BFLA.iv.1=0 BFLA.iv.2=0 BFLA.iv.5=0 BFLA.xv.2=0 "
                + "BFLA.xvi.5=2000000 CFL.xix.6=49000 B-TI.1=2000000 B-TI.3ii=0 B-TI.3v=0 B-TI.6=2000000 "
                + "B-TI.10=2000000 B-TI.14=2000000",
        // the same loss on a late return is not carried forward (1961 s.80)
        "952000, 0, 2026-09-15, "
                + "BP.A.1=-49000 BP.A.2a=-49000 BP.B.39=-49000 BP.B.42=-49000 BP.D=-49000 BP.E.ii.1=0 BP.E.ii.3=0 "
                + "CYLA.v.1=0 CYLA.v.2=0 CYLA.v.4=0 CYLA.v.5=0 BFLA.iv.1=0 BFLA.iv.2=0 BFLA.iv.5=0 BFLA.xv.2=0 "
                + "BFLA.xvi.5=2000000 CFL.xix.6=0 B-TI.1=2000000 B-TI.3ii=0 B-TI.3v=0 B-TI.6=2000000 "
                + "B-TI.10=2000000 B-TI.14=2000000",
        // 49,000 − 30,000 = 19,000; 20,00,000 + 19,000 = 20,19,000
        "1050000, 30000, 2026-08-31, "
                + "BP.A.1=49000 BP.A.2a=49000 BP.B.39=49000 BP.B.42=49000 BP.D=49000 BP.E.ii.1=49000 "
                + "BP.E.ii.3=49000 CYLA.v.1=49000 CYLA.v.2=0 CYLA.v.4=0 CYLA.v.5=49000 BFLA.iv.1=49000 "
                + "BFLA.iv.2=30000 BFLA.iv.5=19000 BFLA.xv.2=30000 BFLA.xvi.5=2019000 CFL.xix.6=0 B-TI.1=2000000 "
                + "B-TI.3ii=49000 B-TI.3v=49000 B-TI.6=2049000 B-TI.10=2019000 B-TI.14=2019000",
        // 10,01,000 − 10,00,000 − 1,000 = 0
        "1001000, 0, 2026-08-31, "
                + "BP.A.1=0 BP.A.2a=0 BP.B.39=0 BP.B.42=0 BP.D=0 BP.E.ii.1=0 BP.E.ii.3=0 CYLA.v.1=0 CYLA.v.2=0 "
                + "CYLA.v.4=0 CYLA.v.5=0 BFLA.iv.1=0 BFLA.iv.2=0 BFLA.iv.5=0 BFLA.xv.2=0 BFLA.xvi.5=2000000 "
                + "CFL.xix.6=0 B-TI.1=2000000 B-TI.3ii=0 B-TI.3v=0 B-TI.6=2000000 B-TI.10=2000000 B-TI.14=2000000"})
    void chooseForm_whenThereAreIntradayTrades_fillsTheirBoxes(String soldFor, String brought, LocalDate furnishedOn, String boxes) {
        // When
        ItrFormChoice choice = choose(soldFor, brought, furnishedOn);

        // Then — each box as path=rupees
        assertThat(choice.form()).contains("ITR-3");
        assertThat(boxes.split(" ")).allSatisfy(box -> assertThat(at(choice, box.split("=")[0]).amount())
                .contains(Money.of(box.split("=")[1])));
    }

    @Test
    void chooseForm_whenAnEarlierLossIsSetOff_showsItAmongTheYearsTotals() {
        // When / Then — item 9, the earlier years' losses
        assertThat(at(choose("1050000", "30000", DUE), "B-TI.9").amount()).contains(Money.of("30000"));
    }

    @Test
    void chooseForm_whenTheFormDoesNotSayHow_leavesTheAccountsToThePersonWithANote() {
        // When
        ItrFormChoice choice = choose("1050000", "0", DUE);

        // Then — C1a: turnover is not defined; C2a: the result goes in one of two places, by whether books are kept
        assertThat(List.of("TA.12a", "PL.65.i")).allSatisfy(path -> {
            assertThat(at(choice, path).amount()).isEmpty();
            assertThat(at(choice, path).unavailableBecause().orElseThrow()).contains("does not say how intraday turnover is measured");
        });
        assertThat(List.of("TA.12b", "PL.65.ii-iv")).allSatisfy(path -> {
            assertThat(at(choice, path).amount()).isEmpty();
            assertThat(at(choice, path).unavailableBecause().orElseThrow()).contains("Schedule BP item 2a").contains("one place only");
        });
    }

    private static ItrFormChoice.Cell at(ItrFormChoice choice, String path) {
        List<ItrFormChoice.Cell> found = choice.cells().stream().filter(cell -> cell.path().equals(path)).toList();
        assertThat(found).as(path).hasSize(1);
        return found.getFirst();
    }

    private static ItrFormChoice choose(String soldFor, String broughtIn, LocalDate furnishedOn) {
        return CALCULATOR.chooseForm(inputs(soldFor, broughtIn, furnishedOn),
                new ReturnKind(furnishedOn.isAfter(DUE) ? "S139_4" : "S139_1"));
    }

    private static EngineInputs inputs(String soldFor, String broughtIn, LocalDate furnishedOn) {
        EngineInputs plain = Fixtures.salaried("2075000", "0", List.of(), Optional.empty());
        IntradayTrade trade = new IntradayTrade("RELIANCE", LocalDate.of(2025, 8, 4), Money.of(soldFor), Money.of("1000000"),
                List.of(new Charge(ChargeSide.TRANSFER, "BROKERAGE", Money.of("1000"))));
        CapitalGainsInput gains = new CapitalGainsInput(List.of(), Instant.parse("2026-04-15T10:00:00Z"), "run-1", Map.of(),
                List.of(), List.of(trade));
        LedgerSnapshot none = LedgerSnapshot.empty();
        LedgerSnapshot ledgers = new LedgerSnapshot(none.leaveTravelByBlock(), none.deductionAllowedIn(),
                none.retirementAllowedBefore(), none.housePropertyLossCarriedForward(), none.educationLoanInterestFirstYear(),
                none.capitalLossCarriedForward(),
                Map.of(TaxYearId.of(2024), new CarriedSpeculationLoss(Money.of(broughtIn), Money.ZERO, true)), Map.of());
        Map<DeclarationCode, Declaration> answers = new HashMap<>();
        LAW.declarations(YEAR).forEach(question -> answers.put(new DeclarationCode(question.code()),
                "AMOUNT".equals(question.answerKind()) ? new Declaration.Amount(Money.ZERO) : new Declaration.YesNo(false)));
        return new EngineInputs(YEAR, new RegimeCode("NEW_TAX_REGIME"), TemporalContext.forTaxYear(YEAR, LocalDate.of(2026, 12, 23)),
                plain.entered(), plain.assessee(), plain.family(), ledgers, plain.elections(), gains,
                new FilingFacts(DUE, Optional.of(furnishedOn), List.of(), Money.ZERO, List.of(), answers, Optional.empty(),
                        Optional.empty()));
    }
}
