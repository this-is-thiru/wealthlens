package com.thiru.wealthlens.portfolio.trade.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyImprovement;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyPreviousOwner;
import com.thiru.wealthlens.portfolio.trade.dto.PropertySaleRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.PropertySaleRequest;
import com.thiru.wealthlens.portfolio.trade.dto.PropertySaleResponse;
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

/**
 * A property sale received by gift, will or inheritance (W-226): stored with its mode and its previous owner as entered,
 * refused where the mode and the previous owner do not go together. Whether the previous owner's facts are taken is the
 * tax side's ({@code PreviousOwnerCapitalGainsTest}).
 */
@ExtendWith(MockitoExtension.class)
class PropertyReceivedSaleServiceTest {

    private static final UserMail USER = UserMail.from("user@example.com");

    private static final LocalDate RECEIVED = LocalDate.of(2019, 8, 1);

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

    /** Inherited on 1-8-2019 from a father who bought on 1-7-2003 for 40,00,000 with 2,40,000 stamp duty. */
    private static PropertySaleRequest inherited() {
        PropertySaleRequest request = new PropertySaleRequest();
        request.setPropertyName("Plot 11");
        request.setAcquisitionMode(AcquisitionMode.INHERITANCE);
        request.setAcquiredOn(RECEIVED);
        request.setPreviousOwner(new PropertyPreviousOwner(LocalDate.of(2003, 7, 1), 4000000.0, null,
                Map.of("STAMP_DUTY", 240000.0), List.of(new PropertyImprovement(LocalDate.of(2010, 5, 1), 1000000))));
        request.setTransferredOn(LocalDate.of(2025, 10, 1));
        request.setConsiderationRupees(16000000);
        request.setStampDutyValueRupees(16000000.0);
        request.setTransferExpenses(Map.of("BROKERAGE", 160000.0));
        return request;
    }

    private TradeOutcomeEntity saved(PropertySaleRequest request) {
        propertySaleService.recordSale(USER, request);
        ArgumentCaptor<TradeOutcomeEntity> row = ArgumentCaptor.forClass(TradeOutcomeEntity.class);
        verify(tradeOutcomeRepository).save(row.capture());
        return row.getValue();
    }

    @Test
    void recordSale_whenInherited_storesTheModeAndThePreviousOwnerAsEntered() {
        // When
        TradeOutcomeEntity row = saved(inherited());

        // Then
        assertThat(row.getAcquisitionMode()).isEqualTo(AcquisitionMode.INHERITANCE);
        assertThat(row.getBuyDate()).isEqualTo(RECEIVED);
        MoneyAssert.assertMoney(0, row.getOriginalBuyPrice());
        assertThat(row.getBuyChargeBreakup()).isEmpty();
        PropertyPreviousOwner owner = row.getPreviousOwner();
        assertThat(owner.acquiredOn()).isEqualTo(LocalDate.of(2003, 7, 1));
        MoneyAssert.assertMoney(4000000, owner.costRupees());
        MoneyAssert.assertMoney(240000, owner.acquisitionExpenses().get("STAMP_DUTY"));
        assertThat(owner.improvements()).extracting(PropertyImprovement::improvedOn).containsExactly(LocalDate.of(2010, 5, 1));
        assertThat(PropertySaleResponse.from(row).acquisitionMode()).isEqualTo(AcquisitionMode.INHERITANCE);
        assertThat(PropertySaleResponse.from(row).previousOwner()).isEqualTo(owner);
    }

    @Test
    void recordSale_whenInherited_totalsTheRowsBuySideAtThePreviousOwnersCost() {
        // When
        TradeOutcomeEntity row = saved(inherited());

        // Then — buy 40,00,000 + 2,40,000; sell 1,60,00,000 - 1,60,000; net 1,58,40,000 - 42,40,000 = 1,16,00,000
        MoneyAssert.assertMoney(4240000, row.getTotalBuyValue());
        MoneyAssert.assertMoney(11600000, row.getNetProfit());
    }

    @Test
    void recordSale_whenBoughtWithTheModeLeftOut_storesAPurchaseWithNoPreviousOwner() {
        // Given
        PropertySaleRequest request = inherited();
        request.setAcquisitionMode(null);
        request.setPreviousOwner(null);
        request.setCostRupees(4000000);

        // When
        TradeOutcomeEntity row = saved(request);

        // Then
        assertThat(row.getAcquisitionMode()).isEqualTo(AcquisitionMode.PURCHASE);
        assertThat(row.getPreviousOwner()).isNull();
    }

    @Test
    void recordSale_whenBoughtBelowItsStampDutyValueAndTaxed_storesTheAmountAndTotalsTheBuySideWithIt() {
        // Given — W-453b: bought for 40,00,000 with 2,40,000 stamp duty, 10,00,000 taxed as income on receipt
        PropertySaleRequest request = inherited();
        request.setAcquisitionMode(null);
        request.setPreviousOwner(null);
        request.setCostRupees(4000000);
        request.setAcquisitionExpenses(Map.of("STAMP_DUTY", 240000.0));
        request.setTaxedOnReceiptRupees(1000000.0);

        // When
        TradeOutcomeEntity row = saved(request);

        // Then — stored as entered; buy 40,00,000 + 10,00,000, the stamp duty within it (W-453b)
        MoneyAssert.assertMoney(1000000, row.getTaxedOnReceipt());
        MoneyAssert.assertMoney(5000000, row.getTotalBuyValue());
    }

    @Test
    void recordSale_whenTheAmountTaxedOnReceiptIsNil_refusesBeforeAnyRead() {
        // Given
        PropertySaleRequest request = inherited();
        request.setTaxedOnReceiptRupees(0.0);

        // When / Then
        assertThatThrownBy(() -> propertySaleService.recordSale(USER, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("The amount taxed as your income when you received the property must be above nil; leave it"
                        + " out where none was taxed")
                .extracting(refused -> ((ExplainedRefusalException) refused).getFacts())
                .isEqualTo(new PropertySaleRefusal(PropertySaleRefusalReason.TAXED_ON_RECEIPT_NOT_ABOVE_NIL));
        verify(tradeOutcomeRepository, never()).existsById(anyString());
        verify(tradeOutcomeRepository, never()).save(any());
    }

    static Stream<Arguments> mismatchedReceipts() {
        return Stream.of(
                refused(PropertySaleRefusalReason.PREVIOUS_OWNER_MISSING, r -> r.setPreviousOwner(null), "A property received by INHERITANCE needs its previous owner: the"
                        + " date they acquired it and what it cost them"),
                refused(PropertySaleRefusalReason.OWN_COST_NOT_EXPECTED, r -> r.setCostRupees(100000), "A property received by INHERITANCE has no cost or acquisition"
                        + " expense of your own: enter the previous owner's under previousOwner"),
                refused(PropertySaleRefusalReason.OWN_COST_NOT_EXPECTED, r -> r.setAcquisitionExpenses(Map.of("LEGAL_FEE", 5000.0)), "A property received by INHERITANCE"
                        + " has no cost or acquisition expense of your own: enter the previous owner's under previousOwner"),
                refused(PropertySaleRefusalReason.PREVIOUS_OWNER_NOT_EXPECTED, r -> {
                    r.setAcquisitionMode(AcquisitionMode.PURCHASE);
                    r.setCostRupees(4000000);
                }, "A property bought has no previous owner to enter; one is entered only for a property received by"
                        + " gift, will or inheritance"),
                refused(PropertySaleRefusalReason.ACQUISITION_MODE_NOT_TAKEN, r -> r.setAcquisitionMode(AcquisitionMode.CORPORATE_ACTION),
                        "A property is acquired by PURCHASE, GIFT, WILL, INHERITANCE, PARTITION, LIQUIDATION or DISSOLUTION, not"
                                + " CORPORATE_ACTION"),
                refused(PropertySaleRefusalReason.PREVIOUS_OWNER_AFTER_RECEIPT, r -> r.setPreviousOwner(owner(LocalDate.of(2019, 8, 2), 4000000.0, List.of())),
                        "The previous owner acquired the property before you received it on 2019-08-01, but their date is"
                                + " 2019-08-02"),
                refused(PropertySaleRefusalReason.PREVIOUS_OWNER_COST_OR_VALUE, r -> r.setPreviousOwner(new PropertyPreviousOwner(LocalDate.of(2003, 7, 1), 4000000.0, 3500000.0,
                        Map.of(), List.of())), "A previous owner needs either what the property cost them or, where that"
                        + " cannot be ascertained, its fair market value on the day they acquired it; give one, not both"),
                refused(PropertySaleRefusalReason.PREVIOUS_OWNER_COST_OR_VALUE, r -> r.setPreviousOwner(new PropertyPreviousOwner(LocalDate.of(2003, 7, 1), null, null, Map.of(),
                        List.of())), "A previous owner needs either what the property cost them or, where that cannot be"
                        + " ascertained, its fair market value on the day they acquired it; give one, not both"),
                refused(PropertySaleRefusalReason.PREVIOUS_OWNER_INCOMPLETE, r -> r.setPreviousOwner(new PropertyPreviousOwner(LocalDate.of(2003, 7, 1), null, 0.0, Map.of(),
                        List.of())), "A previous owner needs the date they acquired the property, a cost or value above"
                        + " nil"),
                refused(PropertySaleRefusalReason.PREVIOUS_OWNER_INCOMPLETE, r -> r.setPreviousOwner(owner(LocalDate.of(2003, 7, 1), 0.0, List.of())), "A previous owner needs"
                        + " the date they acquired the property, a cost or value above nil and their improvements; leave"
                        + " the improvements empty if there were none"),
                refused(PropertySaleRefusalReason.IMPROVEMENT_OUTSIDE_OWNERSHIP, r -> r.setPreviousOwner(owner(LocalDate.of(2003, 7, 1), 4000000.0,
                        List.of(new PropertyImprovement(LocalDate.of(2019, 8, 2), 100000)))),
                        "An improvement is made while the property is owned, between 2003-07-01 and 2019-08-01, but one is"
                                + " dated 2019-08-02"),
                refused(PropertySaleRefusalReason.EXPENSE_NOT_KNOWN, r -> r.setPreviousOwner(new PropertyPreviousOwner(LocalDate.of(2003, 7, 1), 4000000.0, null,
                        Map.of("PAINTING", 100.0), List.of())), "The expense PAINTING is not one of"));
    }

    private static PropertyPreviousOwner owner(LocalDate acquiredOn, Double cost, List<PropertyImprovement> improvements) {
        return new PropertyPreviousOwner(acquiredOn, cost, null, Map.of(), improvements);
    }

    private static Arguments refused(PropertySaleRefusalReason reason, Consumer<PropertySaleRequest> change, String message) {
        return Arguments.of(reason, change, message);
    }

    @ParameterizedTest
    @MethodSource("mismatchedReceipts")
    void recordSale_whenTheModeAndThePreviousOwnerDoNotGoTogether_refusesBeforeAnyRead(
            PropertySaleRefusalReason reason, Consumer<PropertySaleRequest> change,
            String message) {
        // Given
        PropertySaleRequest request = inherited();
        change.accept(request);

        // When / Then
        assertThatThrownBy(() -> propertySaleService.recordSale(USER, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageStartingWith(message)
                .extracting(refused -> ((ExplainedRefusalException) refused).getFacts()).isEqualTo(new PropertySaleRefusal(reason));
        verify(tradeOutcomeRepository, never()).existsById(anyString());
        verify(tradeOutcomeRepository, never()).save(any());
    }
}
