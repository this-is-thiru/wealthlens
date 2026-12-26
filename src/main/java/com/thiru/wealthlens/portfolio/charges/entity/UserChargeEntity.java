package com.thiru.wealthlens.portfolio.charges.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.shared.entity.helper.AuditColumns;
import com.thiru.wealthlens.shared.entity.query.SearchableField;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * What a user was charged for one event, broken down line by line
 * (ported to PostgreSQL in W-337d2, D-947; Flyway {@code V8__brokercharges.sql}).
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(schema = "portfolio", name = "user_charges")
@EntityListeners(AuditingEntityListener.class)
public class UserChargeEntity {

    @JsonIgnore
    @Id
    private String id;

    @Column(name = "email", nullable = false)
    private String email;

    /** The holder's id in {@code portfolio.account_holders}, the one place its name is kept (W-502a, W-502b). */
    @Column(name = "account_holder_id", nullable = false)
    private String accountHolderId;

    @Column(name = "broker_name")
    @Enumerated(EnumType.STRING)
    private BrokerName brokerName;

    @Column(name = "asset_type")
    @Enumerated(EnumType.STRING)
    private AssetType assetType;

    @Column(name = "segment")
    @Enumerated(EnumType.STRING)
    private TradeSegment segment;

    @Column(name = "exchange")
    private String exchange;

    @Column(name = "stock_code")
    private String stockCode;

    @Column(name = "transaction_id")
    private String transactionId;

    @Column(name = "order_id")
    private String orderId;

    @Column(name = "event")
    @Enumerated(EnumType.STRING)
    private ChargeEvent event;

    /** When the trade happened. */
    @Column(name = "transaction_date")
    private LocalDate transactionDate;

    /** When the charge was worked out — long after the trade, for a backfilled quarter. */
    @Column(name = "computed_on")
    private LocalDateTime computedOn;

    /** Why these lines, or why none. */
    @Column(name = "resolution")
    @Enumerated(EnumType.STRING)
    private ChargeResolution resolution;

    /** Which rate card produced this. Lets a corrected card find every row it touched. */
    @Column(name = "schedule_id")
    private String scheduleId;

    @Column(name = "schedule_code")
    private String scheduleCode;

    /** Which statutory card priced the law's lines, where one did (D-380). Absent on rows written before. */
    @Column(name = "statutory_schedule_id")
    private String statutoryScheduleId;

    @Column(name = "statutory_schedule_code")
    private String statutoryScheduleCode;

    /** Which instrument profile contributed scheme-level lines, where one did. */
    @Column(name = "instrument_id")
    private String instrumentId;

    @Column(name = "turnover")
    private double turnover;

    @Column(name = "quantity")
    private double quantity;

    /** The contract note. */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(schema = "portfolio", name = "user_charge_lines", joinColumns = @JoinColumn(name = "user_charge_id"))
    @OrderColumn(name = "line_order")
    private List<ChargeLine> lines = new ArrayList<>();

    /** Denormalised from {@code lines} so reports and deduplication queries read by charge code directly. */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(schema = "portfolio", name = "user_charge_amounts", joinColumns = @JoinColumn(name = "user_charge_id"))
    @MapKeyColumn(name = "charge_code")
    @Column(name = "amount")
    private Map<String, Double> amountByCode = new HashMap<>();

    @Column(name = "total_charges")
    private double totalCharges;

    @Embedded
    @Setter(value = AccessLevel.NONE)
    private AuditColumns auditMetadata = new AuditColumns();

    /** What a search may filter on; the owner's email is never one, it comes from the token (W-663). */
    public static final Map<String, SearchableField> SEARCHABLE_FIELDS = Map.of(
            "transaction_date", SearchableField.date("transactionDate"),
            "asset_type", SearchableField.constant("assetType", AssetType.class),
            "account_holder_id", SearchableField.text("accountHolderId"),
            "stock_code", SearchableField.text("stockCode"),
            "transaction_id", SearchableField.text("transactionId"),
            "schedule_code", SearchableField.text("scheduleCode"),
            "resolution", SearchableField.constant("resolution", ChargeResolution.class),
            "broker_name", SearchableField.constant("brokerName", BrokerName.class));

    /**
     * Whether the engine stands behind this row's total, by the rule a trade's computation was read with when it was recorded
     * ({@code ChargeComputation.hasFigure}, W-223): a nil from a resolution it does not stand behind says nothing about the cost,
     * so a reader falls back to the charge entered.
     */
    public boolean hasFigure() {
        return totalCharges != 0 || resolution != null && !resolution.isUnresolved();
    }

    /** The stocks the rows are for; a yearly fee is for none. */
    public static Set<String> stockCodes(Collection<UserChargeEntity> charges) {
        return charges.stream().map(UserChargeEntity::getStockCode).filter(Objects::nonNull).collect(Collectors.toSet());
    }

    @PrePersist
    void assignIdIfAbsent() {
        if (this.id == null) {
            this.id = UUID.randomUUID().toString();
        }
    }
}
