package com.thiru.wealthlens.portfolio.trade.dto.context;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import java.time.LocalDate;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor(staticName = "from")
public class AssetContext {
	private String name;
	private double price;
	private double quantity;
	private LocalDate transactionDate;
	private AssetType assetType;
	private TradeSegment segment;
	private double brokerCharges;
	private double miscCharges;
}
