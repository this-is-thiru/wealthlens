package com.thiru.wealthlens.portfolio.event.entity;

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
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * Ledger row recording that a specific {@link CorporateActionEntity} was applied for a user, broker, and (when lots existed)
 * account holder (W-540c1, C4; {@code db/migration/corporate/V49__applied_corporate_actions.sql}).
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Entity
@Table(schema = "portfolio", name = "applied_corporate_actions")
@EntityListeners(AuditingEntityListener.class)
public class AppliedCorporateActionEntity {

    @Id
    private String id;

    @Column(name = "corporate_action_id", nullable = false)
    private String corporateActionId;

    @Column(name = "email", nullable = false)
    private String email;

    @Column(name = "stock_code", nullable = false)
    private String stockCode;

    @Column(name = "broker_name", nullable = false)
    @Enumerated(EnumType.STRING)
    private BrokerName brokerName;

    @Column(name = "account_holder_id")
    private String accountHolderId;

    @Column(name = "applied_at", nullable = false)
    private LocalDateTime appliedAt;

    @Embedded
    @Setter(value = AccessLevel.NONE)
    @Builder.Default
    private AuditColumns auditMetadata = new AuditColumns();

    @PrePersist
    void assignIdIfAbsent() {
        if (this.id == null) {
            this.id = UUID.randomUUID().toString();
        }
    }
}
