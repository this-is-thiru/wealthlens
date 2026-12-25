package com.thiru.wealthlens.portfolio.instrument.entity;

import com.thiru.wealthlens.portfolio.instrument.dto.FundShares;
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
 * One fund's holdings shares for one tax year (W-437a, D-1073), in basis points; unique on stock code and tax year
 * ({@code db/migration/portfolio/V18__instrument_fund_shares.sql}).
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(schema = "portfolio", name = "instrument_fund_shares")
@EntityListeners(AuditingEntityListener.class)
public class InstrumentFundSharesEntity {

    @Id
    private String id;

    @Column(name = "stock_code", nullable = false)
    private String stockCode;

    @Column(name = "tax_year", nullable = false)
    private String taxYear;

    @Column(name = "listed_equity_basis_points", nullable = false)
    private int listedEquityBasisPoints;

    @Column(name = "debt_and_money_market_basis_points", nullable = false)
    private int debtAndMoneyMarketBasisPoints;

    @Column(name = "exchange_traded_fund_units_basis_points", nullable = false)
    private int exchangeTradedFundUnitsBasisPoints;

    @Column(name = "exchange_traded_fund_equity_basis_points", nullable = false)
    private int exchangeTradedFundEquityBasisPoints;

    @Column(name = "debt_fund_units_basis_points", nullable = false)
    private int debtFundUnitsBasisPoints;

    @Embedded
    @Setter(value = AccessLevel.NONE)
    private AuditColumns auditMetadata = new AuditColumns();

    public FundShares shares() {
        return new FundShares(listedEquityBasisPoints, debtAndMoneyMarketBasisPoints, exchangeTradedFundUnitsBasisPoints,
                exchangeTradedFundEquityBasisPoints, debtFundUnitsBasisPoints);
    }

    @PrePersist
    void assignIdIfAbsent() {
        if (this.id == null) {
            this.id = UUID.randomUUID().toString();
        }
    }
}
