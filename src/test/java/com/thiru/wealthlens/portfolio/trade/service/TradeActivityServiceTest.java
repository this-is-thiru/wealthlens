package com.thiru.wealthlens.portfolio.trade.service;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingEntryFilter;
import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingEntry;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingLedger;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.StockRealisedProfit;
import com.thiru.wealthlens.portfolio.trade.dto.IntradayDayProfit;
import com.thiru.wealthlens.portfolio.trade.dto.analytics.IntradayStockProfit;
import com.thiru.wealthlens.portfolio.trade.dto.analytics.TradeActivityGroup;
import com.thiru.wealthlens.portfolio.trade.dto.analytics.TradeActivityResponse;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.shared.dto.DatePeriod;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TradeActivityServiceTest {

    private static final String EMAIL = "activity@example.com";
    private static final LocalDate DECEMBER = LocalDate.of(2024, 12, 2);
    private static final LocalDate APRIL = LocalDate.of(2025, 4, 10);
    private static final LocalDate MAY = LocalDate.of(2025, 5, 12);
    private static final HoldingEntryFilter EVERY_TRADE = HoldingEntryFilter.tradesOf(Optional.empty(), Optional.empty());
    private static final HoldingEntryFilter APRIL_TO_MAY = HoldingEntryFilter.tradesOf(Optional.empty(),
            Optional.of(new DatePeriod(APRIL, MAY)));

    @Mock
    private InstrumentService instrumentService;

    @Mock
    private HoldingLedger holdingLedger;

    @Mock
    private TradeOutcomeRepository tradeOutcomeRepository;

    @Mock
    private AccountHolders accountHolders;

    @Mock
    private IntradayTradesService intradayTradesService;

    @InjectMocks
    private TradeActivityService service;

    @Test
    void activity_whenNoDatesAreGiven_addsEveryTradeAndTakesNoMoneyForADemerger() {
        // Given
        when(holdingLedger.entriesOf(EMAIL, EVERY_TRADE)).thenReturn(trades());
        when(tradeOutcomeRepository.findMarketSales(EMAIL, null, null, null)).thenReturn(List.of());

        // When
        TradeActivityResponse activity = service.activity(UserMail.from(EMAIL), Optional.empty(), null, null);

        // Then -- bought 500 + 1,000 and not the demerger's 300; sold 1,500; charges 15 on the April buy and 20 on the sale
        assertThat(activity.buys()).isEqualTo(3);
        assertThat(activity.sells()).isEqualTo(1);
        assertMoney(1500, activity.boughtRupees());
        assertMoney(1500, activity.soldRupees());
        assertMoney(35, activity.chargesRupees());
        assertThat(activity.firstTradeOn()).isEqualTo(DECEMBER);
        assertThat(activity.byBroker()).containsExactly(new TradeActivityGroup("ZERODHA", 2, 1, 1000, 1500),
                new TradeActivityGroup("UPSTOX", 1, 0, 500, 0));
        assertThat(activity.byExchange()).containsExactly(new TradeActivityGroup("NSE", 2, 1, 1000, 1500),
                new TradeActivityGroup(null, 1, 0, 500, 0));
        assertThat(activity.byAssetType()).containsExactly(new TradeActivityGroup("EQUITY", 3, 1, 1500, 1500));
        assertThat(activity.byMonth()).containsExactly(new TradeActivityGroup("2024-12", 1, 0, 500, 0),
                new TradeActivityGroup("2025-04", 1, 0, 1000, 0), new TradeActivityGroup("2025-05", 1, 1, 0, 1500));
    }

    @Test
    void activity_whenDatesAreGiven_countsBothEndsAndNothingOutside() {
        // Given
        when(holdingLedger.entriesOf(EMAIL, APRIL_TO_MAY)).thenReturn(trades().subList(1, 4));
        when(tradeOutcomeRepository.findMarketSales(EMAIL, null, APRIL, MAY)).thenReturn(List.of(sale("INFY", "sale-1", 700, 100, MAY)));

        // When
        TradeActivityResponse activity = service.activity(UserMail.from(EMAIL), Optional.empty(), APRIL, MAY);

        // Then
        assertThat(activity.buys()).isEqualTo(2);
        assertThat(activity.firstTradeOn()).isEqualTo(APRIL);
        assertThat(activity.byMonth()).extracting(TradeActivityGroup::name).containsExactly("2025-04", "2025-05");
        assertThat(activity.profitByStock()).extracting(StockRealisedProfit::stockCode).containsExactly("INFY");
    }

    @Test
    void activity_whenASaleTookTwoLots_isOneSaleAndAStockOfUnknownCostIsNamedApart() {
        // Given -- one INFY sale from two lots, 100 + 65; a TCS loss; a WIPRO sale whose cost is not known
        TradeOutcomeEntity unknownCost = sale("WIPRO", "sale-3", 900, 900, MAY);
        unknownCost.setCostEvidence(CostEvidence.UNKNOWN_COST);
        TradeOutcomeEntity withoutSaleId = sale("TCS", null, 400, -50, MAY);
        withoutSaleId.setId("row-1");
        when(holdingLedger.entriesOf(EMAIL, EVERY_TRADE)).thenReturn(List.of());
        when(instrumentService.namesOf(Set.of("WIPRO"))).thenReturn(Map.of("WIPRO", "Wipro"));
        when(instrumentService.kindsOf(Set.of("INFY", "TCS", "WIPRO"))).thenReturn(Map.of("INFY", InstrumentKind.EXCHANGE_TRADED_FUND));
        when(tradeOutcomeRepository.findMarketSales(EMAIL, null, null, null)).thenReturn(List.of(withoutSaleId, sale("INFY", "sale-1", 700, 100, MAY),
                sale("INFY", "sale-1", 800, 65, MAY), unknownCost));

        // When
        TradeActivityResponse activity = service.activity(UserMail.from(EMAIL), Optional.empty(), null, null);

        // Then
        assertThat(activity.profitByStock()).containsExactly(
                new StockRealisedProfit("INFY", "Name of INFY", AssetType.EQUITY, 1, 1500, 165, InstrumentKind.EXCHANGE_TRADED_FUND),
                new StockRealisedProfit("TCS", "Name of TCS", AssetType.EQUITY, 1, 400, -50, null));
        assertThat(activity.stocksWithoutProfit()).containsExactly("WIPRO");
        assertThat(activity.stockNames()).containsExactly(Map.entry("WIPRO", "Wipro"));
        assertThat(activity.firstTradeOn()).isNull();
        assertMoney(0, activity.boughtRupees());
    }

    /** Same-day trades never reach a holding, so their profit is apart from the delivery sales' (W-838). */
    @Test
    void activity_whenDaysWereSquaredOff_givesTheirProfitByStockApartAndNamesADayThatWasNot() {
        // Given — INFY 100 − 30 over two days; TCS 90.5; one more INFY day, and WIPRO's only one, not squared off
        TransactionEntity april = trade(TransactionType.BUY, APRIL, 100, 0, 0);
        when(holdingLedger.entriesOf(EMAIL, APRIL_TO_MAY)).thenReturn(List.of(entry(april)));
        when(tradeOutcomeRepository.findMarketSales(EMAIL, null, APRIL, MAY)).thenReturn(List.of());
        when(intradayTradesService.daysOf(EMAIL, List.of(april))).thenReturn(List.of(
                new IntradayDayProfit("INFY", 1100, Optional.of(100.0)), new IntradayDayProfit("INFY", 970, Optional.of(-30.0)),
                new IntradayDayProfit("TCS", 500, Optional.of(90.5)), new IntradayDayProfit("INFY", 40, Optional.empty()),
                new IntradayDayProfit("WIPRO", 0, Optional.empty())));
        when(instrumentService.namesOf(Set.of("INFY", "TCS", "WIPRO"))).thenReturn(Map.of("INFY", "Infosys", "WIPRO", "Wipro"));

        // When
        TradeActivityResponse activity = service.activity(UserMail.from(EMAIL), Optional.empty(), APRIL, MAY);

        // Then
        assertThat(activity.intradayProfitByStock()).containsExactly(new IntradayStockProfit("TCS", null, 1, 500, 90.5),
                new IntradayStockProfit("INFY", "Infosys", 2, 2070, 70));
        assertThat(activity.stocksNotSquaredOff()).containsExactly("INFY", "WIPRO");
        assertThat(activity.stockNames()).containsOnly(Map.entry("INFY", "Infosys"), Map.entry("WIPRO", "Wipro"));
        assertThat(activity.profitByStock()).isEmpty();
    }

    @Test
    void activity_whenOnlyOneDateIsGiven_isRefused() {
        assertThatThrownBy(() -> service.activity(UserMail.from(EMAIL), Optional.empty(), APRIL, null)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void activity_whenAHolderIsNamed_countsOnlyTheirs() {
        // Given — Ravi bought ten at ₹100 and sold for a profit of ₹40
        TransactionEntity ravis = trade(TransactionType.BUY, APRIL, 100, 0, 0);
        ravis.setAccountHolderId("ravi");
        TradeOutcomeEntity ravisSale = sale("TCS", "sale-1", 400, 40, MAY);
        ravisSale.setAccountHolderId("ravi");
        when(accountHolders.narrowedTo(EMAIL, Optional.of("ravi"))).thenReturn(Optional.of("ravi"));
        when(holdingLedger.entriesOf(EMAIL, HoldingEntryFilter.tradesOf(Optional.of("ravi"), Optional.empty()))).thenReturn(List.of(entry(ravis)));
        when(tradeOutcomeRepository.findMarketSales(EMAIL, "ravi", null, null)).thenReturn(List.of(ravisSale));

        // When
        TradeActivityResponse activity = service.activity(UserMail.from(EMAIL), Optional.of("ravi"), null, null);

        // Then
        assertMoney(1000, activity.boughtRupees());
        assertThat(activity.profitByStock()).extracting(StockRealisedProfit::stockCode).containsExactly("TCS");
    }

    private static List<HoldingEntry> trades() {
        TransactionEntity december = trade(TransactionType.BUY, DECEMBER, 50, 0, 0);
        december.setBrokerName(BrokerName.UPSTOX);
        december.setExchangeName(null);
        TransactionEntity demerger = trade(TransactionType.BUY, MAY, 30, 0, 0);
        demerger.setCorporateActionType(CorporateActionType.DEMERGER);
        return List.of(entry(december), entry(trade(TransactionType.BUY, APRIL, 100, 10, 5)),
                entry(trade(TransactionType.SELL, MAY, 150, 15, 5)), entry(demerger));
    }

    private static HoldingEntry entry(TransactionEntity trade) {
        return new HoldingEntry.Trade(trade, Optional.empty());
    }

    /** Ten shares at {@code price}. */
    private static TransactionEntity trade(TransactionType type, LocalDate date, double price, double brokerCharges, double miscCharges) {
        TransactionEntity trade = new TransactionEntity();
        trade.setTransactionType(type);
        trade.setTransactionDate(date);
        trade.setBrokerName(BrokerName.ZERODHA);
        trade.setExchangeName("NSE");
        trade.setAssetType(AssetType.EQUITY);
        trade.setPrice(price);
        trade.setQuantity(10.0);
        trade.setTotalValue(price * 10);
        trade.setBrokerCharges(brokerCharges);
        trade.setMiscCharges(miscCharges);
        return trade;
    }

    private static TradeOutcomeEntity sale(String stockCode, String saleId, double soldRupees, double profitRupees, LocalDate soldOn) {
        TradeOutcomeEntity sale = new TradeOutcomeEntity();
        sale.setStockCode(stockCode);
        sale.setStockName("Name of " + stockCode);
        sale.setAssetType(AssetType.EQUITY);
        sale.setSourceSellTransactionId(saleId);
        sale.setTotalSellValue(soldRupees);
        sale.setNetProfit(profitRupees);
        sale.setSellDate(soldOn);
        return sale;
    }
}
