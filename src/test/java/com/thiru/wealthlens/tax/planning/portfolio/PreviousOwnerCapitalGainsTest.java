package com.thiru.wealthlens.tax.planning.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentFundSharesService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentValuationService;
import com.thiru.wealthlens.portfolio.profitloss.service.CapitalGainsSummaryService;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyImprovement;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyPreviousOwner;
import com.thiru.wealthlens.portfolio.trade.dto.PropertySaleRequest;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyValuation;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.portfolio.trade.service.HeldTradeService;
import com.thiru.wealthlens.portfolio.trade.service.PropertySaleService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.Individual;
import com.thiru.wealthlens.tax.engine.node.TaxByBasisNode;
import com.thiru.wealthlens.tax.engine.pipeline.BucketOutcome;
import com.thiru.wealthlens.tax.engine.pipeline.CapitalGainsHead;
import com.thiru.wealthlens.tax.engine.pipeline.HeadsAfterSetOff;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.pipeline.SpecialRateId;
import com.thiru.wealthlens.tax.engine.pipeline.TaxByBasis;
import com.thiru.wealthlens.tax.engine.rules.condition.ResidentialStatus;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.json.JsonPackAssembler;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ClasspathRulePackProvider;
import com.thiru.wealthlens.tax.engine.test.CapitalGainsHarness;
import com.thiru.wealthlens.tax.engine.test.LockedInstruments;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import com.thiru.wealthlens.tax.engine.trace.Notice;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import com.thiru.wealthlens.testsupport.TradeHolders;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * A land sale received by gift, will or inheritance from its request to the cost of acquisition, the term, the cap's
 * indexed measure, the tax and the notices (2025 s.73(1) Table Sl. 1, s.2(101)(c)(B)(I); 1961 s.49(1), s.2(42A)
 * Explanation 1(i)(b); W-226): the previous owner's cost, charges, improvements and date stand for the seller's; the
 * indexation runs from the previous owner's first year (D-1216 C4a), while whether land was acquired before 23-7-2024 is
 * the seller's own date (C5a).
 *
 * <p>Every figure is worked by hand in {@code plans/W-226.md (tag docs-history-m6)} and {@code docs/modules/taxplanning.md} §11 (W-226), from
 * the shipped Cost Inflation Index: 2001-02 100, 2003-04 109, 2010-11 167, 2019-20 289, 2025-26 376, 2026-27 384. The
 * plot was bought by the seller's father on 1-7-2003 for 40,00,000, unless a case says otherwise.
 */
@ExtendWith(MockitoExtension.class)
class PreviousOwnerCapitalGainsTest {

    private static final String EMAIL = "user@example.com";

    private static final CapitalGainsPart LONG_TERM_OTHER = new CapitalGainsPart("LONG_TERM_OTHER");

    private static final RegimeCode FIRST_SCHEDULE_RATES = new RegimeCode("FIRST_SCHEDULE_RATES");

    private static final SpecialRateId LONG_OTHER = new SpecialRateId("RATE_CG_LONG_OTHER");

    private static final RuleId STANDING = new RuleId("CG-COST-PREVIOUS-OWNER");

    private static final RuleId TERM = new RuleId("CG-TERM-LAND-BUILDING");

    private static final LocalDate FATHER_BOUGHT = LocalDate.of(2003, 7, 1);

    @Mock
    private TradeOutcomeRepository tradeOutcomeRepository;

    /** The plot received by {@code mode} on {@code received} from {@code owner}, sold on {@code sold} for {@code price}. */
    private static PropertySaleRequest sale(AcquisitionMode mode, LocalDate received, PropertyPreviousOwner owner,
            LocalDate sold, double price) {
        PropertySaleRequest request = new PropertySaleRequest();
        request.setPropertyName("Plot 11");
        request.setAcquisitionMode(mode);
        request.setAcquiredOn(received);
        request.setPreviousOwner(owner);
        request.setTransferredOn(sold);
        request.setConsiderationRupees(price);
        request.setStampDutyValueRupees(price);
        return request;
    }

    private static PropertyPreviousOwner father() {
        return new PropertyPreviousOwner(FATHER_BOUGHT, 4000000.0, null, Map.of(), List.of());
    }

    /** Case A: inherited 1-8-2019, sold 1-10-2025 for 1,60,00,000. */
    private static PropertySaleRequest caseA() {
        return sale(AcquisitionMode.INHERITANCE, LocalDate.of(2019, 8, 1), father(), LocalDate.of(2025, 10, 1), 16000000);
    }

    /** Case B: as A, inherited 10-1-2025 and sold 1-12-2025 — the seller's own holding under eleven months. */
    private static PropertySaleRequest caseB() {
        return sale(AcquisitionMode.INHERITANCE, LocalDate.of(2025, 1, 10), father(), LocalDate.of(2025, 12, 1), 16000000);
    }

    private NodeResult runOf(int year, PropertySaleRequest request) {
        return runOf(year, request, AcquisitionMode.INHERITANCE);
    }

    /** The sale recorded and computed, its stored mode read back as {@code storedMode}. */
    private NodeResult runOf(int year, PropertySaleRequest request, AcquisitionMode storedMode) {
        PropertySaleService service = new PropertySaleService(tradeOutcomeRepository, TradeHolders.ownHolderOnly(), Clock.systemUTC());
        service.recordSale(UserMail.from(EMAIL), request);
        ArgumentCaptor<TradeOutcomeEntity> saved = ArgumentCaptor.forClass(TradeOutcomeEntity.class);
        verify(tradeOutcomeRepository, times(1)).save(saved.capture());
        saved.getValue().setAcquisitionMode(storedMode);
        when(tradeOutcomeRepository.findByEmailAndAccountHolderIdAndSellDateBetween(eq(EMAIL), any(), any(), any())).thenReturn(saved.getAllValues());
        CapitalGainsInput input = new CapitalGainsAdapter(new CapitalGainsSummaryService(tradeOutcomeRepository,
                mock(InstrumentFundSharesService.class), mock(InstrumentService.class),
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
                mock(InstrumentValuationService.class), mock(SecurityMovementRepository.class), mock(TransactionRepository.class)), mock(HeldTradeService.class), mock(InstrumentService.class), mock(TaxLaw.class))
                .inputFor(EMAIL, TradeHolders.PORTFOLIO_HOLDER, TaxYearId.of(year));
        return CapitalGainsHarness.run(year, input);
    }

    private static CapitalGainsHead headOf(NodeResult result) {
        return (CapitalGainsHead) result.value();
    }

    private static List<String> noticesOf(NodeResult result) {
        return result.annotations().stream().flatMap(annotation -> annotation.notices().stream())
                .map(Notice::message).toList();
    }

    @Test
    void headOf_whenInherited_takesTheFathersCostAndIndexesFromHisYear() {
        // Given / When — case A
        CapitalGainsHead head = headOf(runOf(2025, caseA()));

        // Then — 1,60,00,000 - 40,00,000; indexed 40,00,000 x 376/109 = 1,37,98,165.14; 20 % of 22,01,834.86, the lesser
        // of it and 12.5 % of 1,20,00,000 (15,00,000)
        assertThat(head.bucketOutcomes()).singleElement().extracting(BucketOutcome::costOfAcquisition)
                .isEqualTo(Money.of("4000000"));
        assertThat(head.part(LONG_TERM_OTHER)).isEqualTo(Money.of("12000000"));
        assertThat(head.indexedGains().get(LONG_TERM_OTHER).getFirst().indexedGain()).isEqualTo(Money.of("2201834.86"));
        assertThat(longTermTaxOn(head)).isEqualTo(Money.of("440366.97"));
    }

    @Test
    void headOf_whenTheFatherPaidStampDuty_addsItToHisCostAndIndexesIt() {
        // Given — case D: case A with 2,40,000 stamp duty on the father's purchase
        PropertyPreviousOwner owner = new PropertyPreviousOwner(FATHER_BOUGHT, 4000000.0, null, Map.of("STAMP_DUTY", 240000.0),
                List.of());

        // When
        CapitalGainsHead head = headOf(runOf(2025, sale(AcquisitionMode.INHERITANCE, LocalDate.of(2019, 8, 1), owner,
                LocalDate.of(2025, 10, 1), 16000000)));

        // Then — cost 42,40,000; indexed x 376/109 = 1,46,26,055.05; 20 % of 13,73,944.95
        assertThat(head.part(LONG_TERM_OTHER)).isEqualTo(Money.of("11760000"));
        assertThat(head.indexedGains().get(LONG_TERM_OTHER).getFirst().indexedGain()).isEqualTo(Money.of("1373944.95"));
        assertThat(longTermTaxOn(head)).isEqualTo(Money.of("274788.99"));
    }

    @Test
    void headOf_whenBothOwnersImproved_deductsEachIndexedFromItsOwnYear() {
        // Given — case A sold for 2,00,00,000; the father spent 10,00,000 on 1-5-2010, the seller 5,00,000 on 15-1-2020
        PropertyPreviousOwner owner = new PropertyPreviousOwner(FATHER_BOUGHT, 4000000.0, null, Map.of(),
                List.of(new PropertyImprovement(LocalDate.of(2010, 5, 1), 1000000)));
        PropertySaleRequest request = sale(AcquisitionMode.WILL, LocalDate.of(2019, 8, 1), owner,
                LocalDate.of(2025, 10, 1), 20000000);
        request.setImprovements(List.of(new PropertyImprovement(LocalDate.of(2020, 1, 15), 500000)));

        // When
        CapitalGainsHead head = headOf(runOf(2025, request, AcquisitionMode.WILL));

        // Then — 2,00,00,000 - 40,00,000 - 15,00,000; indexed 1,37,98,165.14 + 10,00,000 x 376/167 (22,51,497.01)
        // + 5,00,000 x 376/289 (6,50,519.03) = 1,67,00,181.18
        assertThat(head.part(LONG_TERM_OTHER)).isEqualTo(Money.of("14500000"));
        assertThat(head.indexedGains().get(LONG_TERM_OTHER).getFirst().indexedGain()).isEqualTo(Money.of("3299818.82"));
        assertThat(longTermTaxOn(head)).isEqualTo(Money.of("659963.76"));
    }

    @Test
    void headOf_whenReceivedAfterTheCapDate_countsTheFathersHoldingButOffersNoIndexedLimb() {
        // Given / When — case B
        NodeResult result = runOf(2025, caseB());
        CapitalGainsHead head = headOf(result);

        // Then — long-term from 2003 (the seller's own ten months would be short-term); the indexed limb turns on the
        // seller's 2025 date (D-1216 C5a), so 12.5 % of 1,20,00,000
        assertThat(result.trace()).filteredOn(line -> line.rule().equals(TERM)).singleElement()
                .extracting(line -> line.limitedBy().orElseThrow()).asString()
                .startsWith("Held 2003-07-01 → 2025-12-01");
        assertThat(head.part(LONG_TERM_OTHER)).isEqualTo(Money.of("12000000"));
        assertThat(head.indexedGains().getOrDefault(LONG_TERM_OTHER, List.of())).isEmpty();
        assertThat(longTermTaxOn(head)).isEqualTo(Money.of("1500000"));
        assertThat(noticesOf(result)).filteredOn(message -> message.contains("turns on when you acquired it"))
                .singleElement().asString().contains("2003-07-01").contains("2025-01-10");
    }

    @Test
    void headOf_whenTheFatherHeldBeforeTheBaseDate_takesHisValueThenCapped() {
        // Given — case C: bought 1-6-1995 for 5,00,000, valued at 20,00,000 on 1-4-2001 against a stamp-duty value of
        // 18,00,000 then; gifted 1-5-2010
        PropertyPreviousOwner owner = new PropertyPreviousOwner(LocalDate.of(1995, 6, 1), 500000.0, null, Map.of(), List.of());
        PropertySaleRequest request = sale(AcquisitionMode.GIFT, LocalDate.of(2010, 5, 1), owner,
                LocalDate.of(2025, 10, 1), 10000000);
        request.setValuation(new PropertyValuation(LocalDate.of(2001, 4, 1), 2000000, 1800000.0));

        // When
        CapitalGainsHead head = headOf(runOf(2025, request, AcquisitionMode.GIFT));

        // Then — cost 18,00,000; 1,00,00,000 - 18,00,000 x 376/100 (67,68,000); 20 % of 32,32,000
        assertThat(head.bucketOutcomes()).singleElement().extracting(BucketOutcome::costOfAcquisition)
                .isEqualTo(Money.of("1800000"));
        assertThat(head.part(LONG_TERM_OTHER)).isEqualTo(Money.of("8200000"));
        assertThat(head.indexedGains().get(LONG_TERM_OTHER).getFirst().indexedGain()).isEqualTo(Money.of("3232000"));
        assertThat(longTermTaxOn(head)).isEqualTo(Money.of("646400"));
    }

    @Test
    void headOf_whenCaseAIsSoldInTaxYear2026_indexesToThatYear() {
        // Given / When — case A sold 1-10-2026: 40,00,000 x 384/109 = 1,40,91,743.12
        CapitalGainsHead head = headOf(runOf(2026, sale(AcquisitionMode.INHERITANCE, LocalDate.of(2019, 8, 1), father(),
                LocalDate.of(2026, 10, 1), 16000000)));

        // Then
        assertThat(head.indexedGains().get(LONG_TERM_OTHER).getFirst().indexedGain()).isEqualTo(Money.of("1908256.88"));
    }

    @Test
    void trace_whenThePreviousOwnerStands_namesTheRowFromNilToTheFathersCost() {
        // Given / When
        NodeResult result = runOf(2025, caseA());

        // Then
        assertThat(result.trace()).filteredOn(line -> line.rule().equals(STANDING)).singleElement()
                .satisfies(line -> {
                    assertThat(line.in()).isEqualTo(new MoneyValue(Money.ZERO));
                    assertThat(line.out()).isEqualTo(new MoneyValue(Money.of("4000000")));
                    assertThat(line.reason().orElseThrow().code().value()).isEqualTo("CG_PREVIOUS_OWNER_COST_TAKEN");
                });
        assertThat(noticesOf(result)).noneMatch(message -> message.contains("previous owner"));
    }

    @Test
    void notices_whenTheStoredModeIsNoneTheRowLists_sayThePreviousOwnerIsNotTaken() {
        // Given / When — case A's row read back as a purchase: its own nil cost and 2019 date stand
        NodeResult result = runOf(2025, caseA(), AcquisitionMode.PURCHASE);

        // Then
        assertThat(result.trace()).extracting(TraceLine::rule).doesNotContain(STANDING);
        assertThat(headOf(result).part(LONG_TERM_OTHER)).isEqualTo(Money.of("16000000"));
        assertThat(noticesOf(result)).filteredOn(message -> message.contains("previous owner entered for this sale is not"
                + " taken")).hasSize(1);
    }

    /** TY 2025-26's long-term tax on {@code head} beside 10,00,000 at slab rates, so no shortfall reaches the gain. */
    private static Money longTermTaxOn(CapitalGainsHead head) {
        TaxYearId taxYear = TaxYearId.of(2025);
        RulePack pack = new ClasspathRulePackProvider("rulepacks", Set.of(taxYear),
                new JsonPackAssembler(LockedInstruments.of(taxYear))).load(taxYear);
        EngineInputs plain = NodeHarness.plainTaxpayer();
        Individual person = new Individual(taxYear.endsOn().minusYears(40).minusMonths(6), ResidentialStatus.RESIDENT,
                Optional.empty(), Optional.empty());
        EngineInputs inputs = new EngineInputs(taxYear, FIRST_SCHEDULE_RATES,
                TemporalContext.forTaxYear(taxYear, taxYear.startsOn().plusMonths(5)), plain.entered(), person,
                plain.family(), plain.ledgers(), plain.elections(), plain.capitalGains(), plain.filing());
        Money totalIncome = Money.of("1000000").plus(head.total());
        TaxByBasis tax = (TaxByBasis) NodeHarness.with(pack).regime(FIRST_SCHEDULE_RATES).inputs(inputs)
                .given(NodeIds.ROUND_TOTALINCOME, totalIncome)
                .given(NodeIds.SETOFF, new HeadsAfterSetOff(totalIncome, head.parts(), head.indexedGains()))
                .run(new TaxByBasisNode()).value();
        return tax.at(LONG_OTHER);
    }
}
