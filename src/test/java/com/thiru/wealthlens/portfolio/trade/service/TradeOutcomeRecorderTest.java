package com.thiru.wealthlens.portfolio.trade.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeComputation;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeLine;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.charges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.context.BuyContext;
import com.thiru.wealthlens.portfolio.trade.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.util.money.TMoney;
import com.thiru.wealthlens.testsupport.MoneyAssert;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TradeOutcomeRecorderTest {

    private static final String EMAIL = "test@example.com";
    private static final LocalDate BUY_DATE = LocalDate.of(2024, 1, 10);
    private static final LocalDate SELL_DATE = LocalDate.of(2025, 6, 10);

    @Mock private TradeOutcomeService tradeOutcomeService;
    @Mock private UserChargeService userChargeService;
    @Mock private TransactionRepository transactionRepository;
    @Mock private SecurityMovementRepository securityMovementRepository;

    private TradeOutcomeRecorder recorder;

    @BeforeEach
    void setUp() {
        recorder = new TradeOutcomeRecorder(tradeOutcomeService, userChargeService, transactionRepository, securityMovementRepository);
    }

    @Test
    void record_whenSaleIsABuyback_carriesTheDisposalAction() {
        // Given
        AssetRequest sale = sell(1, 200, TradeSegment.DELIVERY);
        sale.setCorporateActionType(CorporateActionType.BUYBACK);
        AssetEntity lot = lot("buy-1", 2, 100, 0);

        // When
        recorder.record(UserMail.from(EMAIL), sale, "sell-1",
                List.of(new TradeOutcomeRecorder.MatchedLot(lot, 1, 2)), Optional.empty());

        // Then
        assertThat(captureSaved(1).getFirst().getDisposalCorporateAction())
                .isEqualTo(CorporateActionType.BUYBACK);
    }

    @Test
    void record_whenSaleConsumesAnEsopMovement_preservesItsAcquisitionMode() {
        // Given
        AssetEntity lot = lot("movement-1", 2, 100, 0);
        SecurityMovementEntity movement = new SecurityMovementEntity();
        movement.setId("movement-1");
        movement.setEmail(EMAIL);
        movement.setReasonCode(MovementReasonCode.ESOP_CREDIT);
        movement.setAllotmentOrTransferDate(BUY_DATE.minusDays(1));
        when(securityMovementRepository.findAllById(List.of("movement-1"))).thenReturn(List.of(movement));

        // When
        List<TradeOutcomeContext> rows = recorder.record(UserMail.from(EMAIL), sell(1, 200, TradeSegment.DELIVERY),
                "sell-1", List.of(new TradeOutcomeRecorder.MatchedLot(lot, 1, 2)), Optional.empty());

        // Then
        assertThat(rows).singleElement().satisfies(row -> {
            assertThat(row.getAcquisitionMode()).isEqualTo(AcquisitionMode.ESOP);
            assertThat(row.getBuyDate()).isEqualTo(BUY_DATE.minusDays(1));
        });
    }

    @Test
    void lotsOf_whenAnEarlierSaleTookPartOfAFundsLot_statesWhatWasAllottedAndSold() {
        // Given
        AssetEntity fund = lot("buy-1", 70, 100, 0);
        fund.setAssetType(AssetType.MUTUAL_FUND);
        AssetEntity share = lot("buy-2", 5, 100, 0);
        when(tradeOutcomeService.unitsSoldByLot(EMAIL, List.of("asset-buy-1"))).thenReturn(Map.of("asset-buy-1", 30.0));

        // When
        List<BuyContext> lots = recorder.lotsOf(UserMail.from(EMAIL), List.of(
                new TradeOutcomeRecorder.MatchedLot(fund, 20, 70), new TradeOutcomeRecorder.MatchedLot(share, 5, 5)));

        // Then
        assertThat(lots).containsExactly(
                new BuyContext(20, BUY_DATE, 100, Optional.of(AssetType.MUTUAL_FUND), 100, 30),
                new BuyContext(5, BUY_DATE, 100, Optional.of(AssetType.EQUITY), 5, 0));
    }

    private static AssetEntity lot(String txnId, double quantity, double price, double brokerCharges) {
        AssetEntity asset = new AssetEntity();
        asset.setId("asset-" + txnId);
        asset.setEmail(EMAIL);
        asset.setStockCode("INFY");
        asset.setStockName("Infosys");
        asset.setExchangeName("NSE");
        asset.setBrokerName(BrokerName.ZERODHA);
        asset.setAssetType(AssetType.EQUITY);
        asset.setSegment(TradeSegment.DELIVERY);
        asset.setPrice(price);
        asset.setQuantity(quantity);
        asset.setBrokerCharges(brokerCharges);
        asset.setTransactionDate(BUY_DATE);
        asset.getBuyTransactionIds().add(txnId);
        return asset;
    }

    private static AssetRequest sell(double quantity, double price, TradeSegment segment) {
        AssetRequest request = new AssetRequest();
        request.setEmail(EMAIL);
        request.setStockCode("INFY");
        request.setStockName("Infosys");
        request.setExchangeName("NSE");
        request.setBrokerName(BrokerName.ZERODHA);
        request.setAssetType(AssetType.EQUITY);
        request.setSegment(segment);
        request.setPrice(price);
        request.setQuantity(quantity);
        request.setTransactionDate(SELL_DATE);
        return request;
    }

    private static ChargeComputation computation(Map<String, Double> byCode) {
        List<ChargeLine> lines = byCode.entrySet().stream()
                .map(e -> {
                    ChargeLine line = new ChargeLine();
                    line.setCode(e.getKey());
                    line.setAmount(e.getValue());
                    return line;
                }).toList();
        double total = byCode.values().stream().mapToDouble(Double::doubleValue).sum();
        return new ChargeComputation("sched-1", "ZER-EQ", null, null, null, ChargeResolution.RESOLVED, lines, total);
    }

    private List<TradeOutcomeContext> captureSaved(int expected) {
        ArgumentCaptor<TradeOutcomeContext> captor = ArgumentCaptor.forClass(TradeOutcomeContext.class);
        verify(tradeOutcomeService, times(expected)).saveTradeOutcome(any(UserMail.class), captor.capture());
        return captor.getAllValues();
    }

    @Test
    @DisplayName("a V2 sell writes one itemised row per matched lot -- it wrote none at all before")
    void record_whenSellSpansTwoLots_writesARowForEach() {
        // Given
        List<TradeOutcomeRecorder.MatchedLot> lots = List.of(
                new TradeOutcomeRecorder.MatchedLot(lot("buy-1", 0.0, 100.0, 20.0), 2.0, 2.0),
                new TradeOutcomeRecorder.MatchedLot(lot("buy-2", 1.0, 150.0, 30.0), 2.0, 3.0));

        // When
        recorder.record(UserMail.from(EMAIL), sell(4.0, 200.0, TradeSegment.DELIVERY), "sell-1",
                lots, Optional.of(computation(Map.of("BROKERAGE", 20.0, "STT", 100.0))));

        // Then
        assertEquals(2, captureSaved(2).size());
    }

    @Test
    @DisplayName("the sell charge is pro-rated across lots by quantity, and so is its breakup")
    void record_whenSellSpansTwoLots_proRatesTheSellChargeByQuantity() {
        // Given -- a 4-unit sell taking 1 unit from one lot and 3 from another
        List<TradeOutcomeRecorder.MatchedLot> lots = List.of(
                new TradeOutcomeRecorder.MatchedLot(lot("buy-1", 0.0, 100.0, 20.0), 1.0, 1.0),
                new TradeOutcomeRecorder.MatchedLot(lot("buy-2", 0.0, 150.0, 30.0), 3.0, 3.0));
        Map<String, Double> byCode = new LinkedHashMap<>();
        byCode.put("BROKERAGE", 20.0);
        byCode.put("STT", 100.0);

        // When
        recorder.record(UserMail.from(EMAIL), sell(4.0, 200.0, TradeSegment.DELIVERY), "sell-1",
                lots, Optional.of(computation(byCode)));

        // Then
        List<TradeOutcomeContext> saved = captureSaved(2);
        MoneyAssert.assertMoney("quarter share", 30.0, saved.getFirst().getSellBrokerCharges());
        MoneyAssert.assertMoney("three-quarter share", 90.0, saved.get(1).getSellBrokerCharges());
        MoneyAssert.assertMoney("STT quarter", 25.0, saved.getFirst().getSellChargeBreakup().get("STT"));
        MoneyAssert.assertMoney("STT three quarters", 75.0, saved.get(1).getSellChargeBreakup().get("STT"));
    }

    @Test
    @DisplayName("the sell charge comes from the engine, not from the deprecated user-entered field")
    void record_whenTheRequestCarriesAManualCharge_theEngineFigureWins() {
        // Given
        AssetRequest request = sell(1.0, 200.0, TradeSegment.DELIVERY);
        request.setBrokerCharges(999.0);
        List<TradeOutcomeRecorder.MatchedLot> lots = List.of(
                new TradeOutcomeRecorder.MatchedLot(lot("buy-1", 0.0, 100.0, 20.0), 1.0, 1.0));

        // When
        recorder.record(UserMail.from(EMAIL), request, "sell-1", lots,
                Optional.of(computation(Map.of("BROKERAGE", 12.0))));

        // Then
        MoneyAssert.assertMoney(12.0, captureSaved(1).getFirst().getSellBrokerCharges());
    }

    @Test
    @DisplayName("the buy breakup comes from what the engine recorded against that buy transaction")
    void record_whenTheBuyWasPriced_carriesItsBreakupOntoTheRow() {
        // Given
        UserChargeEntity buyCharges = new UserChargeEntity();
        buyCharges.setAmountByCode(new LinkedHashMap<>(Map.of("BROKERAGE", 20.0, "GST", 3.6)));
        when(userChargeService.findForTransactions(EMAIL, List.of("buy-1"))).thenReturn(Map.of("buy-1", buyCharges));
        List<TradeOutcomeRecorder.MatchedLot> lots = List.of(
                new TradeOutcomeRecorder.MatchedLot(lot("buy-1", 0.0, 100.0, 23.6), 1.0, 1.0));

        // When
        recorder.record(UserMail.from(EMAIL), sell(1.0, 200.0, TradeSegment.DELIVERY), "sell-1",
                lots, Optional.of(computation(Map.of("BROKERAGE", 12.0))));

        // Then
        MoneyAssert.assertMoney(20.0, captureSaved(1).getFirst().getBuyChargeBreakup().get("BROKERAGE"));
    }

    @Test
    @DisplayName("a buy made before the engine was on has no charge row, and the sell still records")
    void record_whenTheBuyWasNeverPriced_stillWritesTheRow() {
        // Given -- ADR-32: those buys are never re-driven, so this is permanent, not transitional
        when(userChargeService.findForTransactions(EMAIL, List.of("buy-1"))).thenReturn(Map.of());
        List<TradeOutcomeRecorder.MatchedLot> lots = List.of(
                new TradeOutcomeRecorder.MatchedLot(lot("buy-1", 0.0, 100.0, 20.0), 1.0, 1.0));

        // When
        recorder.record(UserMail.from(EMAIL), sell(1.0, 200.0, TradeSegment.DELIVERY), "sell-1",
                lots, Optional.of(computation(Map.of("BROKERAGE", 12.0))));

        // Then
        TradeOutcomeContext row = captureSaved(1).getFirst();
        assertEquals(Map.of(), row.getBuyChargeBreakup());
        MoneyAssert.assertMoney("the lumped total still survives", 20.0, row.getBuyBrokerCharges());
    }

    @Test
    @DisplayName("intraday equity is recorded with its segment on the row")
    void record_whenIntraday_recordsTheSegment() {
        // Given
        List<TradeOutcomeRecorder.MatchedLot> lots = List.of(
                new TradeOutcomeRecorder.MatchedLot(lot("buy-1", 0.0, 100.0, 20.0), 1.0, 1.0));

        // When
        recorder.record(UserMail.from(EMAIL), sell(1.0, 200.0, TradeSegment.INTRADAY), "sell-1",
                lots, Optional.of(computation(Map.of("BROKERAGE", 12.0))));

        // Then
        TradeOutcomeContext row = captureSaved(1).getFirst();
        assertEquals(TradeSegment.INTRADAY, row.getSegment());
    }

    @Test
    @DisplayName("when the engine declined to price the sell, the row is still written with no charge")
    void record_whenTheEngineDeclined_writesTheRowWithNoSellCharge() {
        // Given
        List<TradeOutcomeRecorder.MatchedLot> lots = List.of(
                new TradeOutcomeRecorder.MatchedLot(lot("buy-1", 0.0, 100.0, 20.0), 1.0, 1.0));

        // When
        recorder.record(UserMail.from(EMAIL), sell(1.0, 200.0, TradeSegment.DELIVERY), "sell-1",
                lots, Optional.empty());

        // Then
        TradeOutcomeContext row = captureSaved(1).getFirst();
        MoneyAssert.assertNoCharge(row.getSellBrokerCharges());
        assertEquals(Map.of(), row.getSellChargeBreakup());
    }

    @Test
    @DisplayName("pro-rated amounts are canonical to paise, not raw division output (TL-8)")
    void record_whenProRatingAcrossThreeLots_writesCanonicalAmounts() {
        // Given -- a 3-way split of Rs.100, which does not divide evenly into paise
        List<TradeOutcomeRecorder.MatchedLot> lots = List.of(
                new TradeOutcomeRecorder.MatchedLot(lot("buy-1", 0.0, 100.0, 10.0), 1.0, 1.0),
                new TradeOutcomeRecorder.MatchedLot(lot("buy-2", 0.0, 100.0, 10.0), 1.0, 1.0),
                new TradeOutcomeRecorder.MatchedLot(lot("buy-3", 0.0, 100.0, 10.0), 1.0, 1.0));

        // When
        recorder.record(UserMail.from(EMAIL), sell(3.0, 200.0, TradeSegment.DELIVERY), "sell-1",
                lots, Optional.of(computation(Map.of("BROKERAGE", 100.0))));

        // Then -- every stored amount must equal its own two-decimal rounding
        for (TradeOutcomeContext row : captureSaved(3)) {
            MoneyAssert.assertCanonicalToPaise("sellBrokerCharges", row.getSellBrokerCharges());
            MoneyAssert.assertCanonicalToPaise("buyBrokerCharges", row.getBuyBrokerCharges());
            MoneyAssert.assertCanonicalToPaise("totalBuyValue", row.getTotalBuyValue());
            MoneyAssert.assertCanonicalToPaise("totalSellValue", row.getTotalSellValue());
            MoneyAssert.assertCanonicalToPaise("netProfit", row.getNetProfit());
            row.getSellChargeBreakup().forEach(MoneyAssert::assertCanonicalToPaise);
        }
    }

    @Test
    @DisplayName("the allocated sell charges sum to exactly what was charged (B-6)")
    void record_whenSplitThreeWays_theAllocatedChargesSumToTheWhole() {
        // Given -- Rs.100 across three equal lots does not divide into paise
        List<TradeOutcomeRecorder.MatchedLot> lots = List.of(
                new TradeOutcomeRecorder.MatchedLot(lot("buy-1", 0.0, 100.0, 0.0), 1.0, 1.0),
                new TradeOutcomeRecorder.MatchedLot(lot("buy-2", 0.0, 100.0, 0.0), 1.0, 1.0),
                new TradeOutcomeRecorder.MatchedLot(lot("buy-3", 0.0, 100.0, 0.0), 1.0, 1.0));

        // When
        recorder.record(UserMail.from(EMAIL), sell(3.0, 200.0, TradeSegment.DELIVERY), "sell-1",
                lots, Optional.of(computation(Map.of("BROKERAGE", 100.0))));

        // Then -- 33.33 + 33.33 + 33.33 would be 99.99, a paisa short of what the broker charged
        List<TradeOutcomeContext> rows = captureSaved(3);
        MoneyAssert.assertCanonical("allocated total", 100.0,
                TMoney.sum(rows.stream().map(TradeOutcomeContext::getSellBrokerCharges).toList()));
        MoneyAssert.assertCanonical("allocated BROKERAGE", 100.0,
                TMoney.sum(rows.stream().map(r -> r.getSellChargeBreakup().get("BROKERAGE")).toList()));
    }

    @Test
    @DisplayName("every charge code is allocated whole, not just the lumped total")
    void record_whenSplitAcrossLots_everyCodeSumsToItsOwnTotal() {
        // Given -- three codes, none dividing evenly by three
        List<TradeOutcomeRecorder.MatchedLot> lots = List.of(
                new TradeOutcomeRecorder.MatchedLot(lot("buy-1", 0.0, 100.0, 0.0), 1.0, 1.0),
                new TradeOutcomeRecorder.MatchedLot(lot("buy-2", 0.0, 100.0, 0.0), 1.0, 1.0),
                new TradeOutcomeRecorder.MatchedLot(lot("buy-3", 0.0, 100.0, 0.0), 1.0, 1.0));
        Map<String, Double> byCode = new LinkedHashMap<>();
        byCode.put("BROKERAGE", 20.00);
        byCode.put("STT", 100.00);
        byCode.put("GST", 3.61);

        // When
        recorder.record(UserMail.from(EMAIL), sell(3.0, 200.0, TradeSegment.DELIVERY), "sell-1",
                lots, Optional.of(computation(byCode)));

        // Then
        List<TradeOutcomeContext> rows = captureSaved(3);
        byCode.forEach((code, expected) -> MoneyAssert.assertCanonical(code, expected,
                TMoney.sum(rows.stream().map(r -> r.getSellChargeBreakup().get(code)).toList())));
        // and each row's lumped total is the sum of its own lines, not a separate calculation
        for (TradeOutcomeContext row : rows) {
            MoneyAssert.assertCanonical("row total equals its lines",
                    TMoney.sum(row.getSellChargeBreakup().values()), row.getSellBrokerCharges());
        }
    }

    @Test
    @DisplayName("an uneven split allocates in proportion, and still sums to the whole")
    void record_whenLotsAreUnequal_allocatesInProportion() {
        // Given -- 1 unit and 2 units of a 3-unit sell
        List<TradeOutcomeRecorder.MatchedLot> lots = List.of(
                new TradeOutcomeRecorder.MatchedLot(lot("buy-1", 0.0, 100.0, 0.0), 1.0, 1.0),
                new TradeOutcomeRecorder.MatchedLot(lot("buy-2", 0.0, 100.0, 0.0), 2.0, 2.0));

        // When
        recorder.record(UserMail.from(EMAIL), sell(3.0, 200.0, TradeSegment.DELIVERY), "sell-1",
                lots, Optional.of(computation(Map.of("BROKERAGE", 10.00))));

        // Then
        List<TradeOutcomeContext> rows = captureSaved(2);
        MoneyAssert.assertCanonical("one third", 3.33, rows.get(0).getSellBrokerCharges());
        MoneyAssert.assertCanonical("two thirds", 6.67, rows.get(1).getSellBrokerCharges());
        MoneyAssert.assertCanonical("sums to the whole", 10.00,
                TMoney.sum(rows.stream().map(TradeOutcomeContext::getSellBrokerCharges).toList()));
    }

    @Test
    @DisplayName("a lot's buy charge is allocated once across its lifetime, not re-charged per sell (B-7)")
    void record_whenALotIsSoldInPieces_theBuyChargeSumsToWhatWasPaid() {
        // Given -- one lot of 3 units carrying Rs.10 of buy charge, sold one unit at a time.
        // MatchedLot.originalQuantity is the quantity remaining BEFORE each sell, and nothing
        // decrements the lot's stored charge, so each sell divides the FULL Rs.10 again.
        AssetEntity asset = lot("buy-1", 3.0, 100.0, 10.0);
        double allocated = 0;

        // When -- three successive single-unit sells against the same lot
        double[] remainingBefore = {3.0, 2.0, 1.0};
        for (double before : remainingBefore) {
            recorder.record(UserMail.from(EMAIL), sell(1.0, 200.0, TradeSegment.DELIVERY), "sell-" + before,
                    List.of(new TradeOutcomeRecorder.MatchedLot(asset, 1.0, before)),
                    Optional.of(computation(Map.of("BROKERAGE", 3.0))));
            asset.setQuantity(before - 1.0);
        }

        // Then -- the lot cost Rs.10 to buy, so Rs.10 is all that may ever be deducted
        for (TradeOutcomeContext row : captureSaved(3)) {
            allocated = TMoney.add(allocated, row.getBuyBrokerCharges());
        }
        MoneyAssert.assertCanonical("lifetime buy charge allocated", 10.00, allocated);
    }

    @Test
    void record_whenTheLotIsADemergerAllotment_recordsItsAcquisition() {
        // Given -- a lot created by a demerger carries it on its own record (W-088f)
        AssetEntity demerged = lot("buy-1", 0.0, 100.0, 0.0);
        demerged.setCorporateActionType(CorporateActionType.DEMERGER);
        List<TradeOutcomeRecorder.MatchedLot> lots = List.of(
                new TradeOutcomeRecorder.MatchedLot(demerged, 1.0, 1.0),
                new TradeOutcomeRecorder.MatchedLot(lot("buy-2", 1.0, 150.0, 0.0), 1.0, 2.0));

        // When
        recorder.record(UserMail.from(EMAIL), sell(2.0, 200.0, TradeSegment.DELIVERY), "sell-1", lots,
                Optional.empty());

        // Then -- the demerged lot and the purchased one, each its own
        List<TradeOutcomeContext> rows = captureSaved(2);
        assertEquals(AcquisitionMode.CORPORATE_ACTION, rows.get(0).getAcquisitionMode());
        assertEquals(CorporateActionType.DEMERGER, rows.get(0).getAcquisitionCorporateAction());
        assertEquals(AcquisitionMode.PURCHASE, rows.get(1).getAcquisitionMode());
        assertNull(rows.get(1).getAcquisitionCorporateAction());
    }

    @Test
    void record_whenOneLot_writesEveryFieldOfTheRow() {
        // Given -- 3 of a 4-unit lot (bought @ 95, now @ 100 after an adjustment; broker 10, misc 2, buy breakup
        // BROKERAGE 8 / STT 2), sold @ 200 with misc 1 and an engine breakup of BROKERAGE 20 / STT 6
        AssetEntity asset = lot("buy-1", 1.0, 100.0, 10.0);
        asset.setStockName("Lot Co");
        asset.setExchangeName("BSE");
        asset.setBrokerName(BrokerName.UPSTOX);
        asset.setMiscCharges(2.0);
        TransactionEntity bought = new TransactionEntity();
        bought.setPrice(95.0);
        bought.setId("buy-1");
        when(transactionRepository.findAllById(List.of("buy-1"))).thenReturn(List.of(bought));
        UserChargeEntity buyCharges = new UserChargeEntity();
        buyCharges.setAmountByCode(new LinkedHashMap<>(Map.of("BROKERAGE", 8.0, "STT", 2.0)));
        when(userChargeService.findForTransactions(EMAIL, List.of("buy-1"))).thenReturn(Map.of("buy-1", buyCharges));
        AssetRequest sell = sell(3.0, 200.0, TradeSegment.DELIVERY);
        sell.setStockName("Sell Co");
        sell.setAccountHolder("main");
        sell.setMiscCharges(1.0);

        // When
        recorder.record(UserMail.from(EMAIL), sell, "sell-1",
                List.of(new TradeOutcomeRecorder.MatchedLot(asset, 3.0, 4.0)),
                Optional.of(computation(new LinkedHashMap<>(Map.of("BROKERAGE", 20.0, "STT", 6.0)))));

        // Then
        TradeOutcomeContext row = captureSaved(1).getFirst();
        assertRowIdentity(row);
        assertRowFigures(row);
    }

    /** The fields the row takes from the sell, the lot and the classification. */
    private static void assertRowIdentity(TradeOutcomeContext row) {
        assertEquals(EMAIL, row.getEmail());
        assertEquals("INFY", row.getStockCode());
        assertEquals("Sell Co", row.getStockName());
        assertEquals("NSE", row.getExchangeName());
        assertEquals(BrokerName.ZERODHA, row.getBrokerName());
        assertEquals(AssetType.EQUITY, row.getAssetType());
        assertEquals(TradeSegment.DELIVERY, row.getSegment());
        assertEquals(BUY_DATE, row.getBuyDate());
        assertEquals(SELL_DATE, row.getSellDate());
        // 2024-01-10 -> 2025-01-10 is 366 days (leap year); then 21+28+31+30+31+10 = 151
        assertEquals(517L, row.getHoldingPeriodDays());
        assertEquals("2025-2026", row.getFinancialYear());
        assertEquals("sell-1", row.getSourceSellTransactionId());
        assertEquals("asset-buy-1", row.getSourceBuyLotId());
        assertEquals(Boolean.FALSE, row.getCorporateActionDerived());
        assertEquals(List.of(), row.getAppliedCorporateActions());
        assertEquals(AcquisitionMode.PURCHASE, row.getAcquisitionMode());
        assertNull(row.getAcquisitionCorporateAction());
    }

    private static void assertRowFigures(TradeOutcomeContext row) {
        MoneyAssert.assertMoney(95.0, row.getOriginalBuyPrice());
        MoneyAssert.assertMoney(100.0, row.getCorporateActionAdjustedBuyPrice());
        assertThat(row.getBuyQuantity()).isCloseTo(3.0, within(0.0));
        assertThat(row.getSellQuantity()).isCloseTo(3.0, within(0.0));
        MoneyAssert.assertMoney(7.5, row.getBuyBrokerCharges());     // LotChargeAllocator: 10 × 3 ÷ 4
        MoneyAssert.assertMoney(1.5, row.getBuyMiscCharges());       // 2 × 3 ÷ 4
        // The buy breakup's share, 3 of 4: BROKERAGE 8 × 0.75 = 6, STT 2 × 0.75 = 1.5
        MoneyAssert.assertBreakdown(Map.of("BROKERAGE", 6.0, "STT", 1.5), row.getBuyChargeBreakup());
        MoneyAssert.assertMoney(200.0, row.getSellPrice());
        // One lot takes the whole sell breakup: 20 + 6 = 26
        MoneyAssert.assertBreakdown(Map.of("BROKERAGE", 20.0, "STT", 6.0), row.getSellChargeBreakup());
        MoneyAssert.assertMoney(26.0, row.getSellBrokerCharges());
        MoneyAssert.assertMoney(1.0, row.getSellMiscCharges());      // 1 × the whole sell
        MoneyAssert.assertMoney(309.0, row.getTotalBuyValue());      // 100 × 3 + 7.5 + 1.5
        MoneyAssert.assertMoney(573.0, row.getTotalSellValue());     // 200 × 3 − 26 − 1
        MoneyAssert.assertMoney(264.0, row.getNetProfit());
        assertThat(row.getProfitPercentage()).isCloseTo(264.0 / 309.0 * 100, within(1e-9));
    }

    @Test
    void record_whenTheLotAndTheSaleWereTradedApart_recordsEachSidesVenue() {
        // Given -- the lot bought on BSE for delivery, the sale recorded on NSE intraday: each side its own (D-295)
        AssetEntity asset = lot("buy-1", 1.0, 100.0, 10.0);
        asset.setExchangeName("BSE");
        AssetRequest sell = sell(1.0, 200.0, TradeSegment.INTRADAY);

        // When
        recorder.record(UserMail.from(EMAIL), sell, "sell-1",
                List.of(new TradeOutcomeRecorder.MatchedLot(asset, 1.0, 1.0)), Optional.empty());

        // Then
        TradeOutcomeContext row = captureSaved(1).getFirst();
        assertEquals("BSE", row.getBuyExchangeName());
        assertEquals(TradeSegment.DELIVERY, row.getBuySegment());
        assertEquals("NSE", row.getSellExchangeName());
        assertEquals(TradeSegment.INTRADAY, row.getSellSegment());
    }

    @Test
    void record_whenTheLotRecordsAMaturity_carriesItOntoTheRow() {
        // Given -- a sovereign gold bond's lot, maturing on 1-6-2026 as its buy recorded (W-437b, D-1086)
        AssetEntity asset = lot("buy-1", 1.0, 100.0, 10.0);
        asset.setMaturityDate(LocalDate.of(2026, 6, 1));
        AssetRequest sell = sell(1.0, 200.0, TradeSegment.DELIVERY);

        // When
        recorder.record(UserMail.from(EMAIL), sell, "sell-1",
                List.of(new TradeOutcomeRecorder.MatchedLot(asset, 1.0, 1.0)), Optional.empty());

        // Then
        assertEquals(LocalDate.of(2026, 6, 1), captureSaved(1).getFirst().getMaturityDate());
    }

    private List<TradeOutcomeContext> sold(double entered, Optional<ChargeComputation> computation,
            TradeOutcomeRecorder.MatchedLot... lots) {
        double quantity = Arrays.stream(lots).mapToDouble(TradeOutcomeRecorder.MatchedLot::quantity).sum();
        AssetRequest sale = sell(quantity, 5100.0, TradeSegment.DELIVERY);
        sale.setBrokerCharges(entered);
        recorder.record(UserMail.from(EMAIL), sale, "sell-1", List.of(lots), computation);
        return captureSaved(lots.length);
    }

    private static TradeOutcomeRecorder.MatchedLot held(String id, double quantity) {
        return new TradeOutcomeRecorder.MatchedLot(lot(id, 0.0, 5000.0, 0.0), quantity, quantity);
    }

    @Test
    void record_whenNoCardPricesTheSale_keepsTheEnteredChargeOutsideTheBreakdown() {
        // When
        TradeOutcomeContext row = sold(30.0, Optional.of(ChargeComputation.empty(ChargeResolution.NO_SCHEDULE)),
                held("buy-1", 10.0)).getFirst();

        // Then — 51,000 − 30 − 50,000 = 970
        MoneyAssert.assertMoney(30.0, row.getSellBrokerCharges());
        assertEquals(Map.of(), row.getSellChargeBreakup());
        MoneyAssert.assertMoney(970.0, row.getNetProfit());
    }

    @Test
    void record_whenTheEngineDeclines_splitsTheEnteredChargeByQuantity() {
        // When
        List<TradeOutcomeContext> rows = sold(30.0, Optional.empty(), held("buy-1", 6.0), held("buy-2", 4.0));

        // Then
        MoneyAssert.assertMoney(18.0, rows.get(0).getSellBrokerCharges());
        MoneyAssert.assertMoney(12.0, rows.get(1).getSellBrokerCharges());
    }

    @Test
    void record_whenTheEnteredChargeDoesNotDivideEvenly_thePartsSumToIt() {
        // When
        List<TradeOutcomeContext> rows = sold(100.0, Optional.of(ChargeComputation.empty(ChargeResolution.NO_MATCHING_RULES)),
                held("buy-1", 1.0), held("buy-2", 1.0), held("buy-3", 1.0));

        // Then — running totals 33.33, 66.67, 100.00 (allocate's method), so each part is the difference
        MoneyAssert.assertMoney(33.33, rows.get(0).getSellBrokerCharges());
        MoneyAssert.assertMoney(33.34, rows.get(1).getSellBrokerCharges());
        MoneyAssert.assertMoney(33.33, rows.get(2).getSellBrokerCharges());
    }

    @Test
    void record_whenTheMiscChargeDoesNotDivideEvenly_thePartsSumToIt() {
        // Given — ₹100 of misc charges on a sale taking three lots of 1 (W-472)
        AssetRequest sale = sell(3.0, 5100.0, TradeSegment.DELIVERY);
        sale.setMiscCharges(100.0);

        // When
        recorder.record(UserMail.from(EMAIL), sale, "sell-1",
                List.of(held("buy-1", 1.0), held("buy-2", 1.0), held("buy-3", 1.0)), Optional.empty());

        // Then — running totals 33.33, 66.67, 100.00 (allocate's method), so each part is the difference
        List<TradeOutcomeContext> rows = captureSaved(3);
        MoneyAssert.assertMoney(33.33, rows.get(0).getSellMiscCharges());
        MoneyAssert.assertMoney(33.34, rows.get(1).getSellMiscCharges());
        MoneyAssert.assertMoney(33.33, rows.get(2).getSellMiscCharges());
    }

    @Test
    void record_whenTheEngineHasAFigure_ignoresTheEnteredCharge() {
        // When
        TradeOutcomeContext row = sold(30.0, Optional.of(computation(Map.of("BROKERAGE", 45.5))), held("buy-1", 10.0))
                .getFirst();

        // Then
        MoneyAssert.assertMoney(45.5, row.getSellBrokerCharges());
        assertEquals(Set.of("BROKERAGE"), row.getSellChargeBreakup().keySet());
    }

    @Test
    void record_whenNoCardAndNothingEntered_recordsNil() {
        // When
        TradeOutcomeContext row = sold(0.0, Optional.of(ChargeComputation.empty(ChargeResolution.NO_SCHEDULE)),
                held("buy-1", 10.0)).getFirst();

        // Then
        MoneyAssert.assertMoney(0.0, row.getSellBrokerCharges());
    }

    @Test
    void record_whenTheSaleMatchedNoQuantity_recordsNothing() {
        // Given -- no lot matched (W-282)
        // When
        List<TradeOutcomeContext> rows = recorder.record(UserMail.from(EMAIL), sell(1.0, 200.0, TradeSegment.DELIVERY),
                "sell-1", List.of(), Optional.empty());

        // Then -- no row returned or saved
        assertEquals(List.of(), rows);
        verify(tradeOutcomeService, times(0)).saveTradeOutcome(any(UserMail.class), any());
    }

    @Test
    void record_whenTheBuyChargeRowHasNoBreakdown_writesAnEmptyOne() {
        // Given -- a stored buy charge row whose amount_by_code is absent (W-282)
        UserChargeEntity buyCharges = new UserChargeEntity();
        buyCharges.setAmountByCode(null);
        when(userChargeService.findForTransactions(EMAIL, List.of("buy-1"))).thenReturn(Map.of("buy-1", buyCharges));
        List<TradeOutcomeRecorder.MatchedLot> lots = List.of(
                new TradeOutcomeRecorder.MatchedLot(lot("buy-1", 0.0, 100.0, 20.0), 1.0, 1.0));

        // When
        recorder.record(UserMail.from(EMAIL), sell(1.0, 200.0, TradeSegment.DELIVERY), "sell-1", lots, Optional.empty());

        // Then
        assertEquals(Map.of(), captureSaved(1).getFirst().getBuyChargeBreakup());
    }

    @Test
    void record_whenAStoredBuyChargeHasNoAmount_readsItAsNil() {
        // Given -- a stored buy breakdown with BROKERAGE 20.00 and an STT entry with no amount (W-282)
        Map<String, Double> stored = new LinkedHashMap<>();
        stored.put("BROKERAGE", 20.0);
        stored.put("STT", null);
        UserChargeEntity buyCharges = new UserChargeEntity();
        buyCharges.setAmountByCode(stored);
        when(userChargeService.findForTransactions(EMAIL, List.of("buy-1"))).thenReturn(Map.of("buy-1", buyCharges));
        List<TradeOutcomeRecorder.MatchedLot> lots = List.of(
                new TradeOutcomeRecorder.MatchedLot(lot("buy-1", 0.0, 100.0, 20.0), 1.0, 1.0));

        // When -- the whole lot sold, so its share is 1
        recorder.record(UserMail.from(EMAIL), sell(1.0, 200.0, TradeSegment.DELIVERY), "sell-1", lots, Optional.empty());

        // Then -- BROKERAGE 20.00 × 1, STT 0.00
        Map<String, Double> row = captureSaved(1).getFirst().getBuyChargeBreakup();
        MoneyAssert.assertMoney(20.0, row.get("BROKERAGE"));
        MoneyAssert.assertMoney(0.0, row.get("STT"));
    }

    @Test
    void record_whenTheLotWasFree_recordsAProfitPercentageOfNil() {
        // Given -- a bonus lot: price 0, no charges, so nothing was paid (W-282)
        List<TradeOutcomeRecorder.MatchedLot> lots = List.of(
                new TradeOutcomeRecorder.MatchedLot(lot("bonus-1", 0.0, 0.0, 0.0), 2.0, 2.0));

        // When -- 2 sold at ₹50, no sell charge
        recorder.record(UserMail.from(EMAIL), sell(2.0, 50.0, TradeSegment.DELIVERY), "sell-1", lots, Optional.empty());

        // Then -- buy value 0, net profit 2 × 50 = ₹100, and no percentage of nothing
        TradeOutcomeContext row = captureSaved(1).getFirst();
        MoneyAssert.assertMoney(100.0, row.getNetProfit());
        assertThat(row.getProfitPercentage()).isEqualTo(0.0);
    }

    @Test
    void record_whenEarlierSalesTookPartOfACode_takesItsShareOfWhatIsLeft() {
        // Given -- a 3-share lot whose buy paid STT 3.00; the first single-share sale took 1.00, 2 shares are left
        UserChargeEntity buyCharges = new UserChargeEntity();
        buyCharges.setAmountByCode(new LinkedHashMap<>(Map.of("STT", 3.0)));
        when(userChargeService.findForTransactions(EMAIL, List.of("buy-1"))).thenReturn(Map.of("buy-1", buyCharges));
        when(tradeOutcomeService.buyChargesTakenByLot(EMAIL, List.of("asset-buy-1")))
                .thenReturn(Map.of("asset-buy-1", Map.of("STT", 1.0)));

        // When -- the second single-share sale
        recorder.record(UserMail.from(EMAIL), sell(1.0, 200.0, TradeSegment.DELIVERY), "sell-2",
                List.of(new TradeOutcomeRecorder.MatchedLot(lot("buy-1", 2.0, 100.0, 3.0), 1.0, 2.0)), Optional.empty());

        // Then -- (3.00 - 1.00) x 1/2 = 1.00, not 3.00 x 1/2 = 1.50
        MoneyAssert.assertMoney(1.0, captureSaved(1).getFirst().getBuyChargeBreakup().get("STT"));
    }

    @Test
    void record_whenALotHasNoOriginalQuantity_takesNoShareOfItsBuyCharges() {
        // Given -- two lots matched; the second's original quantity is 0, so it has no share of its buy charges
        UserChargeEntity buyCharges = new UserChargeEntity();
        buyCharges.setAmountByCode(new LinkedHashMap<>(Map.of("BROKERAGE", 20.0)));
        when(userChargeService.findForTransactions(EMAIL, List.of("buy-1", "buy-2")))
                .thenReturn(Map.of("buy-1", buyCharges, "buy-2", buyCharges));
        List<TradeOutcomeRecorder.MatchedLot> lots = List.of(
                new TradeOutcomeRecorder.MatchedLot(lot("buy-1", 0.0, 100.0, 0.0), 1.0, 1.0),
                new TradeOutcomeRecorder.MatchedLot(lot("buy-2", 0.0, 100.0, 0.0), 0.0, 0.0));

        // When
        recorder.record(UserMail.from(EMAIL), sell(1.0, 200.0, TradeSegment.DELIVERY), "sell-1", lots, Optional.empty());

        // Then -- the first lot carries BROKERAGE 20.00 × 1, the second 20.00 × 0
        List<TradeOutcomeContext> rows = captureSaved(2);
        MoneyAssert.assertMoney(20.0, rows.get(0).getBuyChargeBreakup().get("BROKERAGE"));
        MoneyAssert.assertMoney(0.0, rows.get(1).getBuyChargeBreakup().get("BROKERAGE"));
    }

    @Test
    void record_whenTheOnlyLotMatchedNothing_recordsNothing() {
        // Given -- a lot was matched, but for a quantity of 0, so the sale's total is 0 (W-287)
        List<TradeOutcomeRecorder.MatchedLot> lots = List.of(
                new TradeOutcomeRecorder.MatchedLot(lot("buy-1", 0.0, 100.0, 0.0), 0.0, 10.0));

        // When
        List<TradeOutcomeContext> rows = recorder.record(UserMail.from(EMAIL), sell(1.0, 200.0, TradeSegment.DELIVERY),
                "sell-1", lots, Optional.empty());

        // Then -- the same as matching no lot: no row returned or saved
        assertEquals(List.of(), rows);
        verify(tradeOutcomeService, times(0)).saveTradeOutcome(any(UserMail.class), any());
    }

    @Test
    void record_whenTwoLotsMatched_returnsTheRowsItSaved() {
        // Given -- two lots of 1 each (W-287)
        List<TradeOutcomeRecorder.MatchedLot> lots = List.of(
                new TradeOutcomeRecorder.MatchedLot(lot("buy-1", 0.0, 100.0, 0.0), 1.0, 1.0),
                new TradeOutcomeRecorder.MatchedLot(lot("buy-2", 0.0, 100.0, 0.0), 1.0, 1.0));

        // When
        List<TradeOutcomeContext> rows = recorder.record(UserMail.from(EMAIL), sell(2.0, 200.0, TradeSegment.DELIVERY),
                "sell-1", lots, Optional.empty());

        // Then -- the P&L folds what is returned, so it must be the saved rows themselves, in lot order
        List<TradeOutcomeContext> saved = captureSaved(2);
        assertEquals(2, rows.size());
        assertSame(saved.get(0), rows.get(0));
        assertSame(saved.get(1), rows.get(1));
        assertEquals("asset-buy-1", rows.get(0).getSourceBuyLotId());
        assertEquals("asset-buy-2", rows.get(1).getSourceBuyLotId());
    }

    @Test
    void record_whenAnAllottedLotWasSplit_recordsTheIssuePriceAsTheOriginal() {
        // Given -- allotted at ₹100, then a 2:1 split halved the lot's own price to ₹50
        AssetEntity lot = lot("movement-1", 0.0, 50.0, 0.0);
        SecurityMovementEntity allotment = new SecurityMovementEntity();
        allotment.setId("movement-1");
        allotment.setEmail(EMAIL);
        allotment.setReasonCode(MovementReasonCode.IPO_CREDIT);
        allotment.setUnitCost(100.0);
        when(securityMovementRepository.findAllById(List.of("movement-1"))).thenReturn(List.of(allotment));

        // When
        recorder.record(UserMail.from(EMAIL), sell(1.0, 200.0, TradeSegment.DELIVERY), "sell-1",
                List.of(new TradeOutcomeRecorder.MatchedLot(lot, 1.0, 1.0)), Optional.empty());

        // Then
        TradeOutcomeContext row = captureSaved(1).getFirst();
        MoneyAssert.assertMoney(100.0, row.getOriginalBuyPrice());
        MoneyAssert.assertMoney(50.0, row.getCorporateActionAdjustedBuyPrice());
    }

    @Test
    void record_whenTheLotHasNoSourceBuy_recordsItsOwnPriceAsTheOriginal() {
        // Given -- a lot at ₹120 that names no buy transaction (W-287)
        AssetEntity orphan = lot("buy-1", 0.0, 120.0, 0.0);
        orphan.getBuyTransactionIds().clear();
        List<TradeOutcomeRecorder.MatchedLot> lots = List.of(new TradeOutcomeRecorder.MatchedLot(orphan, 1.0, 1.0));

        // When
        recorder.record(UserMail.from(EMAIL), sell(1.0, 200.0, TradeSegment.DELIVERY), "sell-1", lots, Optional.empty());

        // Then -- nothing to look the paid price up from, so the lot's own ₹120 stands as the original
        MoneyAssert.assertMoney(120.0, captureSaved(1).getFirst().getOriginalBuyPrice());
    }

    @Test
    void splitBuyChargesForDemerger_whenBuyWasPriced_splitsBreakupBrokerAndMiscToThePaisa() {
        // Given — 100 X at ₹1,000, BROKERAGE ₹100 + STT ₹100 = ₹200, misc ₹10; demerger 86.49:13.51 (W-474)
        AssetEntity parent = lot("buy-1", 100.0, 1000.0, 200.0);
        parent.setMiscCharges(10.0);
        AssetEntity child = new AssetEntity();
        child.setEmail(EMAIL);
        child.setTransactionDate(parent.getTransactionDate());
        child.setPrice(1351.0);
        child.setQuantity(10.0);

        UserChargeEntity buyCharges = new UserChargeEntity();
        buyCharges.setAmountByCode(Map.of("BROKERAGE", 100.0, "STT", 100.0));
        when(userChargeService.findForTransactions(EMAIL, List.of("buy-1"))).thenReturn(Map.of("buy-1", buyCharges));
        when(tradeOutcomeService.buyChargesTakenByLot(EMAIL, List.of("asset-buy-1"))).thenReturn(Map.of());

        // When
        recorder.splitBuyChargesForDemerger(parent, child, 13.51);

        // Then — child gets 13.51% per code, parent reduced by child; sums equal original to the paisa
        MoneyAssert.assertMoney(13.51, child.getBuyChargeBreakup().get("BROKERAGE"));
        MoneyAssert.assertMoney(13.51, child.getBuyChargeBreakup().get("STT"));
        MoneyAssert.assertMoney(27.02, child.getBrokerCharges());
        MoneyAssert.assertMoney(1.35, child.getMiscCharges());

        MoneyAssert.assertMoney(86.49, parent.getBuyChargeBreakup().get("BROKERAGE"));
        MoneyAssert.assertMoney(86.49, parent.getBuyChargeBreakup().get("STT"));
        MoneyAssert.assertMoney(172.98, parent.getBrokerCharges());
        MoneyAssert.assertMoney(8.65, parent.getMiscCharges());

        // And recording a sale of the child uses its stored breakdown (no buyTransactionIds)
        List<TradeOutcomeContext> rows = recorder.record(UserMail.from(EMAIL), sell(10.0, 1500.0, TradeSegment.DELIVERY),
                "sell-child", List.of(new TradeOutcomeRecorder.MatchedLot(child, 10.0, 10.0)), Optional.empty());
        MoneyAssert.assertMoney(13.51, rows.getFirst().getBuyChargeBreakup().get("BROKERAGE"));
        MoneyAssert.assertMoney(13.51, rows.getFirst().getBuyChargeBreakup().get("STT"));
        MoneyAssert.assertMoney(27.02, rows.getFirst().getBuyBrokerCharges());
        MoneyAssert.assertMoney(1.35, rows.getFirst().getBuyMiscCharges());
    }

    @Test
    void splitBuyChargesForDemerger_whenParentWasNeverStored_splitsTheWholeBreakupWithoutLookingUpSales() {
        // Given — a lot with no id has no sale to have taken charges from; BROKERAGE ₹100 + STT ₹100, demerger 13.51%
        AssetEntity parent = lot("buy-1", 100.0, 1000.0, 200.0);
        parent.setId(null);
        AssetEntity child = new AssetEntity();
        child.setEmail(EMAIL);

        UserChargeEntity buyCharges = new UserChargeEntity();
        buyCharges.setAmountByCode(Map.of("BROKERAGE", 100.0, "STT", 100.0));
        when(userChargeService.findForTransactions(EMAIL, List.of("buy-1"))).thenReturn(Map.of("buy-1", buyCharges));

        // When
        recorder.splitBuyChargesForDemerger(parent, child, 13.51);

        // Then — 13.51% of ₹100 = ₹13.51 per code to the child (₹27.02), ₹86.49 per code and ₹172.98 stay with the parent
        verify(tradeOutcomeService, never()).buyChargesTakenByLot(any(), any());
        MoneyAssert.assertMoney(13.51, child.getBuyChargeBreakup().get("BROKERAGE"));
        MoneyAssert.assertMoney(13.51, child.getBuyChargeBreakup().get("STT"));
        MoneyAssert.assertMoney(27.02, child.getBrokerCharges());
        MoneyAssert.assertMoney(86.49, parent.getBuyChargeBreakup().get("BROKERAGE"));
        MoneyAssert.assertMoney(86.49, parent.getBuyChargeBreakup().get("STT"));
        MoneyAssert.assertMoney(172.98, parent.getBrokerCharges());
    }

    @Test
    void splitBuyChargesForDemerger_whenParentWasPartiallySoldBeforeDemerger_splitsOnlyRemainingCharges() {
        // Given — 20 of 100 sold before demerger (allocated ₹40 = BROKERAGE ₹20 + STT ₹20; ₹80 remaining per code) (W-474)
        AssetEntity parent = lot("buy-1", 80.0, 1000.0, 200.0);
        parent.setAllocatedBuyCharges(40.0);
        parent.setMiscCharges(10.0);
        parent.setAllocatedBuyMiscCharges(2.0);
        AssetEntity child = new AssetEntity();
        child.setEmail(EMAIL);

        UserChargeEntity buyCharges = new UserChargeEntity();
        buyCharges.setAmountByCode(Map.of("BROKERAGE", 100.0, "STT", 100.0));
        when(userChargeService.findForTransactions(EMAIL, List.of("buy-1"))).thenReturn(Map.of("buy-1", buyCharges));
        when(tradeOutcomeService.buyChargesTakenByLot(EMAIL, List.of("asset-buy-1")))
                .thenReturn(Map.of("asset-buy-1", Map.of("BROKERAGE", 20.0, "STT", 20.0)));

        // When — 13.51% of remaining 80 = 10.81 per code (21.62 total); 13.51% of remaining 8 misc = 1.08
        recorder.splitBuyChargesForDemerger(parent, child, 13.51);

        // Then
        MoneyAssert.assertMoney(10.81, child.getBuyChargeBreakup().get("BROKERAGE"));
        MoneyAssert.assertMoney(10.81, child.getBuyChargeBreakup().get("STT"));
        MoneyAssert.assertMoney(21.62, child.getBrokerCharges());
        MoneyAssert.assertMoney(1.08, child.getMiscCharges());

        // Parent's stored breakup reduced by child (89.19 - 20 taken = 69.19 remaining; 69.19 + 10.81 = 80.00)
        MoneyAssert.assertMoney(89.19, parent.getBuyChargeBreakup().get("BROKERAGE"));
        MoneyAssert.assertMoney(178.38, parent.getBrokerCharges());
        MoneyAssert.assertMoney(8.92, parent.getMiscCharges());
    }

    @Test
    void splitBuyChargesForDemerger_whenBuyHadNoBreakup_splitsRemainingBrokerAndMiscCharges() {
        // Given — unpriced buy (no user_charges row), broker ₹200, misc ₹10, demerger 86.49:13.51 (W-474)
        AssetEntity parent = lot("buy-1", 100.0, 1000.0, 200.0);
        parent.setMiscCharges(10.0);
        AssetEntity child = new AssetEntity();
        child.setEmail(EMAIL);
        when(userChargeService.findForTransactions(EMAIL, List.of("buy-1"))).thenReturn(Map.of());

        // When
        recorder.splitBuyChargesForDemerger(parent, child, 13.51);

        // Then
        MoneyAssert.assertMoney(27.02, child.getBrokerCharges());
        MoneyAssert.assertMoney(172.98, parent.getBrokerCharges());
        MoneyAssert.assertMoney(1.35, child.getMiscCharges());
        MoneyAssert.assertMoney(8.65, parent.getMiscCharges());
    }

    @Test
    void record_whenEsopMovementLacksAllotmentDate_isRefused() {
        // Given
        AssetEntity esopLot = lot("mov-esop-no-date", 0.0, 100.0, 0.0);
        SecurityMovementEntity movement = new SecurityMovementEntity();
        movement.setId("mov-esop-no-date");
        movement.setEmail(EMAIL);
        movement.setReasonCode(MovementReasonCode.ESOP_CREDIT);
        movement.setVoided(false);
        when(securityMovementRepository.findAllById(List.of("mov-esop-no-date"))).thenReturn(List.of(movement));

        // When / Then
        assertThrows(BadRequestException.class, () -> recorder.record(
                UserMail.from(EMAIL), sell(1.0, 200.0, TradeSegment.DELIVERY), "sell-esop",
                List.of(new TradeOutcomeRecorder.MatchedLot(esopLot, 1.0, 1.0)), Optional.empty()));
    }

    @Test
    void record_whenMovementIsVoidedOtherUserOrGift_mapsGiftAndKeepsPurchaseForOthers() {
        // Given
        AssetEntity voidedLot = lot("mov-void", 0.0, 100.0, 0.0);
        SecurityMovementEntity voided = new SecurityMovementEntity();
        voided.setId("mov-void");
        voided.setEmail(EMAIL);
        voided.setReasonCode(MovementReasonCode.IPO_CREDIT);
        voided.setVoided(true);

        AssetEntity otherUserLot = lot("mov-other", 0.0, 100.0, 0.0);
        SecurityMovementEntity otherUser = new SecurityMovementEntity();
        otherUser.setId("mov-other");
        otherUser.setEmail("other@example.com");
        otherUser.setReasonCode(MovementReasonCode.IPO_CREDIT);
        otherUser.setVoided(false);

        AssetEntity giftLot = lot("mov-gift", 0.0, 100.0, 0.0);
        SecurityMovementEntity gift = new SecurityMovementEntity();
        gift.setId("mov-gift");
        gift.setEmail(EMAIL);
        gift.setReasonCode(MovementReasonCode.GIFT);
        gift.setPreviousOwnerAcquisitionDate(LocalDate.of(2020, 1, 1));
        gift.setVoided(false);
        when(securityMovementRepository.findAllById(List.of("mov-void", "mov-other", "mov-gift")))
                .thenReturn(List.of(gift, otherUser, voided));

        // When
        recorder.record(UserMail.from(EMAIL), sell(3.0, 200.0, TradeSegment.DELIVERY), "sell-mixed",
                List.of(new TradeOutcomeRecorder.MatchedLot(voidedLot, 1.0, 1.0),
                        new TradeOutcomeRecorder.MatchedLot(otherUserLot, 1.0, 1.0),
                        new TradeOutcomeRecorder.MatchedLot(giftLot, 1.0, 1.0)),
                Optional.empty());

        // Then — voided and another user's movements stay purchase; the gift carries GIFT and the prior owner's date
        List<TradeOutcomeContext> rows = captureSaved(3);
        assertEquals(AcquisitionMode.PURCHASE, rows.get(0).getAcquisitionMode());
        assertEquals(AcquisitionMode.PURCHASE, rows.get(1).getAcquisitionMode());
        assertEquals(AcquisitionMode.GIFT, rows.get(2).getAcquisitionMode());
        assertEquals(LocalDate.of(2020, 1, 1), rows.get(2).getBuyDate());
    }

    @Test
    void record_whenLiveSaleConsumesUnknownCostOpening_carriesUnknownCostAndZeroGain() {
        // Given — W-586c figure 1 on the live sale path
        AssetEntity openingLot = lot("open-infy", 0.0, 0.0, 0.0);
        openingLot.setQuantity(150.0);
        openingLot.setTransactionDate(LocalDate.of(2019, 3, 31));
        openingLot.setCostEvidence(CostEvidence.UNKNOWN_COST);
        openingLot.setAcquisitionDateBound(AcquisitionDateBound.ON_OR_BEFORE);
        SecurityMovementEntity opening = new SecurityMovementEntity();
        opening.setId("open-infy");
        opening.setEmail(EMAIL);
        opening.setReasonCode(MovementReasonCode.OPENING_POSITION);
        opening.setAcquisitionMode(AcquisitionMode.PURCHASE);
        opening.setAcquisitionDateBound(AcquisitionDateBound.ON_OR_BEFORE);
        opening.setVoided(false);
        when(securityMovementRepository.findAllById(List.of("open-infy"))).thenReturn(List.of(opening));

        // When
        recorder.record(UserMail.from(EMAIL), sell(150.0, 1500.0, TradeSegment.DELIVERY), "sell-infy",
                List.of(new TradeOutcomeRecorder.MatchedLot(openingLot, 150.0, 150.0)), Optional.empty());

        // Then
        TradeOutcomeContext row = captureSaved(1).getFirst();
        assertThat(row.getCostEvidence()).isEqualTo(CostEvidence.UNKNOWN_COST);
        assertThat(row.getAcquisitionDateBound()).isEqualTo(AcquisitionDateBound.ON_OR_BEFORE);
        MoneyAssert.assertMoney(225000.0, row.getTotalSellValue());
        MoneyAssert.assertMoney(0.0, row.getTotalBuyValue());
        MoneyAssert.assertMoney(0.0, row.getNetProfit());
    }

}
