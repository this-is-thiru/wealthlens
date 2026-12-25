package com.thiru.wealthlens.portfolio.trade.entity;

import com.thiru.wealthlens.portfolio.trade.dto.enums.AmendmentKind;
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
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * One correction of a trade, append-only (W-540k K1): the kind, the fields before and after as JSON, the reason, who and when.
 * Never updated or deleted, except by erasure.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(schema = "portfolio", name = "trade_amendments")
@EntityListeners(AuditingEntityListener.class)
public class TradeAmendmentEntity {

    @Id
    private String id;

    @Column(name = "email", nullable = false)
    private String email;

    @Column(name = "transaction_id", nullable = false)
    private String transactionId;

    @Column(name = "kind", nullable = false)
    @Enumerated(EnumType.STRING)
    private AmendmentKind kind;

    @Column(name = "before_json", nullable = false)
    private String beforeJson;

    @Column(name = "after_json", nullable = false)
    private String afterJson;

    @Column(name = "reason", nullable = false)
    private String reason;

    @Column(name = "request_id")
    private String requestId;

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
