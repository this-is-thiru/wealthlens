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
 * A land sale received from a previous owner whose cost cannot be ascertained (2025 s.90(11); 1961 s.55(3); W-453a): the
 * fair market value entered for the day they acquired it is their cost of acquisition — their whole cost, so their
 * acquisition charges are not deducted again (D-1218 C3a) — and a year without the provision costs them at nil with a
 * notice (C4a).
 *
 * <p>Every figure is worked by hand in {@code plans/W-453a.md (tag docs-history-m6)} and {@code docs/modules/taxplanning.md} §11 (W-453a), from
 * the shipped Cost Inflation Index: 2001-02 100, 2003-04 109, 2025-26 376, 2026-27 384. The father acquired the plot on
 * 1-7-2003 at an unknown cost, worth 35,00,000 that day, unless a case says otherwise.
 */
@ExtendWith(MockitoExtension.class)
class UnknownCostCapitalGainsTest {

    private static final String EMAIL = "user@example.com";

    private static final CapitalGainsPart LONG_TERM_OTHER = new CapitalGainsPart("LONG_TERM_OTHER");

    private static final RegimeCode FIRST_SCHEDULE_RATES = new RegimeCode("FIRST_SCHEDULE_RATES");

    private static final SpecialRateId LONG_OTHER = new SpecialRateId("RATE_CG_LONG_OTHER");

    private static final RuleId VALUE = new RuleId("CG-COST-PREVIOUS-OWNER-VALUE");

    private static final RuleId CHARGE_COST = new RuleId("CG-CHARGE-COST");

    private static final Path TIMELINE = Path.of("src/main/resources/rulepacks/timeline");

    private static final LocalDate FATHER_ACQUIRED = LocalDate.of(2003, 7, 1);

    @Mock
    private TradeOutcomeRepository tradeOutcomeRepository;

    @TempDir
    private Path copy;

    private static PropertySaleRequest inherited(PropertyPreviousOwner owner, LocalDate sold, double price) {
        PropertySaleRequest request = new PropertySaleRequest();
        request.setPropertyName("Plot 12");
        request.setAcquisitionMode(AcquisitionMode.INHERITANCE);
        request.setAcquiredOn(LocalDate.of(2019, 8, 1));
        request.setPreviousOwner(owner);
        request.setTransferredOn(sold);
        request.setConsiderationRupees(price);
        request.setStampDutyValueRupees(price);
        return request;
    }

    /** The father, his cost unknown, the plot worth 35,00,000 the day he acquired it, with {@code expenses}. */
    private static PropertyPreviousOwner father(Map<String, Double> expenses) {
        return new PropertyPreviousOwner(FATHER_ACQUIRED, null, 3500000.0, expenses, List.of());
    }

    /** Case A: sold 1-10 of {@code year} for 1,60,00,000. */
    private static PropertySaleRequest caseA(int year) {
        return inherited(father(Map.of()), LocalDate.of(year, 10, 1), 16000000);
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
    void headOf_whenTheFathersCostIsUnknown_takesHisValueThatDayAndIndexesFromHisYear() {
        // Given / When — case A
        CapitalGainsHead head = headOf(runOf(2025, caseA(2025)));

        // Then — 1,60,00,000 - 35,00,000; indexed 35,00,000 x 376/109 = 1,20,73,394.50; 20 % of 39,26,605.50, the lesser
        // of it and 12.5 % of 1,25,00,000 (15,62,500)
        assertThat(head.bucketOutcomes()).singleElement().extracting(BucketOutcome::costOfAcquisition)
                .isEqualTo(Money.of("3500000"));
        assertThat(head.part(LONG_TERM_OTHER)).isEqualTo(Money.of("12500000"));
        assertThat(indexedGainOf(head)).isEqualTo(Money.of("3926605.50"));
        assertThat(longTermTaxOn(head)).isEqualTo(Money.of("785321.10"));
    }

    @Test
    void headOf_whenStampDutyIsEnteredWithTheValue_deductsNothingMore() {
        // Given / When — case B: case A with 2,40,000 stamp duty entered
        NodeResult result = runOf(2025, inherited(father(Map.of("STAMP_DUTY", 240000.0)), LocalDate.of(2025, 10, 1),
                16000000));

        // Then — the value is the father's whole cost (D-1218 C3a): the same figures as A, the charge line nil
        assertThat(longTermTaxOn(headOf(result))).isEqualTo(Money.of("785321.10"));
        assertThat(result.trace()).filteredOn(line -> line.rule().equals(CHARGE_COST)).singleElement()
                .satisfies(line -> {
                    assertThat(line.out()).isEqualTo(new MoneyValue(Money.ZERO));
                    assertThat(line.reason().orElseThrow().code().value()).isEqualTo("CG_CHARGE_IN_PREVIOUS_OWNER_VALUE");
                    assertThat(line.limitedBy()).hasValueSatisfying(text -> assertThat(text).contains("previous owner's fair market value"));
                });
    }

    @Test
    void headOf_whenTheGrandfatherHeldBeforeTheBaseDate_takesTheValueOnTheBaseDateCapped() {
        // Given — case C: the grandfather acquired 1-6-1990 at an unknown cost, worth 2,00,000 then; worth 20,00,000 on
        // 1-4-2001 against a stamp-duty value of 18,00,000; the father's will 1-5-2010; sold for 1,00,00,000
        PropertySaleRequest request = inherited(new PropertyPreviousOwner(LocalDate.of(1990, 6, 1), null, 200000.0,
                Map.of(), List.of()), LocalDate.of(2025, 10, 1), 10000000);
        request.setAcquisitionMode(AcquisitionMode.WILL);
        request.setAcquiredOn(LocalDate.of(2010, 5, 1));
        request.setValuation(new PropertyValuation(LocalDate.of(2001, 4, 1), 2000000, 1800000.0));

        // When
        CapitalGainsHead head = headOf(runOf(2025, request));

        // Then — cost 18,00,000; 1,00,00,000 - 18,00,000 x 376/100 (67,68,000); 20 % of 32,32,000
        assertThat(head.bucketOutcomes()).singleElement().extracting(BucketOutcome::costOfAcquisition)
                .isEqualTo(Money.of("1800000"));
        assertThat(indexedGainOf(head)).isEqualTo(Money.of("3232000"));
        assertThat(longTermTaxOn(head)).isEqualTo(Money.of("646400"));
    }

    @Test
    void headOf_whenCaseAIsSoldInTaxYear2026_indexesToThatYear() {
        // Given / When — 35,00,000 x 384/109 = 1,23,30,275.23
        CapitalGainsHead head = headOf(runOf(2026, caseA(2026)));

        // Then
        assertThat(indexedGainOf(head)).isEqualTo(Money.of("3669724.77"));
    }

    @Test
    void trace_whenTheValueIsTaken_namesItsRowFromNilToTheValue() {
        // Given / When
        NodeResult result = runOf(2025, caseA(2025));

        // Then
        assertThat(result.trace()).filteredOn(line -> line.rule().equals(VALUE)).singleElement()
                .satisfies(line -> {
                    assertThat(line.in()).isEqualTo(new MoneyValue(Money.ZERO));
                    assertThat(line.out()).isEqualTo(new MoneyValue(Money.of("3500000")));
                    assertThat(line.reason().orElseThrow().code().value()).isEqualTo("CG_PREVIOUS_OWNER_VALUE_TAKEN");
                });
        assertThat(noticesOf(result)).noneMatch(message -> message.contains("nil cost"));
    }

    @Test
    void headOf_whenNoRowLetsTheValueStand_costsTheFatherAtNilAndSaysSo() throws IOException {
        // Given — case E: case A on a copy of the timeline without CG-COST-PREVIOUS-OWNER-VALUE
        TaxYearId taxYear = TaxYearId.of(2025);
        RulePack pack = packWithoutTheValueRow(taxYear);
        CapitalGainsInput input = inputOf(2025, caseA(2025));
        EngineInputs plain = NodeHarness.plainTaxpayer();
        EngineInputs inputs = new EngineInputs(taxYear, plain.regime(),
                TemporalContext.forTaxYear(taxYear, taxYear.startsOn().plusMonths(5)), plain.entered(), plain.assessee(),
                plain.family(), plain.ledgers(), plain.elections(), input, plain.filing());

        // When
        NodeResult result = NodeHarness.with(pack).regime(plain.regime()).inputs(inputs).run(new CapitalGainsNode());

        // Then — cost nil (D-1218 C4a): the whole 1,60,00,000 is the gain
        assertThat(headOf(result).part(LONG_TERM_OTHER)).isEqualTo(Money.of("16000000"));
        assertThat(noticesOf(result)).filteredOn(message -> message.contains("computed at a nil cost")).singleElement()
                .asString().contains("2003-07-01");
    }

    private static List<String> noticesOf(NodeResult result) {
        return result.annotations().stream().flatMap(annotation -> annotation.notices().stream())
                .map(Notice::message).toList();
    }

    /** The shipped timeline copied without the value's row and the content that names it. */
    private RulePack packWithoutTheValueRow(TaxYearId taxYear) throws IOException {
        try (Stream<Path> files = Files.walk(TIMELINE)) {
            for (Path source : files.filter(Files::isRegularFile).toList()) {
                Path target = copy.resolve(TIMELINE.relativize(source).toString());
                Files.createDirectories(target.getParent());
                Files.copy(source, target);
            }
        }
        Files.delete(copy.resolve("law/rules/CG-COST-PREVIOUS-OWNER-VALUE.json"));
        strip("content/claim-catalogue.json", ",\\s*\\{\\s*\"rule\": \"CG-COST-PREVIOUS-OWNER-VALUE\",\\s*\"because\": \"[A-Z_]+\"\\s*\\}");
        strip("content/explanations.json", ",\\s*\\{\\s*\"rule\": \"CG-COST-PREVIOUS-OWNER-VALUE\",\\s*\"name\": \"[^\"]*\",\\s*\"what\": \"[^\"]*\"\\s*\\}");
        strip("content/coverage.json", ", \"CG-COST-PREVIOUS-OWNER-VALUE\"");
        strip("content/sections/SEC-CAPITAL-GAINS-PREVIOUS-OWNER.json",
                ",\\s*\\{\\s*\"name\": \"The previous owner's value[\\s\\S]*?\\]\\s*\\}(?=\\s*\\])");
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
            throw new IllegalStateException(file + " names no CG-COST-PREVIOUS-OWNER-VALUE to strip");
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
