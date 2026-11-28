package com.thiru.wealthlens.portfolio.entity;

import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.HeldTradeStatus;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.shared.dto.enums.AccountType;
import com.thiru.wealthlens.shared.entity.helper.AuditColumns;
import jakarta.persistence.Column;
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
 * A broker-import row not recorded, waiting for the owner (W-440e1, D-1063 C16): it resembles a trade entered by hand, or waits
 * behind one that does. Its columns are the V2 request it is recorded through ({@code db/migration/portfolio/V17__held_trades.sql}).
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(name = "held_trades")
@EntityListeners(AuditingEntityListener.class)
public class HeldTradeEntity {

    @Id
    private String id;

    @Column(name = "email", nullable = false)
    private String email;

    @Column(name = "status", nullable = false)
    @Enumerated(EnumType.STRING)
    private HeldTradeStatus status;

    /** Why it is held, as the owner reads it. */
    @Column(name = "reason", nullable = false)
    private String reason;

    /** The transaction it resembles; none for a row waiting, or one V2 refused. */
    @Column(name = "resembles_id")
    private String resemblesId;

    @Column(name = "file_name")
    private String fileName;

    @Column(name = "file_row", nullable = false)
    private int fileRow;

    @Column(name = "idempotency_key", nullable = false)
    private String idempotencyKey;

    @Column(name = "stock_code", nullable = false)
    private String stockCode;

    @Column(name = "stock_name")
    private String stockName;

    @Column(name = "exchange_name")
    private String exchangeName;

    @Column(name = "broker_name", nullable = false)
    @Enumerated(EnumType.STRING)
    private BrokerName brokerName;

    @Column(name = "account_holder", nullable = false)
    private String accountHolder;

    @Column(name = "account_type")
    @Enumerated(EnumType.STRING)
    private AccountType accountType;

    @Column(name = "asset_type", nullable = false)
    @Enumerated(EnumType.STRING)
    private AssetType assetType;

    @Column(name = "transaction_type", nullable = false)
    @Enumerated(EnumType.STRING)
    private TransactionType transactionType;

    @Column(name = "quantity", nullable = false)
    private double quantity;

    @Column(name = "price", nullable = false)
    private double price;

    @Column(name = "transaction_date", nullable = false)
    private LocalDate transactionDate;

    @Column(name = "order_id")
    private String orderId;

    /** UTC, as every stored time is; the row's place in the import's execution order. */
    @Column(name = "executed_at", nullable = false)
    private LocalDateTime executedAt;

    /** The decimals the file rounds units to, for the fund sale's rounding allowance (D-1060); null when it does not round. */
    @Column(name = "unit_decimals")
    private Integer unitDecimals;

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
