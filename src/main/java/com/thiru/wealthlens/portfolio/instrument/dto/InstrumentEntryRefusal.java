package com.thiru.wealthlens.portfolio.instrument.dto;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.util.List;
import java.util.Optional;

/**
 * Why a stock, or what names it, was not put on file, as facts beside the sentence (W-880). {@link InstrumentRefusal} says why a trade does
 * not agree with a stock that is on file.
 *
 * @param stockCodes the stocks at fault; where two claim one ISIN or name, the one it was entered for, then the other
 * @param identifiers the ISINs, symbols or broker's names at fault, as written
 * @param assetTypeOnFile the type the stock's trades are recorded as, where the kind entered is of another
 */
public record InstrumentEntryRefusal(Reason reason, List<String> stockCodes, List<String> identifiers, Optional<AssetType> assetTypeOnFile) implements RefusalFacts {

    /** What is wrong. */
    public enum Reason {
        STOCK_LISTED_TWICE,
        STOCK_NOT_ON_FILE,
        /** A bond's facts or a maturity were given for a kind that has none. */
        BOND_FACTS_NOT_EXPECTED,
        /** A stock new to the app needs its ISIN. */
        ISIN_NEEDED,
        ASSET_TYPE_DIFFERS,
        /** A fund must say what it holds. */
        UNDERLYING_NEEDED,
        /** The kind itself says what the stock holds. */
        UNDERLYING_NOT_EXPECTED,
        OUTER_SPACE,
        NOT_AN_ISIN,
        BROKER_NEEDED,
        BROKER_NOT_EXPECTED,
        /** Only an ISIN has days. */
        DAYS_NOT_EXPECTED,
        DAYS_OUT_OF_ORDER,
        /** The ISIN or name is another stock's, on file or in the same list. */
        NAMES_ANOTHER_STOCK,
        /** The ISIN is on file for the stock with other days. */
        DAYS_DIFFER,
        /** Two ISINs would be the stock's on one day. */
        ISINS_SHARE_A_DAY
    }

    public InstrumentEntryRefusal {
        stockCodes = List.copyOf(stockCodes);
        identifiers = List.copyOf(identifiers);
    }

    public static ExplainedRefusalException ofStocks(Reason reason, List<String> stockCodes, String message) {
        return new ExplainedRefusalException(message, new InstrumentEntryRefusal(reason, stockCodes, List.of(), Optional.empty()));
    }

    public static ExplainedRefusalException assetTypeDiffers(String stockCode, AssetType onFile, String message) {
        return new ExplainedRefusalException(message,
                new InstrumentEntryRefusal(Reason.ASSET_TYPE_DIFFERS, List.of(stockCode), List.of(), Optional.of(onFile)));
    }

    /** One ISIN or name at fault in itself, whichever stock it is for. */
    public static ExplainedRefusalException ofIdentifier(Reason reason, String identifier, String message) {
        return ofIdentifiers(reason, List.of(), List.of(identifier), message);
    }

    public static ExplainedRefusalException ofIdentifiers(Reason reason, List<String> stockCodes, List<String> identifiers, String message) {
        return new ExplainedRefusalException(message, new InstrumentEntryRefusal(reason, stockCodes, identifiers, Optional.empty()));
    }
}
