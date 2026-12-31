package com.thiru.wealthlens.portfolio.holding.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.GiftRelationship;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.OpeningSource;
import com.thiru.wealthlens.portfolio.holding.dto.enums.PreviousOwnerAcquisition;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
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
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * One entry of a holding that is not a trade (W-540h1): an IPO or ESOP credit, with the depository reason code, the quantity,
 * the date the depository credited it (R-1), and the cost the credit states. Replayed beside the trades so the lot it makes is
 * rebuilt from the same facts; a voided movement is not replayed.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(schema = "portfolio", name = "security_movements")
@EntityListeners(AuditingEntityListener.class)
public class SecurityMovementEntity {

    @JsonIgnore
    @Column(name = "share_evidence_json")
    private String shareEvidenceJson;

    @Id
    private String id;

    @Column(name = "email", nullable = false)
    private String email;

    /** The holder's id in {@code portfolio.account_holders}, the one place its name is kept (W-502a). */
    @Column(name = "account_holder_id", nullable = false)
    private String accountHolderId;

    @Column(name = "broker_name")
    @Enumerated(EnumType.STRING)
    private BrokerName brokerName;

    @Column(name = "asset_type")
    @Enumerated(EnumType.STRING)
    private AssetType assetType;

    @Column(name = "stock_code")
    private String stockCode;

    @Column(name = "stock_name")
    private String stockName;

    /** The ISIN credited, as the statement writes it (W-522); none where the statement names none. */
    @Column(name = "isin")
    private String isin;

    @Column(name = "direction", nullable = false)
    @Enumerated(EnumType.STRING)
    private MovementDirection direction;

    @Column(name = "reason_code", nullable = false)
    @Enumerated(EnumType.STRING)
    private MovementReasonCode reasonCode;

    @Column(name = "quantity", nullable = false)
    private double quantity;

    /** The date the depository credited the shares, which R-1 makes the acquisition date (W-540h1). */
    @Column(name = "movement_date", nullable = false)
    private LocalDate movementDate;

    @Column(name = "acquisition_date")
    private LocalDate acquisitionDate;

    @Column(name = "acquisition_date_bound")
    @Enumerated(EnumType.STRING)
    private AcquisitionDateBound acquisitionDateBound;

    @Column(name = "acquisition_mode")
    @Enumerated(EnumType.STRING)
    private AcquisitionMode acquisitionMode;

    @Column(name = "opening_source")
    @Enumerated(EnumType.STRING)
    private OpeningSource openingSource;

    /** The date an ESOP share was allotted or transferred, separately from the depository credit. */
    @Column(name = "allotment_or_transfer_date")
    private LocalDate allotmentOrTransferDate;

    /** The previous owner's acquisition date for a gift or family transfer (W-526), carrying their holding period. */
    @Column(name = "previous_owner_acquisition_date")
    private LocalDate previousOwnerAcquisitionDate;

    /** How the previous owner acquired the share, as stated on a gift or section-47 opening credit (W-582, D-1491). */
    @Column(name = "previous_owner_acquisition")
    @Enumerated(EnumType.STRING)
    private PreviousOwnerAcquisition previousOwnerAcquisition;

    /** The other holder of a tracked gift or family transfer (W-526); null for an external giver or a non-gift movement. */
    @Column(name = "counterparty_holder_id")
    private String counterpartyHolderId;

    /** What the receiver was to the giver on the day of a tracked gift, on both its halves (W-968); null until the owner says. */
    @Column(name = "receiver_relationship")
    @Enumerated(EnumType.STRING)
    private GiftRelationship receiverRelationship;

    /** The giver's lot a tracked gift credit came from, by its replay identity (W-576); null otherwise. */
    @Column(name = "counterparty_lot_id")
    private String counterpartyLotId;

    /** The gift debit movement a tracked gift credit belongs to (W-576); null otherwise. */
    @Column(name = "counterparty_movement_id")
    private String counterpartyMovementId;

    /** The credit's share of the lot's miscellaneous buy charges (W-576); null for a movement that carried none. */
    @Column(name = "misc_charges")
    private Double miscCharges;

    /** The credit's share of the lot's buy charge breakdown by code (W-576); null for a movement that carried none. */
    @Column(name = "buy_charge_breakup_json")
    @Convert(converter = StringDoubleMapConverter.class)
    private Map<String, Double> buyChargeBreakup;

    /** The cost per share the credit states, as a fact; null when only a total is stated. */
    @Column(name = "unit_cost")
    private Double unitCost;

    /** The whole cost the credit states, as a fact; null when only a unit cost is stated. */
    @Column(name = "total_cost")
    private Double totalCost;

    @Column(name = "charges", nullable = false)
    private double charges;

    @Column(name = "notes")
    private String notes;

    /** Whether the movement is voided; a voided movement is not replayed. */
    @Column(name = "voided", nullable = false)
    private boolean voided;

    /** When it was voided; null for one that is not, or that was voided before W-730. */
    @Column(name = "voided_at")
    private LocalDateTime voidedAt;

    /** Why, in its owner's words; null where none were given, as when the app replaced an opening. */
    @Column(name = "void_reason")
    private String voidReason;

    @Embedded
    @Setter(value = AccessLevel.NONE)
    private AuditColumns auditMetadata = new AuditColumns();

    /** The cost of one share: as stated, or the stated total over the quantity; empty when neither was stated. */
    public Optional<Double> statedUnitCost() {
        if (unitCost != null) {
            return Optional.of(unitCost);
        }
        return Optional.ofNullable(totalCost).map(total -> total / quantity);
    }

    @PrePersist
    void assignIdIfAbsent() {
        if (this.id == null) {
            this.id = UUID.randomUUID().toString();
        }
    }
}
