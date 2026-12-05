package com.thiru.wealthlens.portfolio.entity;

import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.HeldTradeSource;
import com.thiru.wealthlens.portfolio.dto.enums.HeldTradeStatus;
import com.thiru.wealthlens.portfolio.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.shared.entity.helper.AuditColumns;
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
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * A trade not recorded, waiting for the owner (W-440e1, W-440e2; D-1063 C16): a broker-import row resembling a trade entered by
 * hand, a trade entered by hand resembling an imported one, or a later row of its file waiting behind one that does. It is recorded
 * through the flow that received it, from the request kept ({@code db/migration/portfolio/V17__held_trades.sql}).
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(schema = "portfolio", name = "held_trades")
@EntityListeners(AuditingEntityListener.class)
public class HeldTradeEntity {

    @Id
    private String id;

    @Column(name = "email", nullable = false)
    private String email;

    @Column(name = "status", nullable = false)
    @Enumerated(EnumType.STRING)
    private HeldTradeStatus status;

    @Column(name = "source", nullable = false)
    @Enumerated(EnumType.STRING)
    private HeldTradeSource source;

    @Column(name = "trade_flow", nullable = false)
    @Enumerated(EnumType.STRING)
    private TradeFlow tradeFlow;

    /** Why it is held, as the owner reads it. */
    @Column(name = "reason", nullable = false)
    private String reason;

    /** The transaction it resembles; none for a row waiting, or one V2 refused. */
    @Column(name = "resembles_id")
    private String resemblesId;

    /** The file it came in; none for a trade entered through V2 or V1. */
    @Column(name = "file_name")
    private String fileName;

    /** Its row in a broker's file, or its place among an upload's trades; none for a trade entered through V2 or V1. */
    @Column(name = "file_row")
    private Integer fileRow;

    /** None for a trade entered with no key of its own. */
    @Column(name = "idempotency_key")
    private String idempotencyKey;

    @Column(name = "stock_code", nullable = false)
    private String stockCode;

    @Column(name = "stock_name")
    private String stockName;

    @Column(name = "broker_name", nullable = false)
    @Enumerated(EnumType.STRING)
    private BrokerName brokerName;

    @Column(name = "account_holder", nullable = false)
    private String accountHolder;

    /** The holder's id in {@code portfolio.account_holders}; the name beside it is that holder's, copied (W-502a, D-1273). */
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

    /** UTC, as every stored time is: a broker-import row's place in its execution order; none for a trade entered by hand. */
    @Column(name = "executed_at")
    private LocalDateTime executedAt;

    /** The decimals the file rounds units to, for the fund sale's rounding allowance (D-1060); null when it does not round. */
    @Column(name = "unit_decimals")
    private Integer unitDecimals;

    /** The request it is recorded through, as received. */
    @Column(name = "asset_request_json", nullable = false)
    @Convert(converter = AssetRequestConverter.class)
    private AssetRequest assetRequest;

    @Embedded
    @Setter(value = AccessLevel.NONE)
    private AuditColumns auditMetadata = new AuditColumns();

    @PrePersist
    void assignIdIfAbsent() {
        if (this.id == null) {
            this.id = UUID.randomUUID().toString();
        }
    }
}
