package com.thiru.wealthlens.portfolio.holding.entity;

import com.thiru.wealthlens.shared.entity.helper.AuditColumns;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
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
 * One account holder a login trades for (W-502a, D-1273): every trade, lot, import start, charge account and tax profile names
 * its holder by this row's id, never by a typed name, so a name spelt twice cannot split a holding. A login's own account is
 * the row marked {@code own}, made by the server on first use. Two holders of a login never share a name ignoring case and
 * spacing ({@code db/migration/portfolio/V35__account_holders.sql}).
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(schema = "portfolio", name = "account_holders")
@EntityListeners(AuditingEntityListener.class)
public class AccountHolderEntity {

    @Id
    private String id;

    @Column(name = "email", nullable = false)
    private String email;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "own", nullable = false)
    private boolean own;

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
