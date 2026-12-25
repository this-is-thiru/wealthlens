package com.thiru.wealthlens.brokercharges.service;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.brokercharges.dto.context.ChargeComputation;
import com.thiru.wealthlens.brokercharges.dto.context.ChargeContext;
import com.thiru.wealthlens.brokercharges.dto.context.LotSlice;
import com.thiru.wealthlens.brokercharges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.brokercharges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.brokercharges.dto.enums.ProfileGapReason;
import com.thiru.wealthlens.brokercharges.dto.response.ProfileGapReport;
import com.thiru.wealthlens.brokercharges.engine.ChargeEngine;
import com.thiru.wealthlens.brokercharges.entity.ChargeLine;
import com.thiru.wealthlens.brokercharges.entity.UserChargeEntity;
import com.thiru.wealthlens.brokercharges.repository.UserChargeRepository;
import com.thiru.wealthlens.portfolio.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.service.ledger.HoldingEntry;
import com.thiru.wealthlens.portfolio.service.ledger.HoldingLedger;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** What the review settles and what it leaves (W-666): never a row whose amounts would move. */
@ExtendWith(MockitoExtension.class)
class ProfileGapReviewTest {

    private static final String EMAIL = "gaps@example.com";
    private static final LocalDate BOUGHT = LocalDate.of(2023, 9, 4);
    private static final LocalDate SOLD = LocalDate.of(2024, 9, 11);

    @Mock
    private ChargeEngine chargeEngine;
    @Mock
    private UserChargeRepository userChargeRepository;
    @Mock
    private HoldingLedger holdingLedger;
    @Mock
    private TradeOutcomeRepository tradeOutcomeRepository;

    private ProfileGapReview review;

    @BeforeEach
    void setUp() {
        review = new ProfileGapReview(chargeEngine, userChargeRepository, holdingLedger, tradeOutcomeRepository,
                Clock.fixed(Instant.parse("2026-12-25T04:30:00Z"), ZoneOffset.UTC));
    }

    @Test
    void review_whenAPurchaseIsPricedAlike_settlesItAndStampsTheDay() {
        // Given
        UserChargeEntity buy = given(charge(ChargeEvent.BUY, Map.of("STAMP_DUTY", 0.0), 0.0), 0.0);
        priced(ChargeResolution.RESOLVED, Map.of("STAMP_DUTY", 0.0));

        // When
        ProfileGapReport report = review.review();

        // Then
        assertThat(report).isEqualTo(new ProfileGapReport(1, List.of()));
        assertThat(buy.getResolution()).isEqualTo(ChargeResolution.RESOLVED);
        assertThat(buy.getComputedOn()).isEqualTo(LocalDateTime.of(2026, 12, 25, 4, 30));
        assertMoney(0.0, buy.getTotalCharges());
        verify(userChargeRepository).save(buy);
    }

    @Test
    void review_whenASaleGainsANilExitLoad_settlesItFromTheLotsItTook() {
        // Given — 30 units bought on 4 September 2023
        UserChargeEntity sale = given(charge(ChargeEvent.SELL, Map.of(), 0.0), 0.0);
        lots(lot(BOUGHT, 30.0));
        priced(ChargeResolution.RESOLVED, Map.of("EXIT_LOAD", 0.0));

        // When
        ProfileGapReport report = review.review();

        // Then — no unit is taken to go free, since what earlier sales used of the lot is not on the record
        assertThat(report.settled()).isEqualTo(1);
        assertThat(sale.getAmountByCode()).containsOnlyKeys("EXIT_LOAD");
        ArgumentCaptor<ChargeContext> context = ArgumentCaptor.forClass(ChargeContext.class);
        verify(chargeEngine).compute(context.capture());
        assertThat(context.getValue().lots()).containsExactly(new LotSlice(30.0, BOUGHT, 100.0, 30.0, 30.0));
        assertThat(context.getValue().lots().getFirst().unitsCharged(10)).isEqualTo(30.0);
    }

    @Test
    void review_whenTheSaleWouldBearALoad_leavesItAndSaysSo() {
        // Given
        UserChargeEntity sale = given(charge(ChargeEvent.SELL, Map.of(), 0.0), 0.0);
        lots(lot(BOUGHT, 30.0));
        priced(ChargeResolution.RESOLVED, Map.of("EXIT_LOAD", 73.08));

        // When / Then
        assertLeft(sale, ProfileGapReason.AMOUNT_WOULD_CHANGE);
    }

    @Test
    void review_whenTheTradeCarriesAnEnteredCharge_leavesItSinceTheHoldingCostsThat() {
        // Given
        UserChargeEntity buy = given(charge(ChargeEvent.BUY, Map.of(), 0.0), 15.0);
        priced(ChargeResolution.RESOLVED, Map.of());

        // When / Then
        assertLeft(buy, ProfileGapReason.AMOUNT_WOULD_CHANGE);
    }

    @Test
    void review_whenTheStoredChargeWasAFigureAlready_settlesItWhateverWasEntered() {
        // Given — ₹1 of stamp duty was the holding's cost before and stays it
        given(charge(ChargeEvent.BUY, Map.of("STAMP_DUTY", 1.0), 1.0), 15.0);
        priced(ChargeResolution.RESOLVED, Map.of("STAMP_DUTY", 1.0));

        // When / Then
        assertThat(review.review().settled()).isEqualTo(1);
    }

    @Test
    void review_whenTheSchemeStillHasNoProfile_leavesTheSale() {
        // Given
        UserChargeEntity sale = given(charge(ChargeEvent.SELL, Map.of(), 0.0), 0.0);
        lots(lot(BOUGHT, 30.0));
        priced(ChargeResolution.NO_INSTRUMENT_PROFILE, Map.of());

        // When / Then
        assertLeft(sale, ProfileGapReason.STILL_A_GAP);
    }

    @Test
    void review_whenTheTradeOrItsLotsAreNotRecorded_leavesTheCharge() {
        // Given — a sale with no lots, one whose lot has no day, one whose lot has no quantity, a trade gone, and a movement's row
        UserChargeEntity noLots = given(charge(ChargeEvent.SELL, Map.of(), 0.0), 0.0);
        lots();
        assertLeft(noLots, ProfileGapReason.TRADE_NOT_RECORDED);
        lots(lot(BOUGHT, 30.0), lot(null, 5.0));
        assertLeft(noLots, ProfileGapReason.TRADE_NOT_RECORDED);
        lots(lot(BOUGHT, null));
        assertLeft(noLots, ProfileGapReason.TRADE_NOT_RECORDED);

        UserChargeEntity buy = given(charge(ChargeEvent.BUY, Map.of(), 0.0), 0.0);
        when(holdingLedger.entryOf(EMAIL, "trade")).thenReturn(Optional.empty());
        assertLeft(buy, ProfileGapReason.TRADE_NOT_RECORDED);
        when(holdingLedger.entryOf(EMAIL, "trade")).thenReturn(Optional.of(new HoldingEntry.Movement(new SecurityMovementEntity())));
        assertLeft(buy, ProfileGapReason.TRADE_NOT_RECORDED);
    }

    private void assertLeft(UserChargeEntity charge, ProfileGapReason reason) {
        assertThat(review.review()).isEqualTo(new ProfileGapReport(0,
                List.of(new ProfileGapReport.Left("trade", "FUND", charge.getEvent(), SOLD, reason))));
        assertThat(charge.getResolution()).isEqualTo(ChargeResolution.NO_INSTRUMENT_PROFILE);
        verify(userChargeRepository, never()).save(any());
    }

    private UserChargeEntity given(UserChargeEntity charge, double enteredCharge) {
        TransactionEntity trade = new TransactionEntity();
        trade.setId("trade");
        trade.setPrice(243.63);
        trade.setBrokerCharges(enteredCharge);
        when(userChargeRepository.findByResolutionOrderByTransactionDateAscIdAsc(ChargeResolution.NO_INSTRUMENT_PROFILE))
                .thenReturn(List.of(charge));
        when(holdingLedger.entryOf(EMAIL, "trade")).thenReturn(Optional.of(new HoldingEntry.Trade(trade, Optional.of(charge))));
        return charge;
    }

    private void lots(TradeOutcomeEntity... lots) {
        when(tradeOutcomeRepository.findByEmailAndSourceSellTransactionIdOrderById(EMAIL, "trade")).thenReturn(List.of(lots));
    }

    private static TradeOutcomeEntity lot(LocalDate boughtOn, Double quantity) {
        TradeOutcomeEntity lot = new TradeOutcomeEntity();
        lot.setBuyDate(boughtOn);
        lot.setSellQuantity(quantity);
        lot.setOriginalBuyPrice(100.0);
        return lot;
    }

    private void priced(ChargeResolution resolution, Map<String, Double> amounts) {
        List<ChargeLine> lines = amounts.entrySet().stream().map(amount -> {
            ChargeLine line = new ChargeLine();
            line.setCode(amount.getKey());
            line.setAmount(amount.getValue());
            return line;
        }).toList();
        double total = amounts.values().stream().mapToDouble(Double::doubleValue).sum();
        lenient().when(chargeEngine.compute(any()))
                .thenReturn(new ChargeComputation("card", "CARD", "law", "LAW", null, resolution, lines, total));
    }

    private static UserChargeEntity charge(ChargeEvent event, Map<String, Double> amounts, double total) {
        UserChargeEntity charge = new UserChargeEntity();
        charge.setEmail(EMAIL);
        charge.setTransactionId("trade");
        charge.setStockCode("FUND");
        charge.setEvent(event);
        charge.setTransactionDate(SOLD);
        charge.setResolution(ChargeResolution.NO_INSTRUMENT_PROFILE);
        charge.setQuantity(30.0);
        charge.setTurnover(7308.9);
        charge.setAmountByCode(amounts);
        charge.setTotalCharges(total);
        return charge;
    }
}
