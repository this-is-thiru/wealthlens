package com.thiru.wealthlens.tax.planning.workspace;

import com.thiru.wealthlens.portfolio.trade.entity.JsonColumnConverter;
import jakarta.persistence.Converter;
import tools.jackson.core.type.TypeReference;

/**
 * Serializes {@link DraftHoldingsChanged} to and from a {@code TEXT} JSON column (W-540d4).
 *
 * <p>{@code empty()} returns {@code null}, not a default instance: a column with no stored JSON means this draft's holdings
 * have not been corrected since its last computation, which {@code DraftService} reads as meaningful — it filters on
 * {@code getHoldingsChanged() != null} and explicitly clears it with {@code setHoldingsChanged(null)}. Defaulting to an
 * empty instance would mark every draft stale, the same bug class {@link DraftStalenessConverter} avoids.
 */
@Converter
public class DraftHoldingsChangedConverter extends JsonColumnConverter<DraftHoldingsChanged> {

    private static final TypeReference<DraftHoldingsChanged> TYPE = new TypeReference<>() { };

    @Override
    protected TypeReference<DraftHoldingsChanged> type() {
        return TYPE;
    }

    @Override
    protected DraftHoldingsChanged empty() {
        return null;
    }
}
