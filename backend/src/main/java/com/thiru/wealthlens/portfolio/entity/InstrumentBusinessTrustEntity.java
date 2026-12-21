package com.thiru.wealthlens.portfolio.entity;

import com.thiru.wealthlens.portfolio.dto.enums.BusinessTrustKind;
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
 * One business-trust unit's registered kind (REIT or InvIT), unique on stock code (W-600, D-1501;
 * {@code db/migration/portfolio/V72__instrument_business_trusts.sql}).
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(schema = "portfolio", name = "instrument_business_trusts")
@EntityListeners(AuditingEntityListener.class)
public class InstrumentBusinessTrustEntity {

    @Id
    private String id;

    @Column(name = "stock_code", nullable = false)
    private String stockCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false)
    private BusinessTrustKind kind;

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
