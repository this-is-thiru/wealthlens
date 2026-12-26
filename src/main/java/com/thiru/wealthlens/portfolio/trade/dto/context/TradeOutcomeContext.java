package com.thiru.wealthlens.portfolio.trade.dto.context;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.holding.dto.enums.PreviousOwnerAcquisition;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import lombok.*;

@Data
@Getter
@Setter
@NoArgsConstructor
@ToString
@AllArgsConstructor
@Builder
public class TradeOutcomeContext {

    // Identity fields
    private String email;
    private String stockCode;
    private String stockName;
    private String isin;
    private String exchangeName;
    private BrokerName brokerName;
    private AssetType assetType;
    private String accountHolderId;

    // Buy side
    private double originalBuyPrice;
    private double corporateActionAdjustedBuyPrice;
    private Double buyQuantity;
    private LocalDate buyDate;
    private double buyBrokerCharges;
    private double buyMiscCharges;

    // Sell side
    private double sellPrice;
    private Double sellQuantity;
    private LocalDate sellDate;
    private double sellBrokerCharges;
    private double sellMiscCharges;

    // Computed fields
    private double totalBuyValue;
    private double totalSellValue;
    private double netProfit;
    private double profitPercentage;
    private Long holdingPeriodDays;
    private TradeSegment segment;
    private Map<String, Double> buyChargeBreakup;
    private Map<String, Double> sellChargeBreakup;
    private String financialYear;

    // Linkage fields
    private String sourceSellTransactionId;
    private String sourceBuyLotId;

    private String sourceBuyEntryId;

    // CA tracking
    private Boolean corporateActionDerived;
    private List<CorporateActionEntity> appliedCorporateActions;
    private AcquisitionMode acquisitionMode;
    private CorporateActionType acquisitionCorporateAction;
    private CorporateActionType disposalCorporateAction;

    // Venue per side (W-088j2b)
    private String buyExchangeName;
    private TradeSegment buySegment;
    private String sellExchangeName;
    private TradeSegment sellSegment;

    // The lot's maturity, as its buy recorded it (W-437b)
    private LocalDate maturityDate;

    // What the row's cost and acquisition date rest on (W-586c)
    @Builder.Default
    private CostEvidence costEvidence = CostEvidence.COMPLETE;
    @Builder.Default
    private AcquisitionDateBound acquisitionDateBound = AcquisitionDateBound.EXACT;
    private PreviousOwnerAcquisition previousOwnerAcquisition;
}
