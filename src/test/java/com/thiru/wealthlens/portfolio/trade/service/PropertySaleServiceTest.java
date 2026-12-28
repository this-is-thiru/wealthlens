package com.thiru.wealthlens.portfolio.trade.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyAgreement;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyImprovement;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyPayment;
import com.thiru.wealthlens.portfolio.trade.dto.PropertySaleRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.PropertySaleRequest;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyValuation;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PaymentMode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PropertySaleRefusalReason;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.testsupport.MoneyAssert;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PropertySaleServiceTest {

    private static final UserMail USER = UserMail.from("user@example.com");

    private static final String AGREEMENT = "An agreement needs its date, the stamp duty value on that date above nil and"
            + " its payments; leave the payments empty if there were none";

    private static final String PAYMENT = "A payment needs the date it was made, an amount above nil and its mode";

    private static final LocalDate AGREED_ON = LocalDate.of(2025, 5, 10);

    private static PropertyAgreement agreement(PropertyPayment... payments) {
        return new PropertyAgreement(AGREED_ON, 9500000, List.of(payments));
    }

    private static final String VALUATION = "A valuation needs the date it is for, a fair market value above nil and,"
            + " where one is given, a stamp-duty value above nil";

    @Mock
    private TradeOutcomeRepository tradeOutcomeRepository;

    @Mock
    private AccountHolders accountHolders;

    @BeforeEach
    void ownHolder() {
        AccountHolderEntity own = new AccountHolderEntity();
        own.setId("own-holder");
        own.setName("Self");
        lenient().when(accountHolders.resolve(any(), any())).thenReturn(own);
    }

    @Spy
    private Clock clock = Clock.fixed(Instant.parse("2026-12-26T00:00:00Z"), ZoneOffset.UTC);

    @InjectMocks
    private PropertySaleService propertySaleService;

    @Test
    void recordSale_whenSoldAfterToday_refusesAndSavesNothing() {
        // Given: today is 26 Dec 2026
        PropertySaleRequest tomorrow = sale();
        tomorrow.setTransferredOn(LocalDate.of(2026, 12, 27));

        // When / Then
        assertThatThrownBy(() -> propertySaleService.recordSale(USER, tomorrow)).isInstanceOf(BadRequestException.class)
                .hasMessage("A property sale cannot be dated in the future: 2026-12-27");
        verify(tradeOutcomeRepository, never()).save(any());
    }

    private static PropertySaleRequest sale() {
        PropertySaleRequest request = new PropertySaleRequest();
        request.setPropertyName(" Plot 7 ");
        request.setAcquiredOn(LocalDate.of(2015, 6, 1));
        request.setCostRupees(4000000);
        request.setAcquisitionExpenses(Map.of("STAMP_DUTY", 280000.0, "REGISTRATION", 40000.0));
        request.setTransferredOn(LocalDate.of(2025, 9, 1));
        request.setConsiderationRupees(10000000);
        request.setStampDutyValueRupees(10500000.0);
        request.setTransferExpenses(Map.of("BROKERAGE", 100000.0));
        return request;
    }

    private TradeOutcomeEntity saved(PropertySaleRequest request) {
        propertySaleService.recordSale(USER, request);
        ArgumentCaptor<TradeOutcomeEntity> row = ArgumentCaptor.forClass(TradeOutcomeEntity.class);
        verify(tradeOutcomeRepository).save(row.capture());
        return row.getValue();
    }

    @Test
    void recordSale_whenWellFormed_savesTheFactsTheSummaryReads() {
        // When
        TradeOutcomeEntity row = saved(sale());

        // Then
        assertThat(row.getEmail()).isEqualTo("user@example.com");
        assertThat(row.getStockCode()).isEqualTo("Plot 7");
        assertThat(row.getAssetType()).isEqualTo(AssetType.LAND_OR_BUILDING);
        assertThat(row.getAcquisitionMode()).isEqualTo(AcquisitionMode.PURCHASE);
        assertThat(row.getBuyDate()).isEqualTo(LocalDate.of(2015, 6, 1));
        assertThat(row.getSellDate()).isEqualTo(LocalDate.of(2025, 9, 1));
        assertThat(row.getBuyQuantity()).isEqualTo(1.0);
        assertThat(row.getSellQuantity()).isEqualTo(1.0);
        assertThat(row.getFinancialYear()).isEqualTo("2025-2026");
        assertThat(row.getBuyChargeBreakup()).containsOnlyKeys("STAMP_DUTY", "REGISTRATION");
        assertThat(row.getSellChargeBreakup()).containsOnlyKeys("BROKERAGE");
        MoneyAssert.assertMoney(4000000, row.getCorporateActionAdjustedBuyPrice());
        MoneyAssert.assertMoney(10000000, row.getSellPrice());
        MoneyAssert.assertMoney(280000, row.getBuyChargeBreakup().get("STAMP_DUTY"));
        MoneyAssert.assertMoney(100000, row.getSellChargeBreakup().get("BROKERAGE"));
    }

    @Test
    void recordSale_whenWellFormed_storesTheStampDutyValueAsEntered() {
        // Given
        PropertySaleRequest request = sale();

        // When
        TradeOutcomeEntity row = saved(request);

        // Then — kept beside the price, never in place of it: which one is taxed is the tax side's (W-088g6)
        MoneyAssert.assertMoney(10500000, row.getStampDutyValue());
        MoneyAssert.assertMoney(10000000, row.getSellPrice());
    }

    @Test
    void recordSale_whenImprovementsAreEntered_storesThemAsEnteredWhateverTheirDate() {
        // Given — one on the purchase day, one on the sale day, one before 1-4-2001 would be for an older plot: whether each
        // counts is the tax side's (W-088g7), so portfolio keeps all within the ownership
        PropertySaleRequest request = sale();
        request.setImprovements(List.of(new PropertyImprovement(LocalDate.of(2015, 6, 1), 250000.004),
                new PropertyImprovement(LocalDate.of(2025, 9, 1), 100000)));

        // When
        TradeOutcomeEntity row = saved(request);

        // Then — to the paisa, in the order entered
        assertThat(row.getImprovements()).extracting(PropertyImprovement::improvedOn)
                .containsExactly(LocalDate.of(2015, 6, 1), LocalDate.of(2025, 9, 1));
        MoneyAssert.assertMoney(250000, row.getImprovements().get(0).costRupees());
        MoneyAssert.assertMoney(100000, row.getImprovements().get(1).costRupees());
    }

    @Test
    void recordSale_whenAValuationIsEntered_storesItAsEnteredWhateverItsDate() {
        // Given — W-088g8: whether the value can be taken is the tax side's; a plot bought 2015 is stored all the same
        PropertySaleRequest request = sale();
        request.setValuation(new PropertyValuation(LocalDate.of(2001, 4, 1), 2500000.004, 2000000.0));

        // When
        TradeOutcomeEntity row = saved(request);

        // Then — to the paisa
        assertThat(row.getValuationDate()).isEqualTo(LocalDate.of(2001, 4, 1));
        MoneyAssert.assertMoney(2500000, row.getValuationFairMarketValue());
        MoneyAssert.assertMoney(2000000, row.getValuationStampDutyValue());
    }

    @Test
    void recordSale_whenNoValuationIsEntered_storesNone() {
        // Given / When
        TradeOutcomeEntity row = saved(sale());

        // Then
        assertThat(row.getValuationDate()).isNull();
        assertThat(row.getValuationFairMarketValue()).isNull();
        assertThat(row.getValuationStampDutyValue()).isNull();
    }

    @Test
    void recordSale_whenAnAgreementIsEntered_storesItAsEnteredWhateverItsModes() {
        // Given — W-088g6b: whether the value can be taken is the tax side's; a cash payment is stored all the same
        PropertySaleRequest request = sale();
        request.setAgreement(new PropertyAgreement(AGREED_ON, 9500000.004,
                List.of(new PropertyPayment(AGREED_ON, 500000.004, PaymentMode.UPI),
                        new PropertyPayment(AGREED_ON.plusDays(1), 100000, PaymentMode.CASH))));

        // When
        TradeOutcomeEntity row = saved(request);

        // Then — to the paisa, the payments in their order
        PropertyAgreement stored = row.getAgreement();
        assertThat(stored.agreedOn()).isEqualTo(AGREED_ON);
        MoneyAssert.assertMoney(9500000, stored.stampDutyValueRupees());
        assertThat(stored.payments()).extracting(PropertyPayment::paidOn, PropertyPayment::mode)
                .containsExactly(tuple(AGREED_ON, PaymentMode.UPI),
                        tuple(AGREED_ON.plusDays(1), PaymentMode.CASH));
        MoneyAssert.assertMoney(500000, stored.payments().get(0).rupees());
    }

    @Test
    void recordSale_whenNoAgreementIsEntered_storesNone() {
        // Given / When / Then
        assertThat(saved(sale()).getAgreement()).isNull();
    }

    @Test
    void recordSale_whenWellFormed_totalsTheRowsOwnFigures() {
        // When
        TradeOutcomeEntity row = saved(sale());

        // Then — buy 40,00,000 + 3,20,000; sell 1,00,00,000 − 1,00,000; net 99,00,000 − 43,20,000 = 55,80,000
        MoneyAssert.assertMoney(320000, row.getBuyBrokerCharges());
        MoneyAssert.assertMoney(100000, row.getSellBrokerCharges());
        MoneyAssert.assertMoney(4320000, row.getTotalBuyValue());
        MoneyAssert.assertMoney(9900000, row.getTotalSellValue());
        MoneyAssert.assertMoney(5580000, row.getNetProfit());
    }

    @Test
    void recordSale_whenExpensesAreLeftOut_savesEmptyBreakdowns() {
        // Given — the request's own defaults, as an omitted JSON field leaves them
        PropertySaleRequest request = sale();
        request.setAcquisitionExpenses(new HashMap<>());
        request.setTransferExpenses(new HashMap<>());

        // When
        TradeOutcomeEntity row = saved(request);

        // Then
        assertThat(row.getBuyChargeBreakup()).isEmpty();
        assertThat(row.getSellChargeBreakup()).isEmpty();
        MoneyAssert.assertMoney(6000000, row.getNetProfit());
    }

    @Test
    void recordSale_whenTheSameSaleIsPostedTwice_refusesTheSecond() {
        // Given — the first post's row id, the same name however it is padded
        TradeOutcomeEntity first = saved(sale());
        when(tradeOutcomeRepository.existsById(first.getId())).thenReturn(true);
        PropertySaleRequest again = sale();
        again.setPropertyName("Plot 7");

        // When / Then
        assertThatThrownBy(() -> propertySaleService.recordSale(USER, again))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("The sale of Plot 7 bought on 2015-06-01 and sold on 2025-09-01 is already recorded");
        verify(tradeOutcomeRepository).save(any());
    }

    @Test
    void recordSale_whenAnotherUserSellsTheSameName_isADifferentRow() {
        // Given
        TradeOutcomeEntity mine = saved(sale());

        // When
        propertySaleService.recordSale(UserMail.from("other@example.com"), sale());

        // Then
        ArgumentCaptor<TradeOutcomeEntity> rows = ArgumentCaptor.forClass(TradeOutcomeEntity.class);
        verify(tradeOutcomeRepository, times(2)).save(rows.capture());
        assertThat(rows.getAllValues().get(1).getId()).isNotEqualTo(mine.getId());
    }

    static Stream<Arguments> malformedSales() {
        return Stream.of(
                malformed(PropertySaleRefusalReason.NAME_MISSING, r -> r.setPropertyName(null), "A property sale needs the property's name"),
                malformed(PropertySaleRefusalReason.NAME_MISSING, r -> r.setPropertyName("  "), "A property sale needs the property's name"),
                malformed(PropertySaleRefusalReason.DATES_MISSING, r -> r.setAcquiredOn(null),
                        "A property sale needs both the date it was bought and the date it was sold"),
                malformed(PropertySaleRefusalReason.DATES_MISSING, r -> r.setTransferredOn(null),
                        "A property sale needs both the date it was bought and the date it was sold"),
                malformed(PropertySaleRefusalReason.SOLD_BY_THE_PURCHASE_DAY, r -> r.setTransferredOn(LocalDate.of(2015, 6, 1)),
                        "A property is sold after it is bought, but it was bought on 2015-06-01 and sold on 2015-06-01"),
                malformed(PropertySaleRefusalReason.COST_MISSING, r -> r.setCostRupees(0), "A property bought needs its cost above nil"),
                malformed(PropertySaleRefusalReason.SALE_PRICE_MISSING, r -> r.setConsiderationRupees(-1), "A property sale needs a sale price above nil"),
                malformed(PropertySaleRefusalReason.STAMP_DUTY_VALUE_MISSING, r -> r.setStampDutyValueRupees(null), "A property sale needs its stamp duty value above nil: the"
                        + " value the stamp authority adopted or assessed for the sale"),
                malformed(PropertySaleRefusalReason.STAMP_DUTY_VALUE_MISSING, r -> r.setStampDutyValueRupees(0.0), "A property sale needs its stamp duty value above nil: the"
                        + " value the stamp authority adopted or assessed for the sale"),
                malformed(PropertySaleRefusalReason.EXPENSES_MISSING, r -> r.setAcquisitionExpenses(null), "A property sale's expenses are a map of code to rupees;"
                        + " leave it out or empty if there were none"),
                malformed(PropertySaleRefusalReason.EXPENSE_NOT_KNOWN, r -> r.setTransferExpenses(Map.of("PAINTING", 100.0)),
                        "The expense PAINTING is not one of [STAMP_DUTY, REGISTRATION, BROKERAGE, LEGAL_FEE]"),
                malformed(PropertySaleRefusalReason.EXPENSE_AMOUNT_MISSING, r -> r.setAcquisitionExpenses(Map.of("STAMP_DUTY", -1.0)),
                        "The expense STAMP_DUTY needs an amount of nil or more"),
                malformed(PropertySaleRefusalReason.VALUATION_INCOMPLETE, r -> r.setValuation(new PropertyValuation(null, 2500000, null)), VALUATION),
                malformed(PropertySaleRefusalReason.VALUATION_INCOMPLETE, r -> r.setValuation(new PropertyValuation(LocalDate.of(2001, 4, 1), 0, null)), VALUATION),
                malformed(PropertySaleRefusalReason.VALUATION_INCOMPLETE, r -> r.setValuation(new PropertyValuation(LocalDate.of(2001, 4, 1), 2500000, 0.0)), VALUATION),
                malformed(PropertySaleRefusalReason.AGREEMENT_INCOMPLETE, r -> r.setAgreement(new PropertyAgreement(null, 9500000, List.of())), AGREEMENT),
                malformed(PropertySaleRefusalReason.AGREEMENT_INCOMPLETE, r -> r.setAgreement(new PropertyAgreement(AGREED_ON, 0, List.of())), AGREEMENT),
                malformed(PropertySaleRefusalReason.AGREEMENT_INCOMPLETE, r -> r.setAgreement(new PropertyAgreement(AGREED_ON, 9500000, null)), AGREEMENT),
                malformed(PropertySaleRefusalReason.AGREEMENT_AFTER_SALE, r -> r.setAgreement(new PropertyAgreement(LocalDate.of(2025, 9, 2), 9500000, List.of())),
                        "An agreement fixing the price comes on or before the sale, but it is dated 2025-09-02 and the"
                                + " sale 2025-09-01"),
                malformed(PropertySaleRefusalReason.PAYMENT_INCOMPLETE, r -> r.setAgreement(agreement(new PropertyPayment(AGREED_ON, 0, PaymentMode.UPI))), PAYMENT),
                malformed(PropertySaleRefusalReason.PAYMENT_INCOMPLETE, r -> r.setAgreement(agreement(new PropertyPayment(null, 500000, PaymentMode.UPI))), PAYMENT),
                malformed(PropertySaleRefusalReason.PAYMENT_INCOMPLETE, r -> r.setAgreement(agreement(new PropertyPayment(AGREED_ON, 500000, null))), PAYMENT),
                malformed(PropertySaleRefusalReason.PAYMENT_AFTER_SALE, r -> r.setAgreement(agreement(new PropertyPayment(LocalDate.of(2025, 9, 2), 500000,
                        PaymentMode.UPI))), "A payment towards the price is made by the sale on 2025-09-01, but one is"
                                + " dated 2025-09-02"),
                malformed(PropertySaleRefusalReason.PAYMENTS_ABOVE_PRICE, r -> r.setAgreement(agreement(new PropertyPayment(AGREED_ON, 6000000, PaymentMode.UPI),
                        new PropertyPayment(AGREED_ON, 4000001, PaymentMode.NEFT))),
                        "The payments towards the price add up to more than the sale price"),
                malformed(PropertySaleRefusalReason.IMPROVEMENTS_MISSING, r -> r.setImprovements(null), "A property sale's improvements are a list of date and cost;"
                        + " leave it out or empty if there were none"),
                malformed(PropertySaleRefusalReason.IMPROVEMENT_INCOMPLETE, r -> r.setImprovements(List.of(new PropertyImprovement(LocalDate.of(2018, 9, 15), 0))),
                        "An improvement needs the date it was made and a cost above nil"),
                malformed(PropertySaleRefusalReason.IMPROVEMENT_INCOMPLETE, r -> r.setImprovements(List.of(new PropertyImprovement(null, 100000))),
                        "An improvement needs the date it was made and a cost above nil"),
                malformed(PropertySaleRefusalReason.IMPROVEMENT_OUTSIDE_OWNERSHIP, r -> r.setImprovements(List.of(new PropertyImprovement(LocalDate.of(2015, 5, 31), 100000))),
                        "An improvement is made while the property is owned, between 2015-06-01 and 2025-09-01, but one"
                                + " is dated 2015-05-31"),
                malformed(PropertySaleRefusalReason.IMPROVEMENT_OUTSIDE_OWNERSHIP, r -> r.setImprovements(List.of(new PropertyImprovement(LocalDate.of(2025, 9, 2), 100000))),
                        "An improvement is made while the property is owned, between 2015-06-01 and 2025-09-01, but one"
                                + " is dated 2025-09-02"));
    }

    private static Arguments malformed(PropertySaleRefusalReason reason, Consumer<PropertySaleRequest> change, String message) {
        return Arguments.of(reason, change, message);
    }

    @ParameterizedTest
    @MethodSource("malformedSales")
    void recordSale_whenMalformed_refusesBeforeAnyRead(PropertySaleRefusalReason reason, Consumer<PropertySaleRequest> change,
            String message) {
        // Given
        PropertySaleRequest request = sale();
        change.accept(request);

        // When / Then
        assertThatThrownBy(() -> propertySaleService.recordSale(USER, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessage(message)
                .extracting(refused -> ((ExplainedRefusalException) refused).getFacts()).isEqualTo(new PropertySaleRefusal(reason));
        verify(tradeOutcomeRepository, never()).existsById(anyString());
        verify(tradeOutcomeRepository, never()).save(any());
    }
}
