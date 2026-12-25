package com.thiru.wealthlens.portfolio.trade.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeComputation;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.service.CoveredPeriods;
import com.thiru.wealthlens.portfolio.importing.service.intake.ImportFileReads;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.profitloss.dto.context.ProfitLossContext;
import com.thiru.wealthlens.portfolio.profitloss.service.ProfitAndLossService;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.testsupport.MoneyAssert;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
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
 * What a V2 buy's lot carries as its charges (W-223, D-437): the engine's figure when it has one, the entered 240 when it could
 * not price the trade. Every row is the plan's table.
 */
@ExtendWith(MockitoExtension.class)
class PortfolioServiceCostBasisTest {

    private static final double ENTERED = 240.0;

    @Mock
    private PortfolioRepository portfolioRepository;

    @Mock
    private ChargeRecordingGateway chargeRecordingGateway;

    @Mock
    private ProfitAndLossService profitAndLossService;

    @Spy
    private final ImportFileReads importFileReads = new ImportFileReads(mock(CorporateActionRepository.class));

    @Mock
    private CoveredPeriods coveredPeriods;

    @Mock
    private InstrumentService instrumentService;

    @InjectMocks
    private PortfolioService portfolioService;

    private static AssetRequest buy() {
        AssetRequest request = new AssetRequest();
        request.setStockCode("SGB-1");
        request.setStockName("A gold bond");
        request.setAssetType(AssetType.GOLD_BOND);
        request.setPrice(5000.0);
        request.setQuantity(10.0);
        request.setTransactionType(TransactionType.BUY);
        request.setTransactionDate(LocalDate.of(2026, 1, 15));
        request.setBrokerCharges(ENTERED);
        return request;
    }

    private static ChargeComputation computed(ChargeResolution resolution, double total) {
        return new ChargeComputation(null, null, null, null, null, resolution, List.of(), total);
    }

    private double lotChargesAfterBuying(Optional<ChargeComputation> computation) {
        when(chargeRecordingGateway.record(any(), any())).thenReturn(computation);
        portfolioService.buyStockV2(UserMail.from("user@example.com"), "t-1", buy());
        ArgumentCaptor<AssetEntity> lot = ArgumentCaptor.forClass(AssetEntity.class);
        verify(portfolioRepository).save(lot.capture());
        return lot.getValue().getBrokerCharges();
    }

    static Stream<Arguments> computations() {
        return Stream.of(
                Arguments.of("no card", computed(ChargeResolution.NO_SCHEDULE, 0.0), ENTERED),
                Arguments.of("a card with no rule for the event", computed(ChargeResolution.NO_MATCHING_RULES, 0.0), ENTERED),
                Arguments.of("no instrument profile", computed(ChargeResolution.NO_INSTRUMENT_PROFILE, 0.0), ENTERED),
                Arguments.of("no statutory card", computed(ChargeResolution.NO_STATUTORY_SCHEDULE, 0.0), ENTERED),
                Arguments.of("a resolved figure", computed(ChargeResolution.RESOLVED, 45.5), 45.5),
                Arguments.of("a corporate-action exemption", computed(ChargeResolution.CORPORATE_ACTION_EXEMPT, 0.0), 0.0));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("computations")
    void buyStockV2_whenPriced_keepsTheEnteredChargeUnlessThereIsAFigure(String name, ChargeComputation computation,
            double expected) {
        // When / Then
        MoneyAssert.assertMoney(expected, lotChargesAfterBuying(Optional.of(computation)));
    }

    @Test
    void buyStockV2_whenTheEngineDeclines_keepsTheEnteredCharge() {
        // When / Then
        MoneyAssert.assertMoney(ENTERED, lotChargesAfterBuying(Optional.empty()));
    }

    /** An opening's staged intraday trade is charged on the intraday segment though its file names delivery, and reads no lot (W-615). */
    @Test
    void priceOpeningBackfill_whenTheTradeIsIntraday_pricesItOnTheIntradaySegment() {
        // Given
        AssetRequest buy = buy();
        buy.setTradeNature(TradeNature.INTRADAY);
        buy.setSegment(TradeSegment.DELIVERY);
        Optional<ChargeComputation> priced = Optional.of(computed(ChargeResolution.RESOLVED, 30.34));
        when(chargeRecordingGateway.record(any(), any())).thenReturn(priced);
        UserMail user = UserMail.from("user@example.com");

        // When
        portfolioService.priceOpeningBackfill(user, buy, "t-1", () -> {
            throw new IllegalStateException("an intraday trade reads no sale rows");
        });

        // Then
        ArgumentCaptor<ProfitLossContext> context = ArgumentCaptor.forClass(ProfitLossContext.class);
        verify(chargeRecordingGateway).record(any(), context.capture());
        assertThat(context.getValue().segment()).isEqualTo(TradeSegment.INTRADAY);
        verify(profitAndLossService).updateProfitAndLoss(user, context.getValue(), priced);
        verifyNoInteractions(portfolioRepository);
    }
}
