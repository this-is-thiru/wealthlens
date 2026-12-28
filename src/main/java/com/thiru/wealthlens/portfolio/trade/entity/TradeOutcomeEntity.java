package com.thiru.wealthlens.portfolio.trade.entity;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.holding.dto.enums.PreviousOwnerAcquisition;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.PropertyKind;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyAgreement;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyImprovement;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyPreviousOwner;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.shared.entity.helper.AuditColumns;
import com.thiru.wealthlens.shared.entity.query.SearchableField;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import lombok.*;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * Indexed on {@code {email, sell_date}} because every read is one user's realised trades, and a capital-gains
 * statement wants them in date order; {@code trade_outcome_buy_lot_idx} is every realised row that consumed a
 * given buy lot, backing the per-holding charge view. Both indexes are declared in
 * {@code db/migration/portfolio/V9__portfolio.sql} (W-337e, D-949).
 */
@Entity
@Table(schema = "portfolio", name = "trade_outcomes")
@EntityListeners(AuditingEntityListener.class)
@AllArgsConstructor
@NoArgsConstructor
@Data
public class TradeOutcomeEntity {

    @JsonIgnore
    @Id
    private String id;

    // Identity fields
    @Column(name = "email", nullable = false)
    private String email;

    @Column(name = "stock_code")
    private String stockCode;

    @Column(name = "stock_name")
    private String stockName;

    /** The ISIN as sold, the sale's (W-522, D-1298 D1a); the lot it came from keeps the one it was acquired under. */
    @Column(name = "isin")
    private String isin;

    @Column(name = "exchange_name")
    private String exchangeName;

    @Column(name = "broker_name")
    @Enumerated(EnumType.STRING)
    private BrokerName brokerName;

    @Column(name = "asset_type")
    @Enumerated(EnumType.STRING)
    private AssetType assetType;

    /** The holder's id in {@code portfolio.account_holders}, the one place its name is kept (W-502a, W-502b). */
    @Column(name = "account_holder_id", nullable = false)
    private String accountHolderId;

    // Buy side
    @Column(name = "original_buy_price")
    private double originalBuyPrice;

    /**
     * The buy price after corporate-action adjustment — bonus, split, demerger.
     *
     * <p>"CA" here is <b>corporate action</b>, never chartered accountant. The stored field keeps its
     * original abbreviated name because live documents carry it; the Java name spells it out.
     */
    @Column(name = "ca_adjusted_buy_price")
    private double corporateActionAdjustedBuyPrice;

    @Column(name = "buy_quantity")
    private Double buyQuantity;

    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT)
    @Column(name = "buy_date")
    private LocalDate buyDate;

    @Column(name = "buy_broker_charges")
    private double buyBrokerCharges;

    @Column(name = "buy_misc_charges")
    private double buyMiscCharges;

    // Sell side
    @Column(name = "sell_price")
    private double sellPrice;

    @Column(name = "sell_quantity")
    private Double sellQuantity;

    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT)
    @Column(name = "sell_date")
    private LocalDate sellDate;

    @Column(name = "sell_broker_charges")
    private double sellBrokerCharges;

    @Column(name = "sell_misc_charges")
    private double sellMiscCharges;

    // Computed fields
    @Column(name = "total_buy_value")
    private double totalBuyValue;

    @Column(name = "total_sell_value")
    private double totalSellValue;

    @Column(name = "net_profit")
    private double netProfit;

    @Column(name = "profit_percentage")
    private double profitPercentage;

    @Column(name = "holding_period_days")
    private Long holdingPeriodDays;

    /**
     * How the disposal was traded. Decides speculative and derivative treatment before holding
     * period is consulted at all (D1), so a row without it cannot be classified after the fact.
     */
    @Column(name = "segment")
    @Enumerated(EnumType.STRING)
    private TradeSegment segment;

    /**
     * What the buy actually cost, by charge code, rather than one lumped total.
     *
     * <p>Kept by code because which charges reduce a capital gain is decided per code, by the tax side's rule data
     * for the year (W-162a, D-376). A single total cannot be split after the fact.
     */
    @Column(name = "buy_charge_breakup_json")
    @Convert(converter = StringDoubleMapConverter.class)
    private Map<String, Double> buyChargeBreakup = new LinkedHashMap<>();

    /** The same for the sell side, pro-rated to this lot's share of the disposal. */
    @Column(name = "sell_charge_breakup_json")
    @Convert(converter = StringDoubleMapConverter.class)
    private Map<String, Double> sellChargeBreakup = new LinkedHashMap<>();

    @Column(name = "financial_year")
    private String financialYear;

    // Linkage fields for traceability
    @Column(name = "source_sell_transaction_id")
    private String sourceSellTransactionId;

    @Column(name = "source_buy_lot_id")
    private String sourceBuyLotId;

    @Column(name = "source_buy_entry_id")
    private String sourceBuyEntryId;

    // CA tracking
    /**
     * Whether this holding arose from a corporate action rather than a purchase — a bonus allotment
     * or a split, which are issued free and so have no acquisition cost of their own.
     *
     * <p>"CA" here is <b>corporate action</b>. The stored field keeps its abbreviated name because
     * live documents carry it; the Java name spells it out.
     */
    @Column(name = "is_ca_derived")
    private Boolean corporateActionDerived;

    @Column(name = "applied_corporate_actions_json")
    @Convert(converter = CorporateActionListConverter.class)
    private List<CorporateActionEntity> appliedCorporateActions = new ArrayList<>();

    /**
     * How the lot came to be held, from the lot's own record. Unlike {@link #corporateActionDerived}, which a purchase
     * later split also sets, this is the lot's origin; absent on rows written before W-088f (D-249).
     */
    @Column(name = "acquisition_mode")
    @Enumerated(EnumType.STRING)
    private AcquisitionMode acquisitionMode;

    /** The corporate action that created the lot, carried as itself; set only when {@link #acquisitionMode} says so. */
    @Column(name = "acquisition_corporate_action")
    @Enumerated(EnumType.STRING)
    private CorporateActionType acquisitionCorporateAction;

    /** The action that disposed of the lot, as recorded on the sale. */
    @Column(name = "disposal_corporate_action")
    @Enumerated(EnumType.STRING)
    private CorporateActionType disposalCorporateAction;

    /** What this sale row's cost rests on, from the consumed lot (W-586c, D-1429 C1). */
    @Column(name = "cost_evidence", nullable = false)
    @Enumerated(EnumType.STRING)
    private CostEvidence costEvidence = CostEvidence.COMPLETE;

    /** Whether this sale row's buy date is exact or an upper bound from an opening (W-586c, D-1429 C1). */
    @Column(name = "acquisition_date_bound", nullable = false)
    @Enumerated(EnumType.STRING)
    private AcquisitionDateBound acquisitionDateBound = AcquisitionDateBound.EXACT;

    /** How the previous owner acquired the share, carried from the consumed lot or movement (W-582, D-1492). */
    @Column(name = "previous_owner_acquisition")
    @Enumerated(EnumType.STRING)
    private PreviousOwnerAcquisition previousOwnerAcquisition;

    /**
     * The exchange the lot's buy was recorded on, from the lot's own record — not {@link #exchangeName}, which the
     * writers take from different sides; absent on rows written before W-088j2b (D-295).
     */
    @Column(name = "buy_exchange_name")
    private String buyExchangeName;

    /** The segment the lot's buy was recorded in; absent on rows written before W-088j2b. */
    @Column(name = "buy_segment")
    @Enumerated(EnumType.STRING)
    private TradeSegment buySegment;

    /** The exchange the sale was recorded on; absent on rows written before W-088j2b. */
    @Column(name = "sell_exchange_name")
    private String sellExchangeName;

    /**
     * The lot's maturity date as its buy recorded it, such as a sovereign gold bond's; absent for an asset with none and on rows
     * written before W-437b (V19, D-1086).
     */
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT)
    @Column(name = "maturity_date")
    private LocalDate maturityDate;

    /** The segment the sale was recorded in; absent on rows written before W-088j2b. */
    @Column(name = "sell_segment")
    @Enumerated(EnumType.STRING)
    private TradeSegment sellSegment;

    /**
     * What kind of land or building a property sale disposed of (2025 s.86(1) / 1961 s.54F(1); W-088i4); absent on
     * non-property rows and on property sales written before V26.
     */
    @Column(name = "property_kind")
    @Enumerated(EnumType.STRING)
    private PropertyKind propertyKind;

    /**
     * A land or building sale's stamp duty value, as entered at the sale (2025 s.78(1); 1961 s.50C(1); W-088g6); absent on
     * non-property rows and on property sales written before V27.
     */
    @Column(name = "stamp_duty_value")
    private Double stampDutyValue;

    /**
     * The agreement that fixed a land or building sale's price before its registration, as entered (2025 s.78(1)(a); 1961
     * s.50C(1) first and second provisos; W-088g6b); none on non-property rows, on sales entered without one and on sales
     * written before V30.
     */
    @Column(name = "agreement_json")
    @Convert(converter = PropertyAgreementConverter.class)
    private PropertyAgreement agreement;

    /**
     * A land or building sale's improvements, as entered at the sale (2025 s.72(1)(b), s.90(1)(b); 1961 s.48(ii),
     * s.55(1)(b)(2); W-088g7); none on non-property rows and on property sales written before V28.
     */
    @Column(name = "improvements_json")
    @Convert(converter = PropertyImprovementListConverter.class)
    private List<PropertyImprovement> improvements = new ArrayList<>();

    /**
     * The previous owner of a land or building its seller received by gift, will or inheritance, as entered (2025 s.73(1)
     * Table Sl. 1; 1961 s.49(1); W-226); none on non-property rows, on purchases and on sales written before V31.
     */
    @Column(name = "previous_owner_json")
    @Convert(converter = PropertyPreviousOwnerConverter.class)
    private PropertyPreviousOwner previousOwner;

    /**
     * The amount taxed as the seller's income when they received a land or building, as entered (2025 s.73(1) Table
     * Sl. 17; 1961 s.49(4); W-453b); none on non-property rows, where none was entered and on sales written before V32.
     */
    @Column(name = "taxed_on_receipt")
    private Double taxedOnReceipt;

    /**
     * The date of a land or building sale's fair market value as entered (2025 s.90(9)(a); 1961 s.55(2)(b)(i); W-088g8);
     * none on non-property rows, on sales entered without one and on sales written before V29.
     */
    @Column(name = "valuation_date")
    private LocalDate valuationDate;

    /** The fair market value entered on {@link #valuationDate}; none exactly when that date is none. */
    @Column(name = "valuation_fair_market_value")
    private Double valuationFairMarketValue;

    /** The stamp-duty value on {@link #valuationDate}, where one was entered (2025 s.90(10); W-088g8). */
    @Column(name = "valuation_stamp_duty_value")
    private Double valuationStampDutyValue;

    @Embedded
    private AuditColumns auditMetadata = new AuditColumns();

    /** What a search of property sales may filter on (W-729). */
    public static final Map<String, SearchableField> SEARCHABLE_FIELDS = Map.of(
            "asset_type", SearchableField.constant("assetType", AssetType.class),
            "stock_name", SearchableField.text("stockName"),
            "acquisition_mode", SearchableField.constant("acquisitionMode", AcquisitionMode.class),
            "property_kind", SearchableField.constant("propertyKind", PropertyKind.class));

    /** The sale this row is part of, since one sale makes a row for each lot it took; a row that names no sale is one by itself. */
    public String saleId() {
        return Objects.requireNonNullElse(sourceSellTransactionId, id);
    }

    @PrePersist
    void assignIdIfAbsent() {
        if (this.id == null) {
            this.id = UUID.randomUUID().toString();
        }
    }
}
