package com.thiru.wealthlens.portfolio.instrument.dto;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import java.util.Optional;

/**
 * Why a trade, a movement or a move does not agree with what is on file of its stock, as facts beside the sentence (W-862).
 *
 * @param isinOnFile the stock's ISIN on the day, where another was named
 * @param assetTypeOnFile the stock's type, where another was named
 */
public record InstrumentRefusal(Reason reason, String stockCode, Optional<String> isinOnFile, Optional<AssetType> assetTypeOnFile) {

    /** What does not agree. */
    public enum Reason {
        STOCK_NOT_ON_FILE,
        ASSET_TYPE_DIFFERS,
        /** The stock is on file without an ISIN for the day. */
        ISIN_NOT_ON_FILE,
        ISIN_DIFFERS
    }

    public static ExplainedRefusalException missing(Reason reason, String stockCode, String message) {
        return new ExplainedRefusalException(message, new InstrumentRefusal(reason, stockCode, Optional.empty(), Optional.empty()));
    }

    public static ExplainedRefusalException isinDiffers(String stockCode, String onFile, String message) {
        return new ExplainedRefusalException(message, new InstrumentRefusal(Reason.ISIN_DIFFERS, stockCode, Optional.of(onFile), Optional.empty()));
    }

    public static ExplainedRefusalException assetTypeDiffers(String stockCode, AssetType onFile, String message) {
        return new ExplainedRefusalException(message,
                new InstrumentRefusal(Reason.ASSET_TYPE_DIFFERS, stockCode, Optional.empty(), Optional.of(onFile)));
    }
}
