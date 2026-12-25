package com.thiru.wealthlens.portfolio.holding.entity;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.entity.StringDoubleMapConverter;
import com.thiru.wealthlens.shared.entity.helper.AuditColumns;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * One holding key a rebuild changed, with the before and after (W-540d2b, W-540d Q2 a). Written only by
 * {@code HoldingRebuild}, inside the same transaction as the write it describes, so a correction can never survive a rolled-back
 * rebuild. The realised gains are per financial year, each a {@code Map<label, netProfit>} over the key's outcome rows.
 *
 * <p>{@code created_by}/{@code created_at} (the audit columns) are the who and when: {@code SecurityAuditorAware} fills them
 * from the authenticated caller. Stored as {@code portfolio.holding_corrections} (V51).
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(schema = "portfolio", name = "holding_corrections")
@EntityListeners(AuditingEntityListener.class)
public class HoldingCorrectionEntity {

    @Id
    private String id;

    @Column(name = "email", nullable = false)
    private String email;

    /** The holder's id in {@code portfolio.account_holders} (W-502a). */
    @Column(name = "account_holder_id", nullable = false)
    private String accountHolderId;

    @Column(name = "stock_code", nullable = false)
    private String stockCode;

    @Column(name = "broker_name", nullable = false)
    @Enumerated(EnumType.STRING)
    private BrokerName brokerName;

    /** The date the key's replay covered from: its earliest entry, so a later from-date would be a partial rebuild (W-540d2c). */
    @Column(name = "from_date", nullable = false)
    private LocalDate fromDate;

    @Column(name = "quantity_before", nullable = false)
    private double quantityBefore;

    @Column(name = "quantity_after", nullable = false)
    private double quantityAfter;

    @Column(name = "realised_gain_before_json", nullable = false)
    @Convert(converter = StringDoubleMapConverter.class)
    private Map<String, Double> realisedGainBefore = new LinkedHashMap<>();

    @Column(name = "realised_gain_after_json", nullable = false)
    @Convert(converter = StringDoubleMapConverter.class)
    private Map<String, Double> realisedGainAfter = new LinkedHashMap<>();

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
