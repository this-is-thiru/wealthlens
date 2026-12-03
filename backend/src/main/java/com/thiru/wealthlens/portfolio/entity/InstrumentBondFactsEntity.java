package com.thiru.wealthlens.portfolio.entity;

import com.thiru.wealthlens.portfolio.dto.BondFacts;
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
 * One bond or debenture's facts (W-437c, D-1088); unique on stock code ({@code db/migration/portfolio/V20__instrument_bond_facts.sql}).
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(schema = "portfolio", name = "instrument_bond_facts")
@EntityListeners(AuditingEntityListener.class)
public class InstrumentBondFactsEntity {

    @Id
    private String id;

    @Column(name = "stock_code", nullable = false)
    private String stockCode;

    @Column(name = "listed", nullable = false)
    private boolean listed;

    @Column(name = "market_linked", nullable = false)
    private boolean marketLinked;

    @Embedded
    @Setter(value = AccessLevel.NONE)
    private AuditColumns auditMetadata = new AuditColumns();

    public BondFacts facts() {
        return new BondFacts(listed, marketLinked);
    }

    @PrePersist
    void assignIdIfAbsent() {
        if (this.id == null) {
            this.id = UUID.randomUUID().toString();
        }
    }
}
