package com.thiru.wealthlens.portfolio.event.entity;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionLegKind;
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
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * One typed leg of a corporate action ({@code portfolio.corporate_action_legs}, W-540c2, V50).
 */
@Data
@NoArgsConstructor
@Entity
@Table(schema = "portfolio", name = "corporate_action_legs")
@EntityListeners(AuditingEntityListener.class)
public class CorporateActionLegEntity {

    @Id
    private String id;

    @Column(name = "corporate_action_id", nullable = false)
    private String corporateActionId;

    @Column(name = "leg_index", nullable = false)
    private int legIndex;

    @Column(name = "kind", nullable = false)
    @Enumerated(EnumType.STRING)
    private CorporateActionLegKind kind;

    @Column(name = "target_stock_code")
    private String targetStockCode;

    @Column(name = "target_stock_name")
    private String targetStockName;

    @Column(name = "target_isin")
    private String targetIsin;

    @Column(name = "ratio")
    private String ratio;

    @Column(name = "cost_share_percent")
    private BigDecimal costSharePercent;

    @Column(name = "credited_on")
    private LocalDate creditedOn;

    @Column(name = "cash_per_unit")
    private BigDecimal cashPerUnit;

    @Column(name = "face_value_to")
    private BigDecimal faceValueTo;

    @Column(name = "call_amount")
    private BigDecimal callAmount;

    @Column(name = "call_due_date")
    private LocalDate callDueDate;

    @Column(name = "lapse_date")
    private LocalDate lapseDate;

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
