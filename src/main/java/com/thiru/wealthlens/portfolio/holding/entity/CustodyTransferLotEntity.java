package com.thiru.wealthlens.portfolio.holding.entity;

import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.trade.entity.CorporateActionListConverter;
import com.thiru.wealthlens.portfolio.trade.entity.StringDoubleMapConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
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
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** One source-to-destination lot link of a custody transfer, with the lot facts copied at the move (W-525a). */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(schema = "portfolio", name = "custody_transfer_lots")
public class CustodyTransferLotEntity {

    @Id
    private String id;

    @Column(name = "transfer_id", nullable = false)
    private String transferId;

    @Column(name = "source_lot_id", nullable = false)
    private String sourceLotId;

    @Column(name = "destination_lot_id", nullable = false)
    private String destinationLotId;

    @Column(name = "moved_quantity", nullable = false)
    private double movedQuantity;

    @Column(name = "original_acquisition_date", nullable = false)
    private LocalDate originalAcquisitionDate;

    @Column(name = "unit_cost", nullable = false)
    private double unitCost;

    @Column(name = "allocated_broker_charges", nullable = false)
    private double allocatedBrokerCharges;

    @Column(name = "allocated_misc_charges", nullable = false)
    private double allocatedMiscCharges;

    /** The source lot's available_from at the move, so undo restores it (W-575 review). */
    @Column(name = "source_available_from")
    private LocalDate sourceAvailableFrom;

    /** The source lot's allocated buy charges at the move, so undo restores them (W-575 review). */
    @Column(name = "source_allocated_buy_charges")
    private Double sourceAllocatedBuyCharges;

    /** The source lot's allocated misc charges at the move, so undo restores them (W-575 review). */
    @Column(name = "source_allocated_buy_misc_charges")
    private Double sourceAllocatedBuyMiscCharges;

    @Column(name = "buy_charge_breakup_json")
    @Convert(converter = StringDoubleMapConverter.class)
    private Map<String, Double> buyChargeBreakup = new LinkedHashMap<>();

    @Column(name = "acquisition_mode")
    @Enumerated(EnumType.STRING)
    private AcquisitionMode acquisitionMode;

    @Column(name = "corporate_actions_json")
    @Convert(converter = CorporateActionListConverter.class)
    private List<CorporateActionEntity> corporateActions = new ArrayList<>();

    @PrePersist
    void assignIdIfAbsent() {
        if (this.id == null) {
            this.id = UUID.randomUUID().toString();
        }
    }
}
