package com.thiru.wealthlens.portfolio.profitloss.dto.analytics;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class AssetAllocationResponse {
    private AssetType assetType;
    private InstrumentKind instrumentKind;
    private Double investedValue;
    private Double currentValue;
    private Double percentage;
    /** Stocks of this kind some of whose shares have no known cost, so they are not in {@code investedValue} (W-709). */
    private List<String> unknownCostStocks;
    /** The names on file of {@code unknownCostStocks}, by stock code; one with no name is absent (W-845). */
    private Map<String, String> stockNames;
}
