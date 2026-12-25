package com.thiru.wealthlens.portfolio.trade.entity;

import com.thiru.wealthlens.portfolio.trade.dto.PropertyAgreement;
import com.thiru.wealthlens.shared.entity.JsonColumnConverter;
import jakarta.persistence.Converter;
import tools.jackson.core.type.TypeReference;

/**
 * Serializes a property sale's agreement to and from a {@code TEXT} JSON column (W-088g6b), the pattern of
 * {@link PropertyImprovementListConverter}: read only in memory, never queried into. A row with none — including every row
 * written before V30 — reads as none.
 */
@Converter
public class PropertyAgreementConverter extends JsonColumnConverter<PropertyAgreement> {

    private static final TypeReference<PropertyAgreement> TYPE = new TypeReference<>() { };

    @Override
    protected TypeReference<PropertyAgreement> type() {
        return TYPE;
    }

    @Override
    protected PropertyAgreement empty() {
        return null;
    }
}
