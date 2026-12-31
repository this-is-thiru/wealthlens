package com.thiru.wealthlens.portfolio.trade.service.intake;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.instrument.service.StockRenameService;
import com.thiru.wealthlens.portfolio.trade.config.TradeExchangeProperties;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.TradeRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeRefusalReason;
import com.thiru.wealthlens.shared.dto.AmountLimit;
import com.thiru.wealthlens.shared.dto.EntryDate;
import com.thiru.wealthlens.shared.dto.NameLength;
import com.thiru.wealthlens.shared.dto.NoteLength;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.util.transaction.ExcelHeaders;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Refuses a trade that does not say what a holding needs, on every route (W-540a; moved from {@code PortfolioService}). */
@Component
@Order(20)
@RequiredArgsConstructor
public class TradeValidity implements IntakeCheck {

    private final StockRenameService stockRenameService;
    private final TradeExchangeProperties tradeExchangeProperties;
    private final Clock clock;
    private final InstrumentAliasService instrumentAliasService;
    private final InstrumentService instrumentService;

    @Override
    public boolean guards(IntakeRoute route) {
        return true;
    }

    @Override
    public Optional<IntakeVerdict> examine(IncomingTrade trade) {
        if (trade.route() == IntakeRoute.TRIED) {
            checkAllButTheFuture(trade.userMail(), trade.request());
        } else {
            validate(trade.userMail(), trade.request());
        }
        return Optional.empty();
    }

    private void requireNotInTheFuture(AssetRequest assetRequest) {
        LocalDate transactionDate = assetRequest.getTransactionDate();
        if (transactionDate != null && transactionDate.isAfter(LocalDate.now(clock))) {
            throw TradeRefusal.inField(TradeRefusalReason.DATED_IN_THE_FUTURE, "transactionDate",
                    "A trade cannot be dated in the future: " + transactionDate + ". It would be priced "
                            + "against whichever rate card is open-ended today rather than the one in force "
                            + "when it settles");
        }
    }

    /**
     * Everything a trade must satisfy before it is allowed to change a holding.
     *
     * <p>The email check is conditional — the path is authenticated and the field is optional, so it
     * only matters when the caller supplies one. <b>Everything after it is not.</b> This method used
     * to {@code return} when the email was absent, which skipped the only other check there was, so
     * a request with no email and no quantity was accepted.
     *
     * <p>Quantity must be positive rather than merely non-zero. The previous check was
     * {@code equal(quantity, 0)}, which let a negative through: a negative buy creates a negative
     * holding and a negative sell increases one, and neither is recoverable from the stored document
     * alone. Price was not checked at all.
     *
     * <p>Zero price is deliberately allowed. Bonus shares and split allotments are issued free, and
     * refusing them here would block the corporate-action flow that creates them.
     *
     * <p>A Gold Bond's maturity is a fact of the tranche it belongs to: the registry's, or the trade's own
     * where none is registered, and never one assumed (D-315 T5, D-386, D-1628).
     *
     * <p>A land or building is refused outright, on the same twin footing ({@link AssetType#NOT_A_BROKER_TRADE};
     * W-088g5, D-433): the broker path cannot carry its purchase expenses into its cost, and its sale is entered through
     * {@link PropertySaleService} (W-088g9).
     *
     * <p>The exchange must be one its asset type lists in {@link TradeExchangeProperties}, exactly as written (W-353,
     * D-826, D-828): the tax side refuses the term of, or settles no STT on, a trade on any other venue (D-825).
     *
     * <p>Guards every route, so the upload and redrive are checked as the JSON route is (W-277, PS-1).
     */
    public void validate(UserMail userMail, AssetRequest assetRequest) {
        requireNotInTheFuture(assetRequest);
        checkAllButTheFuture(userMail, assetRequest);
    }

    /** What a sale only tried is held to: the same, but that it may be dated after today (W-957). */
    private void checkAllButTheFuture(UserMail userMail, AssetRequest assetRequest) {
        String requestEmail = assetRequest.getEmail();
        if (requestEmail != null && !requestEmail.isBlank() && !userMail.getEmail().equals(requestEmail)) {
            throw new BadRequestException("Email does not match");
        }

        checkNamedFacts(assetRequest);
        stockRenameService.requireCurrentCode(assetRequest.getStockCode());
        checkPriceAndQuantity(assetRequest);
        checkStockCode(assetRequest);
        checkLimits(assetRequest);
        checkTimeZone(assetRequest);
        checkAssetTypeConstraints(assetRequest);
        settleMaturity(assetRequest);
        checkExchange(assetRequest);
        settleIsin(assetRequest);
        instrumentService.requireType(assetRequest.getStockCode(), assetRequest.getAssetType());
    }

    /**
     * A security carries the registry's ISIN for its code on the trade day, one the request names checked against it; a deposit or a
     * policy names none (W-522, D-1298 D3, C1a). Runs after the asset type is known to be named.
     */
    private void settleIsin(AssetRequest assetRequest) {
        AssetType assetType = assetRequest.getAssetType();
        Optional<String> named = Optional.ofNullable(assetRequest.getIsin());
        if (assetType.hasIsin()) {
            assetRequest.setIsin(instrumentAliasService.tradedIsin(assetRequest.getStockCode(), assetRequest.getTransactionDate(), named));
        } else if (named.isPresent()) {
            throw TradeRefusal.inField(TradeRefusalReason.ISIN_NOT_EXPECTED, "isin",
                    "A " + assetType + " has no ISIN, but this trade names " + named.get());
        }
    }

    private void settleMaturity(AssetRequest assetRequest) {
        if (assetRequest.getAssetType() == AssetType.GOLD_BOND) {
            assetRequest.setMaturityDate(instrumentService
                    .maturityOf(assetRequest.getStockCode(), Optional.ofNullable(assetRequest.getMaturityDate()))
                    .orElseThrow(() -> TradeRefusal.inField(TradeRefusalReason.FIELD_MISSING, "maturityDate",
                            "A GOLD_BOND needs its " + ExcelHeaders.MATURITY_DATE + "; it is not assumed")));
        }
    }

    private static void checkPriceAndQuantity(AssetRequest assetRequest) {
        Double quantity = assetRequest.getQuantity();
        if (quantity == null || quantity <= 0) {
            throw TradeRefusal.inField(quantity == null ? TradeRefusalReason.FIELD_MISSING : TradeRefusalReason.QUANTITY_NOT_ABOVE_NIL, "quantity",
                    "Quantity must be greater than zero, but was: " + quantity);
        }

        if (assetRequest.getPrice() == null) {
            throw TradeRefusal.inField(TradeRefusalReason.FIELD_MISSING, "price", "Price is required; it may be 0 for a free allotment");
        }
        if (assetRequest.getPrice() < 0) {
            throw TradeRefusal.inField(TradeRefusalReason.PRICE_BELOW_NIL, "price",
                    "Price must not be negative, but was: " + assetRequest.getPrice());
        }
    }

    /** What no real trade holds, on an uploaded row as on a typed one (W-952, W-954). A fund's name can run long, so a name has a note's limit. */
    private static void checkLimits(AssetRequest assetRequest) {
        checkAmount("quantity", assetRequest.getQuantity());
        checkAmount("price", assetRequest.getPrice());
        checkAmount("brokerCharges", assetRequest.getBrokerCharges());
        checkAmount("miscCharges", assetRequest.getMiscCharges());
        checkEarliest("transactionDate", assetRequest.getTransactionDate());
        checkEarliest("maturityDate", assetRequest.getMaturityDate());
        checkLength("orderId", assetRequest.getOrderId(), NameLength.CHARACTERS);
        checkLength("stockName", assetRequest.getStockName(), NoteLength.CHARACTERS);
        checkLength("comment", assetRequest.getComment(), NoteLength.CHARACTERS);
    }

    /** Written so that a value that is no number is refused too. */
    private static void checkAmount(String field, double amount) {
        if (!(Math.abs(amount) <= AmountLimit.LARGEST)) {
            throw TradeRefusal.inField(TradeRefusalReason.AMOUNT_TOO_LARGE, field,
                    "A trade's " + field + " must be at most " + AmountLimit.LARGEST + ", but was: " + amount);
        }
    }

    private static void checkEarliest(String field, LocalDate date) {
        if (date != null && date.isBefore(EntryDate.EARLIEST)) {
            throw TradeRefusal.inField(TradeRefusalReason.DATED_TOO_EARLY, field, "A trade's " + field + " " + EntryDate.NEEDS + ", but was: " + date);
        }
    }

    private static void checkLength(String field, String text, int longest) {
        if (text != null && text.length() > longest) {
            throw TradeRefusal.inField(TradeRefusalReason.TEXT_TOO_LONG, field, "A trade's " + field + " must be at most " + longest + " characters long");
        }
    }

    /** None is given with a row that has no order time. */
    private static void checkTimeZone(AssetRequest assetRequest) {
        String zone = assetRequest.getTimezoneId();
        if (zone == null) {
            return;
        }
        try {
            ZoneId.of(zone);
        } catch (DateTimeException notAZone) {
            throw TradeRefusal.inField(TradeRefusalReason.TIME_ZONE_NOT_KNOWN, "timezoneId",
                    "A trade's time zone must be one such as Asia/Kolkata, but was: " + zone);
        }
    }

    private static void checkStockCode(AssetRequest assetRequest) {
        String stockCode = assetRequest.getStockCode();
        if (stockCode != null && !stockCode.equals(stockCode.strip())) {
            // Codes match exactly everywhere, so a spaced one would hold apart from its clean twin (W-345)
            throw TradeRefusal.inField(TradeRefusalReason.STOCK_CODE_HAS_SPACES, "stockCode",
                    "Stock code \"" + stockCode + "\" has a leading or trailing space; it would be stored as a "
                    + "stock apart from \"" + stockCode.strip() + "\"");
        }
    }

    private static void checkAssetTypeConstraints(AssetRequest assetRequest) {
        if (assetRequest.getAssetType() == AssetType.LAND_OR_BUILDING) {
            throw TradeRefusal.inField(TradeRefusalReason.NOT_A_BROKER_TRADE, "assetType", AssetType.NOT_A_BROKER_TRADE);
        }
    }

    /**
     * What a trade cannot be recorded without (W-365, D-889). A missing date is refused rather than taken to be today: it
     * picks the rate card, the financial year of a gain and the holding term, so today would be a confident wrong figure.
     */
    private static void checkNamedFacts(AssetRequest assetRequest) {
        if (assetRequest.getStockCode() == null || assetRequest.getStockCode().isBlank()) {
            throw TradeRefusal.inField(TradeRefusalReason.FIELD_MISSING, "stockCode", "A trade must name its stock code");
        }
        if (assetRequest.getBrokerName() == null) {
            throw TradeRefusal.inField(TradeRefusalReason.FIELD_MISSING, "brokerName", "A trade must name its broker");
        }
        if (assetRequest.getTransactionType() == null) {
            throw TradeRefusal.inField(TradeRefusalReason.FIELD_MISSING, "transactionType", "A trade must say whether it is a BUY or a SELL");
        }
        if (assetRequest.getTransactionDate() == null) {
            throw TradeRefusal.inField(TradeRefusalReason.FIELD_MISSING, "transactionDate",
                    "A trade must carry its transaction date; it is not taken to be today");
        }
    }

    private void checkExchange(AssetRequest assetRequest) {
        AssetType assetType = assetRequest.getAssetType();
        if (assetType == null) {
            throw TradeRefusal.inField(TradeRefusalReason.FIELD_MISSING, "assetType", "A trade must name its asset type");
        }
        List<String> accepted = tradeExchangeProperties.acceptedFor(assetType);
        String exchange = assetRequest.getExchangeName();
        if (exchange == null) {
            throw TradeRefusal.ofExchange(TradeRefusalReason.FIELD_MISSING, accepted,
                    "A trade of type " + assetType + " must name its exchange, one of " + accepted);
        }
        if (!accepted.contains(exchange)) {
            throw TradeRefusal.ofExchange(TradeRefusalReason.EXCHANGE_NOT_ACCEPTED, accepted,
                    "Exchange \"" + exchange + "\" is not accepted for a trade of type " + assetType
                    + "; name one of " + accepted);
        }
    }

}
