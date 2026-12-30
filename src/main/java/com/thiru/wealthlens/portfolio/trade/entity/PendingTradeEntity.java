package com.thiru.wealthlens.portfolio.trade.entity;

import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.HeldTradeSource;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeResolution;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSettlement;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.shared.entity.helper.AuditColumns;
import com.thiru.wealthlens.shared.entity.query.SearchableField;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * One store for every trade not recorded immediately (W-540b1, C1): rows held for the owner's answer and rows waiting for a
 * corporate action ({@code db/migration/portfolio/V48__pending_trades.sql}).
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(schema = "portfolio", name = "pending_trades")
@EntityListeners(AuditingEntityListener.class)
public class PendingTradeEntity {

    @Id
    private String id;

    @Column(name = "email", nullable = false)
    private String email;

    @Column(name = "status", nullable = false)
    @Enumerated(EnumType.STRING)
    private PendingTradeStatus status;

    @Column(name = "reason_code", nullable = false)
    @Enumerated(EnumType.STRING)
    private PendingReasonCode reasonCode;

    @Column(name = "reason", nullable = false)
    private String reason;

    /** The shares held on the day of a sale found short of them; null for every other row and one held before V83 (W-737). */
    @Column(name = "held_quantity")
    private Double heldQuantity;

    /** The first day of the dates no file covers, whose missing trades leave the sale short; null when no dates are missing. */
    @Column(name = "missing_from")
    private LocalDate missingFrom;

    /** The last day of those dates. */
    @Column(name = "missing_to")
    private LocalDate missingTo;

    @Column(name = "resembles_id")
    private String resemblesId;

    @Column(name = "group_id")
    private String groupId;

    @Column(name = "source", nullable = false)
    @Enumerated(EnumType.STRING)
    private HeldTradeSource source;

    @Column(name = "trade_flow", nullable = false)
    @Enumerated(EnumType.STRING)
    private TradeFlow tradeFlow;

    @Column(name = "file_name")
    private String fileName;

    @Column(name = "file_row")
    private Integer fileRow;

    @Column(name = "idempotency_key")
    private String idempotencyKey;

    @Column(name = "stock_code", nullable = false)
    private String stockCode;

    /** The alias kind of an unresolved instrument, until an alias is registered and the row releases (W-596 C2). */
    @Column(name = "instrument_kind")
    @Enumerated(EnumType.STRING)
    private InstrumentAliasKind instrumentKind;

    /** Why shares came in without a trade, such as an allotment; null for a trade (W-650d). */
    @Column(name = "movement_reason")
    @Enumerated(EnumType.STRING)
    private MovementReasonCode movementReason;

    /** How the file said the trade was settled, while its instrument is unknown; null for every other row (W-650d). */
    @Column(name = "settlement")
    @Enumerated(EnumType.STRING)
    private TradeSettlement settlement;

    @Column(name = "stock_name")
    private String stockName;

    @Column(name = "asset_type")
    @Enumerated(EnumType.STRING)
    private AssetType assetType;

    @Column(name = "broker_name", nullable = false)
    @Enumerated(EnumType.STRING)
    private BrokerName brokerName;

    @Column(name = "account_holder_id", nullable = false)
    private String accountHolderId;

    @Column(name = "transaction_type", nullable = false)
    @Enumerated(EnumType.STRING)
    private TransactionType transactionType;

    @Column(name = "quantity", nullable = false)
    private double quantity;

    @Column(name = "price", nullable = false)
    private double price;

    @Column(name = "transaction_date", nullable = false)
    private LocalDate transactionDate;

    @Column(name = "executed_at")
    private LocalDateTime executedAt;

    @Column(name = "unit_decimals")
    private Integer unitDecimals;

    /** Whether the row is delivery or intraday (W-540j); null means stored before W-540j and read as delivery. */
    @Column(name = "trade_nature")
    @Enumerated(EnumType.STRING)
    private TradeNature tradeNature;

    /** The broker's own product text as given (W-540g G3, W-540j). */
    @Column(name = "product")
    private String product;

    @Column(name = "asset_request_json")
    @Convert(converter = AssetRequestConverter.class)
    private AssetRequest assetRequest;

    @Column(name = "resolution")
    @Enumerated(EnumType.STRING)
    private PendingTradeResolution resolution;

    @Column(name = "resolved_by")
    private String resolvedBy;

    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;

    @Column(name = "resolution_note")
    private String resolutionNote;

    @Column(name = "resolution_corrections_json")
    private String resolutionCorrectionsJson;

    @Embedded
    @Setter(value = AccessLevel.NONE)
    private AuditColumns auditMetadata = new AuditColumns();

    /** The fields a search may filter on, by the name it uses (W-912). */
    public static final Map<String, SearchableField> SEARCHABLE_FIELDS = Map.of(
            "status", SearchableField.constant("status", PendingTradeStatus.class),
            "reason_code", SearchableField.constant("reasonCode", PendingReasonCode.class),
            "stock_code", SearchableField.text("stockCode"),
            "stock_name", SearchableField.text("stockName"),
            "broker_name", SearchableField.constant("brokerName", BrokerName.class),
            "account_holder_id", SearchableField.text("accountHolderId"),
            "transaction_type", SearchableField.constant("transactionType", TransactionType.class),
            "transaction_date", SearchableField.date("transactionDate"));

    @PrePersist
    void assignIdIfAbsent() {
        if (this.id == null) {
            this.id = UUID.randomUUID().toString();
        }
    }
}
