package com.thiru.wealthlens.portfolio.holding.entity;

import com.thiru.wealthlens.portfolio.importing.dto.BrokerImportPeriod.Source;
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
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/** The coverage reported by one successful broker upload. Auditing records the import time in {@code created_at}. */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(schema = "portfolio", name = "covered_periods")
@EntityListeners(AuditingEntityListener.class)
public class CoveredPeriodEntity {

    @Id
    private String id;

    @Column(name = "email", nullable = false)
    private String email;

    @Column(name = "broker_name", nullable = false)
    @Enumerated(EnumType.STRING)
    private BrokerName brokerName;

    @Column(name = "account_holder_id", nullable = false)
    private String accountHolderId;

    @Column(name = "covers_from", nullable = false)
    private LocalDate coversFrom;

    @Column(name = "covers_to", nullable = false)
    private LocalDate coversTo;

    @Column(name = "period_source", nullable = false)
    @Enumerated(EnumType.STRING)
    private Source periodSource;

    @Column(name = "file_name", nullable = false)
    private String fileName;

    @Embedded
    @Setter(AccessLevel.NONE)
    private AuditColumns auditMetadata = new AuditColumns();

    @PrePersist
    void assignIdIfAbsent() {
        if (id == null) {
            id = UUID.randomUUID().toString();
        }
    }
}
