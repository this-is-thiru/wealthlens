package com.thiru.wealthlens.portfolio.dto.context;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import java.time.LocalDate;
import java.util.List;

public record ProfitLossContext(
        String transactionId,
        double quantity,
        LocalDate date,
        double price,
        String stockCode,
        BrokerName brokerName,
        String exchangeName,
        AssetType assetType,
        TransactionType transactionType,
        CorporateActionType actionType,
        String accountHolderId,
        List<BuyContext> buyContexts,
        TradeSegment segment
) {

    /** Never null to a caller: an unset segment reads as delivery. */
    @Override
    public TradeSegment segment() {
        return segment == null ? TradeSegment.DELIVERY : segment;
    }
}
