package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.event.dto.CorporateActionApplyRefusal;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeRefusalReason;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import java.util.List;
import java.util.Optional;

/**
 * Why a trade could not be recorded, as facts beside the sentence (W-836, W-855).
 *
 * @param field the field of {@link AssetRequest} to correct; empty where the reason is not one field's
 * @param acceptedExchanges the exchanges the trade's kind takes, where the exchange is the field; else empty
 */
public record TradeRefusal(TradeRefusalReason reason, Optional<String> field, List<String> acceptedExchanges) {

    public static ExplainedRefusalException of(TradeRefusalReason reason, String message) {
        return new ExplainedRefusalException(message, new TradeRefusal(reason, Optional.empty(), List.of()));
    }

    public static ExplainedRefusalException inField(TradeRefusalReason reason, String field, String message) {
        return new ExplainedRefusalException(message, new TradeRefusal(reason, Optional.of(field), List.of()));
    }

    public static ExplainedRefusalException ofExchange(TradeRefusalReason reason, List<String> accepted, String message) {
        return new ExplainedRefusalException(message, new TradeRefusal(reason, Optional.of("exchangeName"), List.copyOf(accepted)));
    }

    /** The reason a refusal carries, or {@code OTHER} for one that carries none. */
    public static TradeRefusalReason reasonOf(IllegalArgumentException refused) {
        return switch (refused instanceof ExplainedRefusalException explained ? explained.getFacts() : null) {
            case TradeRefusal refusal -> refusal.reason();
            case InstrumentRefusal refusal -> ofInstrument(refusal.reason());
            case CorporateActionApplyRefusal _ -> TradeRefusalReason.CORPORATE_ACTION_NOT_APPLIED;
            case null, default -> TradeRefusalReason.OTHER;
        };
    }

    private static TradeRefusalReason ofInstrument(InstrumentRefusal.Reason reason) {
        return switch (reason) {
            case STOCK_NOT_ON_FILE -> TradeRefusalReason.STOCK_NOT_ON_FILE;
            case ASSET_TYPE_DIFFERS -> TradeRefusalReason.ASSET_TYPE_DIFFERS;
            case ISIN_NOT_ON_FILE -> TradeRefusalReason.ISIN_NOT_ON_FILE;
            case ISIN_DIFFERS -> TradeRefusalReason.ISIN_DIFFERS;
        };
    }
}
