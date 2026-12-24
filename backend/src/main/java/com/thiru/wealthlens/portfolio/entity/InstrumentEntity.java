package com.thiru.wealthlens.portfolio.entity;

import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.InstrumentKind;
import com.thiru.wealthlens.shared.entity.helper.AuditColumns;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * One stock, fund or bond, under the code the app keeps its trades by (W-650, D-1631; {@code db/migration/portfolio/V75__instruments.sql}).
 * Its ISINs and what exchanges and brokers call it are its {@link InstrumentAliasEntity} rows.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(schema = "portfolio", name = "instruments")
@EntityListeners(AuditingEntityListener.class)
public class InstrumentEntity {

    @Id
    @Column(name = "stock_code")
    private String stockCode;

    /** Null until a trade or the owner has named it. */
    @Column(name = "name")
    private String name;

    /** Null while only its identifiers are registered and nothing says what it is. */
    @Column(name = "asset_type")
    @Enumerated(EnumType.STRING)
    private AssetType assetType;

    /** Null where the stored trades do not tell it: a share, an exchange-traded fund and a trust all trade as {@code EQUITY}. */
    @Column(name = "kind")
    @Enumerated(EnumType.STRING)
    private InstrumentKind kind;

    /** What a fund or an exchange-traded fund invests in, in its list's own words (NSE's "COMMODITY", AMFI's "Index Funds - Debt Funds"). */
    @Column(name = "category")
    private String category;

    /** When the owner confirmed the name and kind; null until then. */
    @Column(name = "confirmed_at")
    private LocalDateTime confirmedAt;

    @Embedded
    @Setter(value = AccessLevel.NONE)
    private AuditColumns auditMetadata = new AuditColumns();
}
