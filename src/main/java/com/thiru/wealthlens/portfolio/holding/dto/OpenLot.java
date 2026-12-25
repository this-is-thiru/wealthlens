package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.modulith.NamedInterface;

/**
 * One lot still held, as other modules see it: facts of the lot, never the stored row (W-693).
 *
 * @param exchangeName where it was bought; empty where the trade named none
 * @param brokerName the broker it is held with; empty where none is recorded
 * @param holderName the account holder's name; empty where the holder is no longer on file
 */
@NamedInterface(name = "holdings", propagate = false)
public record OpenLot(String stockCode, AssetType assetType, double quantity, LocalDate acquiredOn, Optional<String> exchangeName,
        Optional<BrokerName> brokerName, Optional<String> holderName) {
}
