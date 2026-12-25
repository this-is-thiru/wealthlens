package com.thiru.wealthlens.portfolio.holding.entity;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.dto.OrderTimeQuantity;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.holding.dto.enums.PreviousOwnerAcquisition;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.CorporateActionListConverter;
import com.thiru.wealthlens.portfolio.trade.entity.StringDoubleMapConverter;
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
import jakarta.persistence.Version;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

@Entity
@Table(schema = "portfolio", name = "assets")
@EntityListeners(AuditingEntityListener.class)
@AllArgsConstructor
@NoArgsConstructor
@Data
public class AssetEntity {

    @JsonIgnore
    @Id
    private String id;

    @Column(name = "email", nullable = false)
    private String email;

    @Column(name = "stock_code")
    private String stockCode;

    @Column(name = "stock_name")
    private String stockName;

    /**
     * The ISIN the lot was acquired under (W-522, D-1298 D1a); its ISIN today is the registry's, never stored. None for an FD or a
     * policy, and on lots before W-522.
     */
    @Column(name = "isin")
    private String isin;

    @Column(name = "exchange_name")
    private String exchangeName;

    @Column(name = "broker_name")
    @Enumerated(EnumType.STRING)
    private BrokerName brokerName;

    @Column(name = "price")
    private double price;

    @Column(name = "quantity")
    private Double quantity;

    @Column(name = "asset_type")
    @Enumerated(EnumType.STRING)
    private AssetType assetType;

    /** Delivery for everything recorded before Chunk 10b; there was no segment concept until then. */
    @Column(name = "segment")
    @Enumerated(EnumType.STRING)
    private TradeSegment segment = TradeSegment.DELIVERY;

    @Column(name = "broker_charges")
    private double brokerCharges;

    @Column(name = "misc_charges")
    private double miscCharges;

    /**
     * How much of {@link #brokerCharges} has already been deducted by earlier sells of this lot.
     *
     * <p>Without it a partial sell divided the <em>full</em> charge by the quantity still remaining,
     * so a 3-unit lot carrying ₹10 sold one unit at a time deducted ₹3.33, then ₹5.00, then ₹10.00
     * — ₹18.33 against ₹10.00 actually paid. That inflates the cost base and understates the gain,
     * which is the direction that under-reports tax (B-7).
     *
     * <p>Absent on a lot written before this field existed, which reads as zero. That is right for
     * a lot never sold, and no worse than the old behaviour for one partially sold already.
     */
    @Column(name = "allocated_buy_charges")
    private double allocatedBuyCharges;

    /** The same, for {@link #miscCharges}. */
    @Column(name = "allocated_buy_misc_charges")
    private double allocatedBuyMiscCharges;

    /**
     * Per-code buy charge breakdown carried on the lot itself when a demerger splits the original buy's charges between
     * the parent and the resulting company's lot (W-474; 1961 s.49(2C)-(2D); 2025 s.73(1) Sl. 14-15). Null for ordinary
     * lots, which read their breakdown from {@code user_charges} via {@link #buyTransactionIds}.
     */
    @Column(name = "buy_charge_breakup_json")
    @Convert(converter = StringDoubleMapConverter.class)
    private Map<String, Double> buyChargeBreakup;

    @JsonFormat(pattern = TCollectionUtil.DATE_FORMAT)
    @Column(name = "maturity_date")
    private LocalDate maturityDate;

    @JsonFormat(pattern = TCollectionUtil.DATE_FORMAT)
    @Column(name = "transaction_date")
    private LocalDate transactionDate;

    /** The date the lot became available for sale when it arrived after its acquisition date (W-574); null means its own date. */
    @JsonFormat(pattern = TCollectionUtil.DATE_FORMAT)
    @Column(name = "available_from")
    private LocalDate availableFrom;

    /** What the lot's cost rests on (W-586c, D-1429 C1). */
    @Column(name = "cost_evidence", nullable = false)
    @Enumerated(EnumType.STRING)
    private CostEvidence costEvidence = CostEvidence.COMPLETE;

    /** Whether the lot's acquisition date is exact or an upper bound from an opening (W-586c, D-1429 C1). */
    @Column(name = "acquisition_date_bound", nullable = false)
    @Enumerated(EnumType.STRING)
    private AcquisitionDateBound acquisitionDateBound = AcquisitionDateBound.EXACT;

    /** How the previous owner acquired the share, carried from a movement or a merger's source lot (W-582, D-1492). */
    @Column(name = "previous_owner_acquisition")
    @Enumerated(EnumType.STRING)
    private PreviousOwnerAcquisition previousOwnerAcquisition;

    @Column(name = "order_id")
    private String orderId;

    @Column(name = "order_time_quantities_json")
    @Convert(converter = OrderTimeQuantityListConverter.class)
    private List<OrderTimeQuantity> orderTimeQuantities;

    @Column(name = "timezone_id")
    private String timezoneId;

    /** The holder's id in {@code portfolio.account_holders}, the one place its name is kept (W-502a, W-502b). */
    @Column(name = "account_holder_id", nullable = false)
    private String accountHolderId;

    @Column(name = "corporate_action")
    @Enumerated(EnumType.STRING)
    private CorporateActionType corporateActionType;

    @JsonIgnore
    @Column(name = "transaction_type")
    @Enumerated(EnumType.STRING)
    private TransactionType transactionType;

    @Column(name = "comments")
    private String comment;

    @Column(name = "buy_transaction_ids_json")
    @Convert(converter = StringListConverter.class)
    private List<String> buyTransactionIds = new ArrayList<>();

    @Column(name = "sell_transaction_ids_json")
    @Convert(converter = StringListConverter.class)
    private List<String> sellTransactionIds = new ArrayList<>();

    @Column(name = "corporate_actions_json")
    @Convert(converter = CorporateActionListConverter.class)
    private List<CorporateActionEntity> corporateActions = new ArrayList<>();

    @Embedded
    @Setter(value = AccessLevel.NONE)
    private AuditColumns auditMetadata = new AuditColumns();

    /**
     * Guards the read-modify-write merge of a same-day buy into this lot (W-337e, D-949): two concurrent writers of the same
     * lot are caught by nothing else, so a lot
     * carries its own optimistic lock, same as {@code ProfitAndLossEntity}'s.
     */
    @JsonIgnore
    @Version
    @Setter(value = AccessLevel.NONE)
    @Column(name = "version")
    private Long version;

    @PrePersist
    void assignIdIfAbsent() {
        if (this.id == null) {
            this.id = UUID.randomUUID().toString();
        }
    }

    /** What a search may filter on; the owner's email is never one, it comes from the token (W-663). */
    public static final Map<String, SearchableField> SEARCHABLE_FIELDS = Map.of(
            "transaction_date", SearchableField.date("transactionDate"),
            "transaction_type", SearchableField.constant("transactionType", TransactionType.class),
            "account_holder_id", SearchableField.text("accountHolderId"),
            "exchange_name", SearchableField.text("exchangeName"),
            "stock_code", SearchableField.text("stockCode"),
            "broker_name", SearchableField.constant("brokerName", BrokerName.class),
            "asset_type", SearchableField.constant("assetType", AssetType.class));
}
