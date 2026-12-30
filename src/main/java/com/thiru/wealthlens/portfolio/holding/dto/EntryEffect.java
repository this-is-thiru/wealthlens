package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.util.List;

/**
 * What recording or removing a movement or a custody transfer changes (W-731): only the holdings and the years that differ.
 *
 * @param holdings the shares held of a stock at a broker, by account holder, since a gift changes two
 * @param years the financial years whose realised gain differs
 */
public record EntryEffect(List<HeldQuantity> holdings, List<YearGain> years) {

    /**
     * @param stockName the stock's name on file (W-922); null while it has none
     * @param instrumentKind what the stock is, as on file now (W-922); null while its kind is not on file
     * @param accountHolderName the name the account holder goes by now (W-922)
     */
    public record HeldQuantity(String stockCode, BrokerName brokerName, String accountHolderId, double quantityBefore,
            double quantityAfter, String stockName, InstrumentKind instrumentKind, String accountHolderName) {
    }

    public record YearGain(String financialYear, double realisedGainBefore, double realisedGainAfter) {
    }
}
