package com.thiru.wealthlens.portfolio.event.entity;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.dto.enums.StagedCorporateActionStatus;
import com.thiru.wealthlens.shared.entity.helper.AuditColumns;
import com.thiru.wealthlens.shared.entity.query.SearchableField;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * One exchange corporate-action row staged for review (W-540q1; Flyway {@code V59__staged_corporate_actions.sql}). The
 * exchange's raw row stays untouched while the reviewer confirms or rejects what it proposes; promotion records the action
 * and keeps its id here.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(schema = "portfolio", name = "staged_corporate_actions")
@EntityListeners(AuditingEntityListener.class)
public class StagedCorporateActionEntity {

    @Id
    private String id;

    @Column(name = "source_exchange", nullable = false)
    private String sourceExchange;

    /** What the exchange calls the stock, NSE's symbol or BSE's number: never a code of the app's own (W-650e). */
    @Column(name = "exchange_code", nullable = false)
    private String exchangeCode;

    @Column(name = "isin")
    private String isin;

    @Column(name = "company_name")
    private String companyName;

    @Column(name = "raw_purpose", nullable = false)
    private String rawPurpose;

    @Column(name = "ex_date")
    private LocalDate exDate;

    @Column(name = "record_date")
    private LocalDate recordDate;

    @Column(name = "proposed_type")
    @Enumerated(EnumType.STRING)
    private CorporateActionType proposedType;

    @Column(name = "proposed_payload_json")
    private String proposedPayloadJson;

    @Column(name = "status", nullable = false)
    @Enumerated(EnumType.STRING)
    private StagedCorporateActionStatus status;

    @Column(name = "promoted_action_id")
    private String promotedActionId;

    @Column(name = "review_note")
    private String reviewNote;

    @Embedded
    @Setter(value = AccessLevel.NONE)
    private AuditColumns auditMetadata = new AuditColumns();

    /** What the review list may be narrowed on (W-926). */
    public static final Map<String, SearchableField> SEARCHABLE_FIELDS = Map.of(
            "status", SearchableField.constant("status", StagedCorporateActionStatus.class),
            "source_exchange", SearchableField.text("sourceExchange"),
            "exchange_code", SearchableField.text("exchangeCode"),
            "company_name", SearchableField.text("companyName"),
            "isin", SearchableField.text("isin"),
            "raw_purpose", SearchableField.text("rawPurpose"),
            "proposed_type", SearchableField.constant("proposedType", CorporateActionType.class),
            "ex_date", SearchableField.date("exDate"));

    @PrePersist
    void assignIdIfAbsent() {
        if (this.id == null) {
            this.id = UUID.randomUUID().toString();
        }
    }
}
