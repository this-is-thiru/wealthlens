package com.thiru.wealthlens.tax.planning.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentFundSharesService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentValuationService;
import com.thiru.wealthlens.portfolio.profitloss.service.CapitalGainsSummaryService;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyAgreement;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyPayment;
import com.thiru.wealthlens.portfolio.trade.dto.PropertySaleRequest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PaymentMode;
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
import com.thiru.wealthlens.tax.engine.pipeline.CapitalGainsHead;
import com.thiru.wealthlens.tax.engine.pipeline.HeadsAfterSetOff;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.pipeline.SpecialRateId;
import com.thiru.wealthlens.tax.engine.pipeline.TaxByBasis;
import com.thiru.wealthlens.tax.engine.rules.condition.ResidentialStatus;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.id.ReasonCode;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.json.JsonPackAssembler;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ClasspathRulePackProvider;
import com.thiru.wealthlens.tax.engine.test.CapitalGainsHarness;
import com.thiru.wealthlens.tax.engine.test.LockedInstruments;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import com.thiru.wealthlens.tax.engine.trace.Notice;
import com.thiru.wealthlens.tax.engine.trace.Severity;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import com.thiru.wealthlens.testsupport.TradeHolders;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A land sale's stamp duty value on the date of an earlier agreement, from the request to the gain and the tax (2025
 * s.78(1)(a), s.66(32), Income-tax Rules, 2026 r.48; 1961 s.50C(1) first and second provisos, Income-tax Rules, 1962
 * r.6ABBA; W-088g6b, D-1215): taken where the agreement and the registration fall on different days and part of the price
 * was paid on or before the agreement in a listed mode, the 110 per cent tolerance then applied to it; otherwise the value
 * on the registration stands and a notice says why.
 *
 * <p>Every figure is worked by hand in {@code plans/W-088g6b.md (tag docs-history-m6)} and {@code docs/modules/taxplanning.md} §11 (W-088g6b):
 * W-088g6's plot, bought 2015-06-01 for 40,00,000 and sold on 1 September for 90,00,000, its value on the registration
 * 1,00,00,000 — so 110 per cent of the price is 99,00,000 and, on the registration's value, the gain is 60,00,000.
 */
@ExtendWith(MockitoExtension.class)
class AgreementDateValueTest {

    private static final String EMAIL = "user@example.com";

    private static final CapitalGainsPart LONG_TERM_OTHER = new CapitalGainsPart("LONG_TERM_OTHER");

    private static final RegimeCode FIRST_SCHEDULE_RATES = new RegimeCode("FIRST_SCHEDULE_RATES");

    private static final SpecialRateId LONG_OTHER = new SpecialRateId("RATE_CG_LONG_OTHER");

    private static final RuleId DEEMING = new RuleId("CG-FULL-VALUE-STAMPDUTY");

    @Mock
    private TradeOutcomeRepository tradeOutcomeRepository;

    /** The plot sold on 1 September of {@code year}, agreed on {@code agreedOn} at {@code value}, one payment by then. */
    private static PropertySaleRequest sale(int year, LocalDate agreedOn, double value, LocalDate paidOn, PaymentMode mode) {
        PropertySaleRequest request = new PropertySaleRequest();
        request.setPropertyName("Plot 7");
        request.setAcquiredOn(LocalDate.of(2015, 6, 1));
        request.setCostRupees(4000000);
        request.setTransferredOn(LocalDate.of(year, 9, 1));
        request.setConsiderationRupees(9000000);
        request.setStampDutyValueRupees(10000000.0);
        request.setAgreement(new PropertyAgreement(agreedOn, value, List.of(new PropertyPayment(paidOn, 500000, mode))));
        return request;
    }

    private static PropertySaleRequest agreedInMay(int year, double value, PaymentMode mode) {
        LocalDate agreedOn = LocalDate.of(year, 5, 10);
        return sale(year, agreedOn, value, agreedOn, mode);
    }

    private NodeResult runOf(int year, PropertySaleRequest request) {
        PropertySaleService service = new PropertySaleService(tradeOutcomeRepository, TradeHolders.ownHolderOnly(), Clock.systemUTC());
        service.recordSale(UserMail.from(EMAIL), request);
        ArgumentCaptor<TradeOutcomeEntity> saved = ArgumentCaptor.forClass(TradeOutcomeEntity.class);
        verify(tradeOutcomeRepository, times(1)).save(saved.capture());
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

    private static ReasonCode deemingReason(NodeResult result) {
        return result.trace().stream().filter(line -> line.rule().equals(DEEMING)).map(TraceLine::reason)
                .flatMap(Optional::stream).map(Reason::code).findFirst().orElseThrow();
    }

    /** Each notice's rule and severity. */
    private static Map<RuleId, Severity> severities(NodeResult result) {
        return result.annotations().stream().flatMap(annotation -> annotation.notices().stream())
                .collect(Collectors.toMap(notice -> notice.relatedRules().getFirst(), Notice::severity));
    }

    @ParameterizedTest(name = "TY {0}-{0}+1: agreement value {1} -> gain {2}")
    @CsvSource({
        "2025, 9500000, 5000000, CG_STAMP_DUTY_VALUE_ON_AGREEMENT_NOT_TAKEN",
        "2025, 9950000, 5950000, CG_STAMP_DUTY_VALUE_ON_AGREEMENT_TAKEN",
        "2026, 9500000, 5000000, CG_STAMP_DUTY_VALUE_ON_AGREEMENT_NOT_TAKEN",
        "2026, 9950000, 5950000, CG_STAMP_DUTY_VALUE_ON_AGREEMENT_TAKEN"
    })
    void headOf_whenAnAgreementQualifies_comparesItsValueWithThePrice(int year, double value, String gain, String code) {
        // Given / When — 5,00,000 paid by UPI on the agreement date, four months before the registration
        NodeResult result = runOf(year, agreedInMay(year, value, PaymentMode.UPI));

        // Then — 95,00,000 is within 99,00,000, so the price stands (gain 50,00,000); 99,50,000 is beyond it and is taken
        // (gain 59,50,000); either way the registration's 1,00,00,000 is not compared, and no notice is filed
        assertThat(headOf(result).part(LONG_TERM_OTHER)).isEqualTo(Money.of(gain));
        assertThat(deemingReason(result)).isEqualTo(new ReasonCode(code));
        assertThat(result.annotations()).isEmpty();
    }

    @Test
    void taxOnTheSale_whenTheAgreementValueLeavesThePrice_theIndexedLimbIsTheLesser() {
        // Given — gain 50,00,000, 12.5 per cent 6,25,000; indexed: 90,00,000 - 40,00,000 x 376 / 254 = 30,78,740.16,
        // 20 per cent 6,15,748.03 — the lesser (on the registration's value it would be 7,50,000)
        CapitalGainsHead head = headOf(runOf(2025, agreedInMay(2025, 9500000, PaymentMode.UPI)));

        // When
        Money tax = longTermTaxOn(head);

        // Then
        assertThat(tax).isEqualTo(Money.of("615748.03"));
    }

    @Test
    void taxOnTheSale_whenTheAgreementValueIsTaken_theTwelveAndAHalfPerCentLimbIsTheLesser() {
        // Given — gain 59,50,000, 12.5 per cent 7,43,750; indexed: 99,50,000 - 59,21,259.84 = 40,28,740.16, 20 per cent
        // 8,05,748.03
        CapitalGainsHead head = headOf(runOf(2025, agreedInMay(2025, 9950000, PaymentMode.UPI)));

        // When
        Money tax = longTermTaxOn(head);

        // Then
        assertThat(tax).isEqualTo(Money.of("743750"));
    }

    @Test
    void headOf_whenThePriceWasPaidInCashOnly_takesTheRegistrationsValueAndSaysWhy() {
        // Given / When — cash is not a specified banking or online mode
        NodeResult result = runOf(2025, agreedInMay(2025, 9500000, PaymentMode.CASH));

        // Then — the registration's 1,00,00,000 is beyond 99,00,000: gain 60,00,000, with an ATTENTION notice
        assertThat(headOf(result).part(LONG_TERM_OTHER)).isEqualTo(Money.of("6000000"));
        assertThat(deemingReason(result)).isEqualTo(new ReasonCode("CG_STAMP_DUTY_VALUE_TAKEN"));
        assertThat(severities(result)).containsExactlyInAnyOrderEntriesOf(Map.of(DEEMING, Severity.ATTENTION));
        assertThat(noticeOf(result)).contains("no part of the price was paid on or before that date");
    }

    @Test
    void headOf_whenTheAgreementIsDatedTheDayOfTheRegistration_takesTheRegistrationsValueAndSaysWhy() {
        // Given / When — "are not the same" fails
        LocalDate soldOn = LocalDate.of(2025, 9, 1);
        NodeResult result = runOf(2025, sale(2025, soldOn, 9500000, soldOn, PaymentMode.UPI));

        // Then
        assertThat(headOf(result).part(LONG_TERM_OTHER)).isEqualTo(Money.of("6000000"));
        assertThat(severities(result)).containsExactlyInAnyOrderEntriesOf(Map.of(DEEMING, Severity.ATTENTION));
        assertThat(noticeOf(result)).contains("the agreement and the registration are on the same day");
    }

    @Test
    void headOf_whenThePaymentFollowsTheAgreement_takesTheRegistrationsValue() {
        // Given / When — paid by UPI the day after the agreement: not "on or before"
        LocalDate agreedOn = LocalDate.of(2025, 5, 10);
        NodeResult result = runOf(2025, sale(2025, agreedOn, 9500000, agreedOn.plusDays(1), PaymentMode.UPI));

        // Then
        assertThat(headOf(result).part(LONG_TERM_OTHER)).isEqualTo(Money.of("6000000"));
        assertThat(severities(result)).containsExactlyInAnyOrderEntriesOf(Map.of(DEEMING, Severity.ATTENTION));
    }

    @ParameterizedTest(name = "TY {0}-{0}+1: paid in CBDC -> gain {1}")
    @CsvSource({"2025, 6000000", "2026, 5000000"})
    void headOf_whenPaidInCentralBankDigitalCurrency_countsItFromTheRules2026Only(int year, String gain) {
        // Given / When — r.6ABBA (TY 2025-26) does not list it; r.48(i) (from TY 2026-27) does
        NodeResult result = runOf(year, agreedInMay(year, 9500000, PaymentMode.CENTRAL_BANK_DIGITAL_CURRENCY));

        // Then
        assertThat(headOf(result).part(LONG_TERM_OTHER)).isEqualTo(Money.of(gain));
    }

    @Test
    void ruleData_whenItListsPaymentModes_namesOnlyModesThePortfolioRecords() throws IOException {
        // Given — the shipped row's every version
        JsonNode row = JsonMapper.builder().build().readTree(
                Files.readString(Path.of("src/main/resources/rulepacks/timeline/law/rules/CG-FULL-VALUE-STAMPDUTY.json")));

        // When
        List<String> listed = new ArrayList<>();
        row.get("versions").forEach(version -> version.get("definition").get("agreementPaymentModes")
                .forEach(mode -> listed.add(mode.asString())));

        // Then — a code the portfolio cannot record would never match a payment, silently
        assertThat(listed).isNotEmpty().allSatisfy(mode -> assertThat(Arrays.stream(PaymentMode.values())
                .map(Enum::name)).contains(mode));
    }

    private static String noticeOf(NodeResult result) {
        return result.annotations().stream().flatMap(annotation -> annotation.notices().stream())
                .filter(notice -> notice.relatedRules().contains(DEEMING)).map(Notice::message).findFirst()
                .orElseThrow();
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
