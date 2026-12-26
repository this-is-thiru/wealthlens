package com.thiru.wealthlens.portfolio.instrument.entity;

import com.thiru.wealthlens.portfolio.instrument.dto.BondFacts;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.Underlying;
import com.thiru.wealthlens.shared.entity.helper.AuditColumns;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * One stock, fund or bond, under the code the app keeps its trades by (W-650, D-1631; {@code db/migration/portfolio/V75__instruments.sql}).
 * Its ISINs and what exchanges and brokers call it are its {@link InstrumentAliasEntity} rows.
 */
@Data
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

    @Column(name = "asset_type", nullable = false)
    @Enumerated(EnumType.STRING)
    private AssetType assetType;

    /** Null for a deposit or a policy alone, which have none (W-782). */
    @Column(name = "kind")
    @Enumerated(EnumType.STRING)
    private InstrumentKind kind;

    /** What a fund or an exchange-traded fund invests in, in its list's own words (NSE's "COMMODITY", AMFI's "Index Funds - Debt Funds"). */
    @Column(name = "category")
    private String category;

    /** What a fund or an exchange-traded fund holds, as the owner confirmed it; null for one not yet asked, and for every other kind (W-784). */
    @Column(name = "fund_underlying")
    @Enumerated(EnumType.STRING)
    private Underlying fundUnderlying;

    /** Whether a bond is listed in a recognised stock exchange in India; null for one whose facts nobody has stated, as for every other kind. */
    @Column(name = "listed")
    private Boolean listed;

    /** Whether a bond is a market-linked debenture; stated with {@link #listed}. */
    @Column(name = "market_linked")
    private Boolean marketLinked;

    /** The day a bond or gold bond matures: the bond's, not one buy's (D-1628). */
    @Column(name = "matures_on")
    private LocalDate maturesOn;

    /** When the owner confirmed the name and kind; null until then. */
    @Column(name = "confirmed_at")
    private LocalDateTime confirmedAt;

    @Embedded
    @Setter(value = AccessLevel.NONE)
    private AuditColumns auditMetadata = new AuditColumns();

    /** A code with nothing known of it yet. */
    public static InstrumentEntity of(String stockCode) {
        InstrumentEntity instrument = new InstrumentEntity();
        instrument.setStockCode(stockCode);
        return instrument;
    }

    /** What the instrument is, and so the type its trades are of. */
    public void is(InstrumentKind stated) {
        this.kind = stated;
        this.assetType = stated.assetType();
    }

    /** What money put in it is in; empty for a fund nobody has asked about yet. */
    public Optional<Underlying> underlying() {
        if (kind != null) {
            return kind.underlying().or(() -> Optional.ofNullable(fundUnderlying));
        }
        return switch (assetType) {
            case FD -> Optional.of(Underlying.DEPOSIT);
            case INSURANCE -> Optional.of(Underlying.INSURANCE);
            case EQUITY, MUTUAL_FUND, BOND, GOLD_BOND, LAND_OR_BUILDING -> Optional.empty();
        };
    }

    public Optional<BondFacts> bondFacts() {
        return listed == null ? Optional.empty() : Optional.of(new BondFacts(listed, marketLinked));
    }

    public void setBondFacts(BondFacts facts) {
        this.listed = facts.listed();
        this.marketLinked = facts.marketLinked();
    }
}
