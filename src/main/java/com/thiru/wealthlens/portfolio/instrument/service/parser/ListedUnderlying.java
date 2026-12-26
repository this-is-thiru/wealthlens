package com.thiru.wealthlens.portfolio.instrument.service.parser;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.Underlying;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * What NSE's and AMFI's words say a fund holds (W-784), as their files of 2026-12-23 write them; a new word is a new row. A word that does
 * not settle it, such as AMFI's "Other ETFs", "Income" or a fund of funds, is left out, so the owner is asked instead of guessed for.
 */
final class ListedUnderlying {

    /** NSE's "Underlying Key" where it is one of these, else its "ETF Underlying", which calls gold and silver alike COMMODITY. */
    private static final Map<String, Underlying> NSE_WORDS = Map.of(
            "GOLD", Underlying.GOLD,
            "SILVER", Underlying.SILVER,
            "EQUITY", Underlying.SHARES,
            "GLOBAL INDICES", Underlying.SHARES,
            "DEBT", Underlying.DEBT,
            "HYBRID", Underlying.MIXED);

    /** How AMFI's heading starts. */
    private static final Map<String, Underlying> AMFI_HEADINGS = Map.ofEntries(
            Map.entry("Equity Scheme", Underlying.SHARES),
            Map.entry("ELSS", Underlying.SHARES),
            Map.entry("Index Funds - Equity", Underlying.SHARES),
            Map.entry("Exchange Traded Funds (ETFs) - Equity ETF", Underlying.SHARES),
            Map.entry("Debt Scheme", Underlying.DEBT),
            Map.entry("Income/Debt Oriented Scheme", Underlying.DEBT),
            Map.entry("Gilt", Underlying.DEBT),
            Map.entry("Index Funds - Debt", Underlying.DEBT),
            Map.entry("Exchange Traded Funds (ETFs) - Debt ETF", Underlying.DEBT),
            Map.entry("Hybrid Scheme", Underlying.MIXED),
            Map.entry("Index Funds - Hybrid", Underlying.MIXED),
            Map.entry("Exchange Traded Funds (ETFs) - Hybrid ETF", Underlying.MIXED),
            Map.entry("Other Scheme - Gold ETF", Underlying.GOLD),
            Map.entry("Exchange Traded Funds (ETFs) - Gold ETF", Underlying.GOLD),
            Map.entry("Exchange Traded Funds (ETFs) - Silver ETF", Underlying.SILVER));

    private ListedUnderlying() {
    }

    static Optional<Underlying> ofNse(String etfUnderlying, String underlyingKey) {
        return Stream.of(underlyingKey, etfUnderlying).map(word -> word.toUpperCase(Locale.ROOT)).filter(NSE_WORDS::containsKey)
                .map(NSE_WORDS::get).findFirst();
    }

    static Optional<Underlying> ofAmfi(String heading) {
        return AMFI_HEADINGS.entrySet().stream().filter(known -> heading.startsWith(known.getKey())).map(Map.Entry::getValue).findFirst();
    }
}
