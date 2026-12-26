package com.thiru.wealthlens.portfolio.holding.entity;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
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
 * One own-account transfer of a security between two brokers of the same holder (W-525a). Its lots hold the source and
 * destination lot links and copied lot facts; undoing marks it voided and restores the source lots.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(schema = "portfolio", name = "custody_transfers")
@EntityListeners(AuditingEntityListener.class)
public class CustodyTransferEntity {

    @Id
    private String id;

    @Column(name = "email", nullable = false)
    private String email;

    @Column(name = "account_holder_id", nullable = false)
    private String accountHolderId;

    @Column(name = "from_broker", nullable = false)
    @Enumerated(EnumType.STRING)
    private BrokerName fromBroker;

    @Column(name = "to_broker", nullable = false)
    @Enumerated(EnumType.STRING)
    private BrokerName toBroker;

    @Column(name = "asset_type", nullable = false)
    @Enumerated(EnumType.STRING)
    private AssetType assetType;

    @Column(name = "stock_code", nullable = false)
    private String stockCode;

    @Column(name = "stock_name")
    private String stockName;

    @Column(name = "isin")
    private String isin;

    @Column(name = "quantity", nullable = false)
    private double quantity;

    @Column(name = "transfer_date", nullable = false)
    private LocalDate transferDate;

    @Column(name = "dp_charge", nullable = false)
    private double dpCharge;

    @Column(name = "notes")
    private String notes;

    @Column(name = "voided", nullable = false)
    private boolean voided;

    /** When it was voided; null for one that is not, or that was voided before W-730. */
    @Column(name = "voided_at")
    private LocalDateTime voidedAt;

    /** Why, in its owner's words; null where none were given, as when the app replaced an opening. */
    @Column(name = "void_reason")
    private String voidReason;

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
