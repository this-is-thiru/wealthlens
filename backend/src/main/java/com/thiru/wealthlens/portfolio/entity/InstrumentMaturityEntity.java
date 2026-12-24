package com.thiru.wealthlens.portfolio.entity;

import com.thiru.wealthlens.shared.entity.helper.AuditColumns;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/** The day one instrument matures, unique on stock code (W-540q12, D-1628; {@code db/migration/portfolio/V74__instrument_maturities.sql}). */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(schema = "portfolio", name = "instrument_maturities")
@EntityListeners(AuditingEntityListener.class)
public class InstrumentMaturityEntity {

    @Id
    private String id;

    @Column(name = "stock_code", nullable = false)
    private String stockCode;

    @Column(name = "matures_on", nullable = false)
    private LocalDate maturesOn;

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
