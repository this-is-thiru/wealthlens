package com.thiru.wealthlens.portfolio.trade.entity;

import com.thiru.wealthlens.portfolio.trade.dto.PropertyImprovement;
import com.thiru.wealthlens.shared.entity.JsonColumnConverter;
import jakarta.persistence.Converter;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.core.type.TypeReference;

/**
 * Serializes a property sale's improvements to and from a {@code TEXT} JSON column (W-088g7), the pattern of
 * {@link StringDoubleMapConverter}: read only in memory, never queried into. A row written before V28 reads as none.
 */
@Converter
public class PropertyImprovementListConverter extends JsonColumnConverter<List<PropertyImprovement>> {

    private static final TypeReference<List<PropertyImprovement>> TYPE = new TypeReference<>() { };

    @Override
    protected TypeReference<List<PropertyImprovement>> type() {
        return TYPE;
    }

    @Override
    protected List<PropertyImprovement> empty() {
        return new ArrayList<>();
    }
}
