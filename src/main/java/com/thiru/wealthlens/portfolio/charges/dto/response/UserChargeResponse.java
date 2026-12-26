package com.thiru.wealthlens.portfolio.charges.dto.response;

import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeLine;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentLabel;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** What one trade was charged, as its user or the owner reads it (W-358c2, D-857). */
public record UserChargeResponse(String email, String accountHolderId, String accountHolder, BrokerName brokerName, AssetType assetType, TradeSegment segment, String exchange, String stockCode, String stockName, InstrumentKind instrumentKind, String transactionId, String orderId, ChargeEvent event, LocalDate transactionDate, LocalDateTime computedOn, ChargeResolution resolution, String scheduleId, String scheduleCode, String statutoryScheduleId, String statutoryScheduleCode, String instrumentId, double turnover, double quantity, List<ChargeLine> lines, Map<String, Double> amountByCode, double totalCharges) {

    /**
     * The charge, its holder named by {@code holderNames} (id to name, {@code AccountHolders.names}): the register keeps the name (W-502b);
     * and its stock by {@code labels} (code to name and kind, {@code InstrumentService.labelsOf}), null where nobody has named it (W-769).
     */
    public static UserChargeResponse from(UserChargeEntity entity, Map<String, String> holderNames, Map<String, InstrumentLabel> labels) {
        Optional<InstrumentLabel> label = Optional.ofNullable(labels.get(entity.getStockCode()));
        return new UserChargeResponse(entity.getEmail(), entity.getAccountHolderId(), holderNames.get(entity.getAccountHolderId()), entity.getBrokerName(), entity.getAssetType(), entity.getSegment(), entity.getExchange(), entity.getStockCode(), label.map(InstrumentLabel::name).orElse(null), label.map(InstrumentLabel::kind).orElse(null), entity.getTransactionId(), entity.getOrderId(), entity.getEvent(), entity.getTransactionDate(), entity.getComputedOn(), entity.getResolution(), entity.getScheduleId(), entity.getScheduleCode(), entity.getStatutoryScheduleId(), entity.getStatutoryScheduleCode(), entity.getInstrumentId(), entity.getTurnover(), entity.getQuantity(), entity.getLines(), entity.getAmountByCode(), entity.getTotalCharges());
    }
}
