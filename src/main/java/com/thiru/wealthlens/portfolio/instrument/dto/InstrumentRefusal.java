package com.thiru.wealthlens.portfolio.instrument.dto;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.time.LocalDate;
import java.util.Optional;

/**
 * Why a trade, a movement or a move does not agree with what is on file of its stock, as facts beside the sentence (W-862).
 *
 * @param isinOnFile the stock's ISIN on the day, where another was named
 * @param assetTypeOnFile the stock's type, where another was named
 * @param maturityOnFile the day the stock matures, where another was named (W-887)
 */
public record InstrumentRefusal(Reason reason, String stockCode, Optional<String> isinOnFile, Optional<AssetType> assetTypeOnFile,
        Optional<LocalDate> maturityOnFile) implements RefusalFacts {

    /** What does not agree. */
    public enum Reason {
        STOCK_NOT_ON_FILE,
        ASSET_TYPE_DIFFERS,
        /** The stock is on file without an ISIN for the day. */
        ISIN_NOT_ON_FILE,
        ISIN_DIFFERS,
        /** Two ISINs are on file as the stock's on the day, until their days are stated. */
        TWO_ISINS_ON_DAY,
        MATURITY_DIFFERS
    }

    public static ExplainedRefusalException of(Reason reason, String stockCode, String message) {
        return new ExplainedRefusalException(message, new InstrumentRefusal(reason, stockCode, Optional.empty(), Optional.empty(), Optional.empty()));
    }

    public static ExplainedRefusalException isinDiffers(String stockCode, String onFile, String message) {
        return new ExplainedRefusalException(message, new InstrumentRefusal(Reason.ISIN_DIFFERS, stockCode, Optional.of(onFile), Optional.empty(),
                Optional.empty()));
    }

    public static ExplainedRefusalException assetTypeDiffers(String stockCode, AssetType onFile, String message) {
        return new ExplainedRefusalException(message,
                new InstrumentRefusal(Reason.ASSET_TYPE_DIFFERS, stockCode, Optional.empty(), Optional.of(onFile), Optional.empty()));
    }

    public static ExplainedRefusalException maturityDiffers(String stockCode, LocalDate onFile, String message) {
        return new ExplainedRefusalException(message,
                new InstrumentRefusal(Reason.MATURITY_DIFFERS, stockCode, Optional.empty(), Optional.empty(), Optional.of(onFile)));
    }
}
