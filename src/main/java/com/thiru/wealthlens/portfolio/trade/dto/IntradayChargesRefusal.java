package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.time.LocalDate;
import java.util.List;

/**
 * Why a year's intraday profit cannot be worked out, as facts beside the sentence (W-911). The sentence names the first trade; this
 * names every one, so they can be corrected together.
 */
public record IntradayChargesRefusal(Reason reason, List<UnpricedTrade> trades) implements RefusalFacts {

    public IntradayChargesRefusal {
        trades = List.copyOf(trades);
    }

    /** What stands in the way. */
    public enum Reason {
        /** The trades have no complete charges, so a profit after charges would be too high. */
        CHARGES_NOT_COMPLETE
    }

    /**
     * A trade whose charges are not recorded, or not all of them.
     *
     * @param stockName the stock's name on file (W-930); null while it has none
     */
    public record UnpricedTrade(String transactionId, String stockCode, LocalDate tradedOn, BrokerName brokerName, TransactionType side,
            String stockName) {
    }

    public static ExplainedRefusalException of(List<UnpricedTrade> trades, String message) {
        return new ExplainedRefusalException(message, new IntradayChargesRefusal(Reason.CHARGES_NOT_COMPLETE, trades));
    }
}
