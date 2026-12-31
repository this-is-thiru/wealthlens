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
import com.thiru.wealthlens.portfolio.trade.dto.PropertyPreviousOwner;
import com.thiru.wealthlens.portfolio.trade.dto.PropertySaleRequest;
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
import com.thiru.wealthlens.tax.engine.node.CapitalGainsNode;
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
import com.thiru.wealthlens.tax.engine.rules.timeline.CompiledPack;
import com.thiru.wealthlens.tax.engine.rules.timeline.RulePackCompiler;
import com.thiru.wealthlens.tax.engine.rules.timeline.RulePackLock;
import com.thiru.wealthlens.tax.engine.rules.timeline.TimelineReader;
import com.thiru.wealthlens.tax.engine.test.CapitalGainsHarness;
import com.thiru.wealthlens.tax.engine.test.LockedInstruments;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import com.thiru.wealthlens.tax.engine.trace.Notice;
import com.thiru.wealthlens.testsupport.TradeHolders;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * A land sale whose value was taxed as its seller's income when they received it (2025 s.73(1) Table Sl. 17 with
 * s.92(2)(m); 1961 s.49(4) with s.56(2)(x); W-453b): its cost of acquisition is what was paid plus the amount taxed — the
 * stamp-duty value taken into account, for a purchase below it and a gift alike (D-1219 C3a) — its whole cost, so the
 * acquisition charges are not deducted again (C4a); it governs a previous owner entered with a gift, the holding and
 * indexation counted from the day received (C5a); and a year without the provision computes the sale without it, with a
 * notice (C6a).
 *
 * <p>Every figure is worked by hand in {@code plans/W-453b.md (tag docs-history-m6)} and {@code docs/modules/taxplanning.md} §11 (W-453b), from
 * the shipped Cost Inflation Index: 2003-04 109, 2018-19 280, 2019-20 289, 2025-26 376, 2026-27 384. Case P: bought
 * 1-6-2018 for 50,00,000 against a stamp-duty value of 70,00,000, the 20,00,000 above the price taxed that year.
 */
@ExtendWith(MockitoExtension.class)
class TaxedOnReceiptCapitalGainsTest {

    private static final String EMAIL = "user@example.com";

    private static final CapitalGainsPart LONG_TERM_OTHER = new CapitalGainsPart("LONG_TERM_OTHER");

    private static final RegimeCode FIRST_SCHEDULE_RATES = new RegimeCode("FIRST_SCHEDULE_RATES");

    private static final SpecialRateId LONG_OTHER = new SpecialRateId("RATE_CG_LONG_OTHER");

    private static final RuleId RECEIPT = new RuleId("CG-COST-TAXED-ON-RECEIPT");

    private static final RuleId PREVIOUS_OWNER = new RuleId("CG-COST-PREVIOUS-OWNER");

    private static final RuleId CHARGE_COST = new RuleId("CG-CHARGE-COST");

    private static final Path TIMELINE = Path.of("src/main/resources/rulepacks/timeline");

    @Mock
    private TradeOutcomeRepository tradeOutcomeRepository;

    @TempDir
    private Path copy;

    /** Case P: bought 1-6-2018 for 50,00,000 with {@code taxed} taxed on receipt; sold 1-10 of {@code year} for 1,00,00,000. */
    private static PropertySaleRequest bought(Double taxed, int year, Map<String, Double> expenses) {
        PropertySaleRequest request = new PropertySaleRequest();
        request.setPropertyName("Plot 7");
        request.setAcquiredOn(LocalDate.of(2018, 6, 1));
        request.setCostRupees(5000000);
        request.setAcquisitionExpenses(expenses);
        request.setTaxedOnReceiptRupees(taxed);
        request.setTransferredOn(LocalDate.of(year, 10, 1));
        request.setConsiderationRupees(10000000);
        request.setStampDutyValueRupees(10000000.0);
        return request;
    }

    /**
     * Case G: a gift from a friend on 1-8-2019, its stamp-duty value of 40,00,000 taxed; the friend bought it on 1-7-2003
     * for 10,00,000; sold 1-10-2025 for 1,60,00,000.
     */
    private static PropertySaleRequest gift() {
        PropertySaleRequest request = new PropertySaleRequest();
        request.setPropertyName("Plot 9");
        request.setAcquisitionMode(AcquisitionMode.GIFT);
        request.setAcquiredOn(LocalDate.of(2019, 8, 1));
        request.setPreviousOwner(new PropertyPreviousOwner(LocalDate.of(2003, 7, 1), 1000000.0, null, Map.of(), List.of()));
        request.setTaxedOnReceiptRupees(4000000.0);
        request.setTransferredOn(LocalDate.of(2025, 10, 1));
        request.setConsiderationRupees(16000000);
        request.setStampDutyValueRupees(16000000.0);
        return request;
    }

    private CapitalGainsInput inputOf(int year, PropertySaleRequest request) {
        PropertySaleService service = new PropertySaleService(tradeOutcomeRepository, TradeHolders.ownHolderOnly(), Clock.systemUTC());
        service.recordSale(UserMail.from(EMAIL), request);
        ArgumentCaptor<TradeOutcomeEntity> saved = ArgumentCaptor.forClass(TradeOutcomeEntity.class);
        verify(tradeOutcomeRepository, times(1)).save(saved.capture());
        when(tradeOutcomeRepository.findByEmailAndAccountHolderIdAndSellDateBetween(eq(EMAIL), any(), any(), any())).thenReturn(saved.getAllValues());
        return new CapitalGainsAdapter(new CapitalGainsSummaryService(tradeOutcomeRepository,
                mock(InstrumentFundSharesService.class), mock(InstrumentService.class),
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
                mock(InstrumentValuationService.class), mock(SecurityMovementRepository.class), mock(TransactionRepository.class)), mock(HeldTradeService.class), mock(InstrumentService.class), mock(TaxLaw.class))
                .inputFor(EMAIL, TradeHolders.PORTFOLIO_HOLDER, TaxYearId.of(year));
    }

    private NodeResult runOf(int year, PropertySaleRequest request) {
        return CapitalGainsHarness.run(year, inputOf(year, request));
    }

    private static CapitalGainsHead headOf(NodeResult result) {
        return (CapitalGainsHead) result.value();
    }

    private static Money indexedGainOf(CapitalGainsHead head) {
        return head.indexedGains().get(LONG_TERM_OTHER).getFirst().indexedGain();
    }

    @Test
    void headOf_whenAPurchaseBelowItsStampDutyValueWasTaxed_takesThePricePlusTheAmountTaxed() {
        // Given / When — case P
        CapitalGainsHead head = headOf(runOf(2025, bought(2000000.0, 2025, Map.of())));

        // Then — cost 50,00,000 + 20,00,000; 1,00,00,000 - 70,00,000 x 376/280 (94,00,000); 20 % of 6,00,000, the lesser
        // of it and 12.5 % of 30,00,000 (3,75,000)
        assertThat(head.bucketOutcomes()).singleElement().extracting(BucketOutcome::costOfAcquisition)
                .isEqualTo(Money.of("7000000"));
        assertThat(head.part(LONG_TERM_OTHER)).isEqualTo(Money.of("3000000"));
        assertThat(indexedGainOf(head)).isEqualTo(Money.of("600000"));
        assertThat(longTermTaxOn(head)).isEqualTo(Money.of("120000"));
    }

    @Test
    void headOf_whenNothingWasTaxedOnReceipt_costsThePurchaseAtItsPrice() {
        // Given / When — case P without the amount taxed
        CapitalGainsHead head = headOf(runOf(2025, bought(null, 2025, Map.of())));

        // Then — 12.5 % of 50,00,000, the lesser of it and 20 % of 1,00,00,000 - 67,14,285.71 (6,57,142.86)
        assertThat(head.part(LONG_TERM_OTHER)).isEqualTo(Money.of("5000000"));
        assertThat(longTermTaxOn(head)).isEqualTo(Money.of("625000"));
    }

    @Test
    void headOf_whenStampDutyIsEnteredWithTheAmountTaxed_deductsNothingMore() {
        // Given / When — case Q: case P with 4,90,000 stamp duty entered
        NodeResult result = runOf(2025, bought(2000000.0, 2025, Map.of("STAMP_DUTY", 490000.0)));

        // Then — the value taken into account is the whole cost (D-1219 C4a): the figures of P, the charge line nil
        assertThat(longTermTaxOn(headOf(result))).isEqualTo(Money.of("120000"));
        assertThat(result.trace()).filteredOn(line -> line.rule().equals(CHARGE_COST)).singleElement()
                .satisfies(line -> {
                    assertThat(line.out()).isEqualTo(new MoneyValue(Money.ZERO));
                    assertThat(line.reason().orElseThrow().code().value()).isEqualTo("CG_CHARGE_IN_COST_TAXED_ON_RECEIPT");
                    assertThat(line.limitedBy()).hasValueSatisfying(text -> assertThat(text).contains("taxed on receipt"));
                });
    }

    @Test
    void headOf_whenAGiftFromAFriendWasTaxed_takesTheValueAndCountsFromTheDayReceived() {
        // Given / When — case G
        NodeResult result = runOf(2025, gift());
        CapitalGainsHead head = headOf(result);

        // Then — cost 40,00,000, not the friend's 10,00,000; indexed from 2019-20: 40,00,000 x 376/289 = 52,04,152.25;
        // 12.5 % of 1,20,00,000 (15,00,000), the lesser of it and 20 % of 1,07,95,847.75 (21,59,169.55)
        assertThat(head.bucketOutcomes()).singleElement().extracting(BucketOutcome::costOfAcquisition)
                .isEqualTo(Money.of("4000000"));
        assertThat(head.part(LONG_TERM_OTHER)).isEqualTo(Money.of("12000000"));
        assertThat(indexedGainOf(head)).isEqualTo(Money.of("10795847.75"));
        assertThat(longTermTaxOn(head)).isEqualTo(Money.of("1500000"));
        assertThat(result.trace()).noneMatch(line -> line.rule().equals(PREVIOUS_OWNER));
        assertThat(noticesOf(result)).noneMatch(message -> message.contains("previous owner"));
    }

    @Test
    void headOf_whenCasePIsSoldInTaxYear2026_indexesToThatYear() {
        // Given / When — 70,00,000 x 384/280 = 96,00,000
        CapitalGainsHead head = headOf(runOf(2026, bought(2000000.0, 2026, Map.of())));

        // Then
        assertThat(indexedGainOf(head)).isEqualTo(Money.of("400000"));
    }

    @Test
    void trace_whenTheAmountTaxedIsTaken_namesItsRowFromThePriceToTheValue() {
        // Given / When
        NodeResult result = runOf(2025, bought(2000000.0, 2025, Map.of()));

        // Then
        assertThat(result.trace()).filteredOn(line -> line.rule().equals(RECEIPT)).singleElement()
                .satisfies(line -> {
                    assertThat(line.in()).isEqualTo(new MoneyValue(Money.of("5000000")));
                    assertThat(line.out()).isEqualTo(new MoneyValue(Money.of("7000000")));
                    assertThat(line.reason().orElseThrow().code().value()).isEqualTo("CG_COST_TAXED_ON_RECEIPT");
                });
        assertThat(noticesOf(result)).noneMatch(message -> message.contains("taxed as your income"));
    }

    @Test
    void headOf_whenNoRowTakesTheAmountTaxed_computesWithoutItAndSaysSo() throws IOException {
        // Given — case E: case P on a copy of the timeline without CG-COST-TAXED-ON-RECEIPT
        TaxYearId taxYear = TaxYearId.of(2025);
        RulePack pack = packWithoutTheReceiptRow(taxYear);
        CapitalGainsInput input = inputOf(2025, bought(2000000.0, 2025, Map.of()));
        EngineInputs plain = NodeHarness.plainTaxpayer();
        EngineInputs inputs = new EngineInputs(taxYear, plain.regime(),
                TemporalContext.forTaxYear(taxYear, taxYear.startsOn().plusMonths(5)), plain.entered(), plain.assessee(),
                plain.family(), plain.ledgers(), plain.elections(), input, plain.filing());

        // When
        NodeResult result = NodeHarness.with(pack).regime(plain.regime()).inputs(inputs).run(new CapitalGainsNode());

        // Then — costed at the price (D-1219 C6a): 1,00,00,000 - 50,00,000
        assertThat(headOf(result).part(LONG_TERM_OTHER)).isEqualTo(Money.of("5000000"));
        assertThat(noticesOf(result)).filteredOn(message -> message.contains("is not taken")).singleElement()
                .asString().contains("taxed as your income");
    }

    private static List<String> noticesOf(NodeResult result) {
        return result.annotations().stream().flatMap(annotation -> annotation.notices().stream())
                .map(Notice::message).toList();
    }

    /** The shipped timeline copied without the receipt's row and the content that names it. */
    private RulePack packWithoutTheReceiptRow(TaxYearId taxYear) throws IOException {
        try (Stream<Path> files = Files.walk(TIMELINE)) {
            for (Path source : files.filter(Files::isRegularFile).toList()) {
                Path target = copy.resolve(TIMELINE.relativize(source).toString());
                Files.createDirectories(target.getParent());
                Files.copy(source, target);
            }
        }
        Files.delete(copy.resolve("law/rules/CG-COST-TAXED-ON-RECEIPT.json"));
        strip("content/claim-catalogue.json", ",\\s*\\{\\s*\"rule\": \"CG-COST-TAXED-ON-RECEIPT\",\\s*\"because\": \"[A-Z_]+\"\\s*\\}");
        strip("content/explanations.json", ",\\s*\\{\\s*\"rule\": \"CG-COST-TAXED-ON-RECEIPT\",\\s*\"name\": \"[^\"]*\",\\s*\"what\": \"[^\"]*\"\\s*\\}");
        strip("content/coverage.json", ", \"CG-COST-TAXED-ON-RECEIPT\"");
        strip("content/sections/SEC-CAPITAL-GAINS-PREVIOUS-OWNER.json",
                ",\\s*\\{\\s*\"name\": \"The value taxed as your income[\\s\\S]*?\\]\\s*\\}(?=\\s*\\])");
        CompiledPack compiled = RulePackCompiler.compile(TimelineReader.read(copy), taxYear);
        Path lockFile = Path.of("src/main/resources/rulepacks/" + taxYear.label() + ".lock.json");
        RulePackLock lock = RulePackLock.read(taxYear, Files.readString(lockFile), lockFile.toString());
        return new JsonPackAssembler(lock.instruments()).assemble(taxYear, lock.layers(), compiled.files());
    }

    private void strip(String file, String pattern) throws IOException {
        Path path = copy.resolve(file);
        String text = Files.readString(path);
        String stripped = text.replaceAll(pattern, "");
        if (stripped.equals(text)) {
            throw new IllegalStateException(file + " names no CG-COST-TAXED-ON-RECEIPT to strip");
        }
        Files.writeString(path, stripped);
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
