package com.thiru.wealthlens.portfolio.entity;

import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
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

/**
 * The first trade date a user's imports from one broker, for one account holder, may carry (W-440c1, D-1057 C8a): earlier trades
 * were entered by hand. Unique per user, broker and holder ({@code db/migration/portfolio/V16__broker_import_starts.sql}).
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(schema = "portfolio", name = "broker_import_starts")
@EntityListeners(AuditingEntityListener.class)
public class BrokerImportStartEntity {

    @Id
    private String id;

    @Column(name = "email", nullable = false)
    private String email;

    @Column(name = "broker_name", nullable = false)
    @Enumerated(EnumType.STRING)
    private BrokerName brokerName;

    @Column(name = "account_holder", nullable = false)
    private String accountHolder;

    /** The holder's id in {@code portfolio.account_holders}; the name beside it is that holder's, copied (W-502a, D-1273). */
    @Column(name = "account_holder_id", nullable = false)
    private String accountHolderId;

    @Column(name = "starts_on", nullable = false)
    private LocalDate startsOn;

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
