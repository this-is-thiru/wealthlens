package com.thiru.wealthlens.portfolio.trade.service.intake;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.instrument.service.StockRenameService;
import com.thiru.wealthlens.portfolio.trade.config.TradeExchangeProperties;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.TradeRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeRefusalReason;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Each refused trade says which field to correct (W-855); today is 29 December 2026. */
@ExtendWith(MockitoExtension.class)
class TradeValidityTest {

    private static final UserMail USER = UserMail.from("trader@example.com");
    private static final List<String> SHARES = List.of("NSE", "BSE");

    @Mock
    private StockRenameService stockRenameService;
    @Mock
    private InstrumentAliasService instrumentAliasService;
    @Mock
    private InstrumentService instrumentService;

    static Stream<Arguments> refusedTrades() {
        return Stream.of(
                refused(trade -> trade.setStockCode(" "), TradeRefusalReason.FIELD_MISSING, "stockCode"),
                refused(trade -> trade.setBrokerName(null), TradeRefusalReason.FIELD_MISSING, "brokerName"),
                refused(trade -> trade.setTransactionType(null), TradeRefusalReason.FIELD_MISSING, "transactionType"),
                refused(trade -> trade.setTransactionDate(null), TradeRefusalReason.FIELD_MISSING, "transactionDate"),
                refused(trade -> trade.setQuantity(null), TradeRefusalReason.FIELD_MISSING, "quantity"),
                refused(trade -> trade.setQuantity(0.0), TradeRefusalReason.QUANTITY_NOT_ABOVE_NIL, "quantity"),
                refused(trade -> trade.setPrice(null), TradeRefusalReason.FIELD_MISSING, "price"),
                refused(trade -> trade.setPrice(-1.0), TradeRefusalReason.PRICE_BELOW_NIL, "price"),
                refused(trade -> trade.setStockCode("INFY "), TradeRefusalReason.STOCK_CODE_HAS_SPACES, "stockCode"),
                refused(trade -> trade.setTransactionDate(LocalDate.of(2026, 12, 30)), TradeRefusalReason.DATED_IN_THE_FUTURE, "transactionDate"),
                refused(trade -> trade.setQuantity(1_000_000_000_001.0), TradeRefusalReason.AMOUNT_TOO_LARGE, "quantity"),
                refused(trade -> trade.setQuantity(Double.NaN), TradeRefusalReason.AMOUNT_TOO_LARGE, "quantity"),
                refused(trade -> trade.setPrice(Double.POSITIVE_INFINITY), TradeRefusalReason.AMOUNT_TOO_LARGE, "price"),
                refused(trade -> trade.setBrokerCharges(1e300), TradeRefusalReason.AMOUNT_TOO_LARGE, "brokerCharges"),
                refused(trade -> trade.setMiscCharges(-1e300), TradeRefusalReason.AMOUNT_TOO_LARGE, "miscCharges"),
                refused(trade -> trade.setTransactionDate(LocalDate.of(1899, 12, 31)), TradeRefusalReason.DATED_TOO_EARLY, "transactionDate"),
                refused(trade -> trade.setMaturityDate(LocalDate.of(1, 1, 1)), TradeRefusalReason.DATED_TOO_EARLY, "maturityDate"),
                refused(trade -> trade.setTimezoneId("Mars/Base"), TradeRefusalReason.TIME_ZONE_NOT_KNOWN, "timezoneId"),
                refused(trade -> trade.setOrderId("1".repeat(201)), TradeRefusalReason.TEXT_TOO_LONG, "orderId"),
                refused(trade -> trade.setStockName("x".repeat(1001)), TradeRefusalReason.TEXT_TOO_LONG, "stockName"),
                refused(trade -> trade.setComment("x".repeat(1001)), TradeRefusalReason.TEXT_TOO_LONG, "comment"),
                refused(trade -> trade.setAssetType(AssetType.LAND_OR_BUILDING), TradeRefusalReason.NOT_A_BROKER_TRADE, "assetType"),
                refused(trade -> trade.setAssetType(null), TradeRefusalReason.FIELD_MISSING, "assetType"),
                refused(trade -> trade.setAssetType(AssetType.GOLD_BOND), TradeRefusalReason.FIELD_MISSING, "maturityDate"),
                refused(trade -> {
                    trade.setAssetType(AssetType.FD);
                    trade.setExchangeName("OFF_EXCHANGE");
                    trade.setIsin("INE009A01021");
                }, TradeRefusalReason.ISIN_NOT_EXPECTED, "isin"));
    }

    private static Arguments refused(Consumer<AssetRequest> change, TradeRefusalReason reason, String field) {
        return arguments(change, reason, field);
    }

    @ParameterizedTest
    @MethodSource("refusedTrades")
    void validate_whenAFieldIsMissingOrWrong_givesTheReasonAndTheField(Consumer<AssetRequest> change, TradeRefusalReason reason, String field) {
        // Given
        AssetRequest trade = goodTrade();
        change.accept(trade);

        // When / Then
        assertThat(RefusalFacts.of(() -> validity().validate(USER, trade)))
                .isEqualTo(new TradeRefusal(reason, Optional.of(field), List.of(), Optional.empty(), Optional.empty()));
    }

    @Test
    void validate_whenTheExchangeIsMissingOrNotTaken_listsTheOnesThatAre() {
        // Given
        AssetRequest none = goodTrade();
        none.setExchangeName(null);
        AssetRequest other = goodTrade();
        other.setExchangeName("MCX");

        // When / Then
        assertThat(RefusalFacts.of(() -> validity().validate(USER, none)))
                .isEqualTo(new TradeRefusal(TradeRefusalReason.FIELD_MISSING, Optional.of("exchangeName"), SHARES, Optional.empty(), Optional.empty()));
        assertThat(RefusalFacts.of(() -> validity().validate(USER, other)))
                .isEqualTo(new TradeRefusal(TradeRefusalReason.EXCHANGE_NOT_ACCEPTED, Optional.of("exchangeName"), SHARES, Optional.empty(), Optional.empty()));
    }

    @Test
    void validate_whenEveryFieldFits_refusesNothing() {
        // When / Then
        assertThatCode(() -> validity().validate(USER, goodTrade())).doesNotThrowAnyException();
    }

    @Test
    void validate_whenEveryFieldIsAtItsLimit_refusesNothing() {
        // Given — a refund is a charge below nil, and a row of the template may leave its time zone out
        AssetRequest trade = goodTrade();
        trade.setQuantity(1_000_000_000_000.0);
        trade.setPrice(1_000_000_000_000.0);
        trade.setMiscCharges(-100);
        trade.setTransactionDate(LocalDate.of(1900, 1, 1));
        trade.setOrderId("1".repeat(200));
        trade.setComment("x".repeat(1000));
        trade.setTimezoneId(null);

        // When / Then
        assertThatCode(() -> validity().validate(USER, trade)).doesNotThrowAnyException();
    }

    private TradeValidity validity() {
        return new TradeValidity(stockRenameService,
                new TradeExchangeProperties(Map.of(AssetType.EQUITY, SHARES, AssetType.FD, List.of("OFF_EXCHANGE"))),
                Clock.fixed(Instant.parse("2026-12-29T06:00:00Z"), ZoneOffset.UTC), instrumentAliasService, instrumentService);
    }

    private static AssetRequest goodTrade() {
        AssetRequest trade = new AssetRequest();
        trade.setStockCode("INFY");
        trade.setBrokerName(BrokerName.ZERODHA);
        trade.setTransactionType(TransactionType.BUY);
        trade.setTransactionDate(LocalDate.of(2026, 12, 29));
        trade.setAssetType(AssetType.EQUITY);
        trade.setExchangeName("NSE");
        trade.setQuantity(10.0);
        trade.setPrice(0.0);
        return trade;
    }
}
