package com.thiru.wealthlens.portfolio.trade.dto;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionDto;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.profitloss.dto.charges.ChargeNote;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionStatus;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import com.thiru.wealthlens.shared.util.time.TLocalDate;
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
public class TransactionResponse {

    /**
     * The trade's own id. Exposed because it is the key a caller needs to line a row up against
     * its charges, and because {@code TransactionEntity.id} is {@code @JsonIgnore} — so until now
     * a response could not be joined to anything at all.
     */
    private String transactionId;

    /**
     * An intraday row's day profit for its stock and broker, after the charges computed for it (W-617); null for a delivery trade and
     * for a day not squared off.
     */
    private Double intradayProfit;

    /** When the trade was voided (W-540k); null means live. A voided trade holds, sells and earns nothing. */
    private LocalDateTime voidedAt;

    private String email;
    private String stockCode;
    private String stockName;
    /** The ISIN as traded (W-522); none for an FD or a policy, and on trades recorded before W-522 until runbook §1.39 fills them. */
    private String isin;
    private String exchangeName;
    private BrokerName brokerName;
    private AssetType assetType;
    private double price;
    private Double quantity;
    private double totalValue;
    private TransactionType transactionType;
    private String orderId;
    private LocalDateTime orderExecutionTime;
    private String timezoneId = TLocalDate.TIME_ZONE_IST;
    private String accountHolder;
    private String accountHolderId;
    private double brokerCharges;
    private double miscCharges;
    private String comment;
    private CorporateActionType corporateActionType;

    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT)
    private LocalDate maturityDate;

    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT)
    private LocalDate transactionDate;

    List<CorporateActionDto> corporateActions = new ArrayList<>();
    private String sourceTempTransactionId;
    private TradeSegment segment;
    /** {@code TEMPORARY} while a corporate action holds the trade back, {@code PROCESSED} once applied. */
    private TransactionStatus status;

    /**
     * What the engine charged for this trade, line by line.
     *
     * <p>Null when no charge was ever recorded — a V1 trade, or one made before the engine was
     * switched on, which ADR-32 settles will never be re-driven. A zero would read as "charged
     * nothing", which is a different and sometimes correct fact.
     */
    private ChargeNote charges;
}
