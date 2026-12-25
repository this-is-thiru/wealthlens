package com.thiru.wealthlens.portfolio.trade.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.dto.OrderTimeQuantity;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.shared.dto.AssetEntityProtoType;
import com.thiru.wealthlens.shared.dto.TransactionEntityProtoType;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import com.thiru.wealthlens.shared.util.time.TLocalDate;
import com.thiru.wealthlens.shared.util.time.TLocalDateTime;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

@Getter
@Setter
@NoArgsConstructor
@ToString
public class AssetRequest implements AssetEntityProtoType, TransactionEntityProtoType {
    /**
     * The temporary row a redrive replays, set by the redrive itself; never read from a body, since it becomes the saved row's
     * id and a caller naming another user's transaction would replace it (W-385a, D-911).
     */
    @JsonIgnore
    private String tempTransactionId;

    /** Server-side only: stamped when resolving a pending trade with RECORD_CORRECTED naming a corporate action (W-540b2). */
    @JsonIgnore
    private CorporateActionType corporateActionType;

    @JsonIgnore
    private CorporateActionEntity corporateAction;

    /**
     * Optional. When supplied, two submissions bearing this key are the same submission and the
     * second returns the first's result without repeating the work.
     *
     * <p>Absent is fine and is the common case — a derived fingerprint covers it within a short
     * window. Supplying one is strictly better: it is exact, it has no window, and it lets two
     * genuinely identical trades submitted seconds apart both be accepted, which the fingerprint
     * fallback cannot distinguish from a retry.
     */
    private String idempotencyKey;
    private String email;
    private String stockCode;
    private String stockName;

    /**
     * Optional: the ISIN the trade was made under, checked against the registry's for the code on the trade day; absent, the
     * registry's is taken (W-522, D-1298 C1a). An FD or a policy names none.
     */
    private String isin;
    private String exchangeName;
    private BrokerName brokerName;
    private AssetType assetType;
    private Double price;
    private Double quantity;
    private TransactionType transactionType;
    /** The account holder the trade is for, by its id ({@code GET /account-holders}); none means the login's own (W-502a). */
    private String accountHolderId;

    /**
     * The holder's name, as the register spells it: set by the server from {@link #accountHolderId}, never read from a body, since
     * a typed name is what split one holder in two (W-502a, D-1273). The stored form keeps it ({@code StoredAssetRequest}).
     */
    @JsonIgnore
    private String accountHolder;

    private String orderId;

    /**
     * Delivery unless the client says otherwise. A rate card differs sharply by segment even for the
     * same scrip — intraday attracts STT on the sell side only and at a quarter the rate, and no
     * depository charge — so a trade priced in the wrong segment is wrong by more than a rounding.
     */
    private TradeSegment segment = TradeSegment.DELIVERY;

    /** Whether the trade is delivery or intraday (W-540j); null means delivery. */
    private TradeNature tradeNature;

    /** The broker's own product text as given (W-540g G3, W-540j); null when the route names none. */
    private String product;

    /**
     * What the client says the broker charged.
     *
     * <p>Accepted and stored. Where the engine priced a V2 buy, the computed total is what becomes the cost basis (AC-10) — but this figure is
     * still recorded, and it is the only one a trade the engine could not price has.
     */
    private double brokerCharges;
    private double miscCharges;
    private String comment;

    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT)
    private LocalDate maturityDate;

    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT)
    private LocalDate transactionDate;

    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_TIME_FORMAT)
    @JsonIgnore
    private LocalDateTime orderExecutionDateTime;

    private List<OrderTimeQuantity> orderTimeQuantities = new ArrayList<>();
    private String timezoneId = TLocalDate.TIME_ZONE_IST;

    /** A body naming its holder in words is refused rather than read, so it can never be taken for the login's own. */
    @JsonSetter("accountHolder")
    public void refuseAccountHolderName(String name) {
        throw new BadRequestException("A trade names its account holder by accountHolderId, not by name;"
                + " GET /api/v1/me/portfolio/account-holders lists them");
    }

    /** A body naming an account type is refused rather than read: the type no longer decides whose trade it is (W-505b C1a). */
    @JsonSetter("accountType")
    public void refuseAccountType(String type) {
        throw new BadRequestException("A trade belongs to the holder its accountHolderId names; the account type is no longer taken");
    }

    @Override
    @JsonIgnore
    public TransactionEntity asTransaction() {

        TransactionEntity transactionEntity = new TransactionEntity();
        transactionEntity.setEmail(email);
        transactionEntity.setStockCode(stockCode);
        transactionEntity.setStockName(stockName);
        transactionEntity.setIsin(isin);
        transactionEntity.setExchangeName(exchangeName);
        transactionEntity.setBrokerName(brokerName);
        transactionEntity.setPrice(price);
        transactionEntity.setQuantity(quantity);
        transactionEntity.setTotalValue(price * quantity);
        transactionEntity.setBrokerCharges(brokerCharges);
        transactionEntity.setMiscCharges(miscCharges);
        transactionEntity.setComment(comment);
        transactionEntity.setAssetType(assetType);
        transactionEntity.setMaturityDate(maturityDate);
        transactionEntity.setOrderId(orderId);
        transactionEntity.setOrderExecutionTime(orderExecutionDateTime());
        transactionEntity.setTimezoneId(timezoneId);
        transactionEntity.setAccountHolderId(accountHolderId);
        transactionEntity.setTransactionType(transactionType);
        transactionEntity.setTransactionDate(transactionDate);
        transactionEntity.setSegment(segment);
        transactionEntity.setTradeNature(tradeNature);
        transactionEntity.setProduct(product);
        if (tempTransactionId != null) {
            transactionEntity.setSourceTempTransactionId(tempTransactionId);
        }
        if (corporateActionType != null) {
            transactionEntity.setCorporateActionType(corporateActionType);
        }
        if (corporateAction != null) {
            transactionEntity.getCorporateActions().add(corporateAction);
        }
        return transactionEntity;
    }

    @Override
    @JsonIgnore
    public AssetEntity asAsset() {
        AssetEntity assetEntity = new AssetEntity();

        assetEntity.setStockCode(stockCode);
        assetEntity.setEmail(email);
        assetEntity.setExchangeName(exchangeName);
        assetEntity.setStockName(stockName);
        assetEntity.setIsin(isin);
        assetEntity.setBrokerName(brokerName);
        assetEntity.setPrice(price);
        assetEntity.setQuantity(quantity);
        assetEntity.setBrokerCharges(brokerCharges);
        assetEntity.setMiscCharges(miscCharges);
        assetEntity.setAssetType(assetType);
        assetEntity.setMaturityDate(maturityDate);
        assetEntity.setOrderId(orderId);
        assetEntity.setTransactionDate(transactionDate);
        assetEntity.setSegment(segment);
        assetEntity.setAccountHolderId(accountHolderId);
        assetEntity.setOrderTimeQuantities(orderTimeQuantities);
        assetEntity.setTransactionType(transactionType);
        assetEntity.setTimezoneId(timezoneId);
        assetEntity.setComment(comment);

        return assetEntity;
    }

    public LocalDateTime orderExecutionDateTime() {
        validateOrderExecutionDateTime();

        if (orderExecutionDateTime != null) {
            return TLocalDateTime.atUtc(orderExecutionDateTime, timezoneId);
        }
        return null;
    }

    private void validateOrderExecutionDateTime() {
        if (orderExecutionDateTime != null) {
            if (timezoneId == null) {
                throw new IllegalArgumentException("Timezone is required if orderExecutionDateTime is provided");
            }
        }
    }

}
