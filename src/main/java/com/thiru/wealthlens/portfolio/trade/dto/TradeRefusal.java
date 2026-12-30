package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.charges.dto.RateCardRefusal;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionApplyRefusal;
import com.thiru.wealthlens.portfolio.holding.dto.EntryRefusal;
import com.thiru.wealthlens.portfolio.holding.dto.enums.EntryRefusalReason;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeRefusalReason;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Why a trade could not be recorded, as facts beside the sentence (W-836, W-855).
 *
 * @param field the field of {@link AssetRequest} to correct; empty where the reason is not one field's
 * @param acceptedExchanges the exchanges the trade's kind takes, where the exchange is the field; else empty
 * @param shortage the shares held and sold, where a sale is of more than is held (W-887)
 * @param openingDate the day of the opening position that already counts the trade's shares (W-887)
 */
public record TradeRefusal(TradeRefusalReason reason, Optional<String> field, List<String> acceptedExchanges, Optional<Shortage> shortage,
        Optional<LocalDate> openingDate) implements RefusalFacts {

    /**
     * @param missingFrom the first day of the dates no file covers, whose trades may be the shares missing; empty when none are missing
     * @param missingTo the last day of those dates
     */
    public record Shortage(double held, double sold, Optional<LocalDate> missingFrom, Optional<LocalDate> missingTo) {
    }

    public static ExplainedRefusalException of(TradeRefusalReason reason, String message) {
        return new ExplainedRefusalException(message, facts(reason, Optional.empty(), List.of()));
    }

    public static ExplainedRefusalException inField(TradeRefusalReason reason, String field, String message) {
        return new ExplainedRefusalException(message, facts(reason, Optional.of(field), List.of()));
    }

    public static ExplainedRefusalException ofExchange(TradeRefusalReason reason, List<String> accepted, String message) {
        return new ExplainedRefusalException(message, facts(reason, Optional.of("exchangeName"), List.copyOf(accepted)));
    }

    public static ExplainedRefusalException shortOfShares(Shortage shortage, String message) {
        return new ExplainedRefusalException(message, new TradeRefusal(TradeRefusalReason.NOT_ENOUGH_SHARES, Optional.of("quantity"), List.of(),
                Optional.of(shortage), Optional.empty()));
    }

    public static ExplainedRefusalException beforeOpening(LocalDate openingDate, String message) {
        return new ExplainedRefusalException(message, new TradeRefusal(TradeRefusalReason.COUNTED_IN_OPENING, Optional.of("transactionDate"),
                List.of(), Optional.empty(), Optional.of(openingDate)));
    }

    private static TradeRefusal facts(TradeRefusalReason reason, Optional<String> field, List<String> acceptedExchanges) {
        return new TradeRefusal(reason, field, acceptedExchanges, Optional.empty(), Optional.empty());
    }

    /** The reason a refusal carries, or {@code OTHER} for one that carries none. */
    public static TradeRefusalReason reasonOf(IllegalArgumentException refused) {
        return switch (refused instanceof ExplainedRefusalException explained ? explained.getFacts() : null) {
            case TradeRefusal refusal -> refusal.reason();
            case InstrumentRefusal refusal -> ofInstrument(refusal.reason());
            case CorporateActionApplyRefusal _ -> TradeRefusalReason.CORPORATE_ACTION_NOT_APPLIED;
            case EntryRefusal refusal -> ofEntry(refusal.reason());
            case RateCardRefusal _ -> TradeRefusalReason.RATE_CARDS_OVERLAP;
            case null, default -> TradeRefusalReason.OTHER;
        };
    }

    private static TradeRefusalReason ofEntry(EntryRefusalReason reason) {
        return switch (reason) {
            case SHARES_GIVEN_OR_MOVED, RECORDED_IN_FIRST_FLOW, HISTORY_NOT_REPLAYED, SALE_SHORT_OF_SHARES -> TradeRefusalReason.HOLDING_NOT_REBUILT;
            default -> TradeRefusalReason.OTHER;
        };
    }

    private static TradeRefusalReason ofInstrument(InstrumentRefusal.Reason reason) {
        return switch (reason) {
            case STOCK_NOT_ON_FILE -> TradeRefusalReason.STOCK_NOT_ON_FILE;
            case ASSET_TYPE_DIFFERS -> TradeRefusalReason.ASSET_TYPE_DIFFERS;
            case ISIN_NOT_ON_FILE -> TradeRefusalReason.ISIN_NOT_ON_FILE;
            case ISIN_DIFFERS -> TradeRefusalReason.ISIN_DIFFERS;
            case TWO_ISINS_ON_DAY -> TradeRefusalReason.TWO_ISINS_ON_DAY;
            case MATURITY_DIFFERS -> TradeRefusalReason.MATURITY_DIFFERS;
        };
    }
}
