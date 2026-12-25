package com.thiru.wealthlens.portfolio.charges.engine;

import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeContext;
import com.thiru.wealthlens.portfolio.instrument.dto.FundShares;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentFundSharesService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * What is on file of the instrument traded, as a rate card reads it (W-651): its kind, which chooses the card, and an exchange-traded
 * fund's holdings shares, in basis points, which a rule's eligibility tests. Read by the engine, so a recorded trade and a simulated one are
 * priced on the same facts. Whether a fund is equity-oriented is never said here: the limits are the card's.
 */
@Component
@RequiredArgsConstructor
public class InstrumentAttributes {

    private static final String LISTED_EQUITY = "listedEquityBasisPoints";
    private static final String FUND_UNITS = "exchangeTradedFundUnitsBasisPoints";
    private static final String FUND_EQUITY = "exchangeTradedFundEquityBasisPoints";

    /** The names a fund's holdings shares are published under; a rule naming one the trade lacks cannot be priced. */
    public static final Set<String> FUND_SHARES = Set.of(LISTED_EQUITY, FUND_UNITS, FUND_EQUITY);

    private final InstrumentService instrumentService;
    private final InstrumentFundSharesService instrumentFundSharesService;

    /** The trade with what is on file of its instrument; what a caller supplied under these names is dropped. */
    public ChargeContext describe(ChargeContext context) {
        Map<String, Object> attributes = new HashMap<>(context.attributes() == null ? Map.of() : context.attributes());
        attributes.remove(ChargeContext.INSTRUMENT_KIND);
        attributes.keySet().removeAll(FUND_SHARES);

        InstrumentKind kind = context.stockCode() == null ? null
                : instrumentService.kindOf(context.stockCode()).orElse(null);
        if (kind != null) {
            attributes.put(ChargeContext.INSTRUMENT_KIND, kind);
        }
        if (kind == InstrumentKind.EXCHANGE_TRADED_FUND) {
            instrumentFundSharesService.latestSharesFor(context.stockCode(), FinancialYear.containing(context.transactionDate()))
                    .ifPresent(shares -> attributes.putAll(published(shares)));
        }
        return context.withAttributes(attributes);
    }

    private static Map<String, Object> published(FundShares shares) {
        return Map.of(LISTED_EQUITY, shares.listedEquityBasisPoints(),
                FUND_UNITS, shares.exchangeTradedFundUnitsBasisPoints(),
                FUND_EQUITY, shares.exchangeTradedFundEquityBasisPoints());
    }
}
