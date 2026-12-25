package com.thiru.wealthlens.portfolio.trade.entity;

import com.thiru.wealthlens.portfolio.trade.dto.PropertyPreviousOwner;
import com.thiru.wealthlens.shared.entity.JsonColumnConverter;
import jakarta.persistence.Converter;
import tools.jackson.core.type.TypeReference;

/**
 * Serializes a property sale's previous owner to and from a {@code TEXT} JSON column (W-226), the pattern of
 * {@link PropertyAgreementConverter}: read only in memory, never queried into. A row with none — including every row
 * written before V31 — reads as none.
 */
@Converter
public class PropertyPreviousOwnerConverter extends JsonColumnConverter<PropertyPreviousOwner> {

    private static final TypeReference<PropertyPreviousOwner> TYPE = new TypeReference<>() { };

    @Override
    protected TypeReference<PropertyPreviousOwner> type() {
        return TYPE;
    }

    @Override
    protected PropertyPreviousOwner empty() {
        return null;
    }
}
