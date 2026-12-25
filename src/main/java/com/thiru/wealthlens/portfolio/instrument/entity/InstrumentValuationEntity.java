package com.thiru.wealthlens.portfolio.instrument.entity;

import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentValuation;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentValuation.Basis;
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
import java.util.Optional;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/** One recorded valuation per stock and observation date. */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(schema = "portfolio", name = "instrument_valuations")
@EntityListeners(AuditingEntityListener.class)
public class InstrumentValuationEntity {

    @Id
    private String id;

    @Column(name = "stock_code", nullable = false)
    private String stockCode;

    @Column(name = "valued_on", nullable = false)
    private LocalDate valuedOn;

    @Column(name = "value_per_unit_rupees")
    private BigDecimal valuePerUnitRupees;

    @Enumerated(EnumType.STRING)
    @Column(name = "basis", nullable = false)
    private Basis basis;

    @Column(name = "exchange")
    private String exchange;

    @Column(name = "quoted_on")
    private LocalDate quotedOn;

    @Embedded
    @Setter(AccessLevel.NONE)
    private AuditColumns auditMetadata = new AuditColumns();

    public InstrumentValuation valuation() {
        return new InstrumentValuation(stockCode, valuedOn, valuePerUnitRupees, basis,
                Optional.ofNullable(exchange), Optional.ofNullable(quotedOn));
    }

    @PrePersist
    void assignIdIfAbsent() {
        if (id == null) {
            id = UUID.randomUUID().toString();
        }
    }
}
