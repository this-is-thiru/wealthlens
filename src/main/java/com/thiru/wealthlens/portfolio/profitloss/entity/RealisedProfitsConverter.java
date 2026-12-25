package com.thiru.wealthlens.portfolio.profitloss.entity;

import com.thiru.wealthlens.portfolio.profitloss.entity.model.RealisedProfits;
import com.thiru.wealthlens.portfolio.trade.entity.JsonColumnConverter;
import jakarta.persistence.Converter;
import tools.jackson.core.type.TypeReference;

/**
 * Serializes {@link RealisedProfits} to and from a {@code TEXT} JSON column (W-337e, D-949 C3a) for
 * {@code ProfitAndLossEntity.realisedProfits}.
 *
 * <p>Every mutation of the tree loads the whole document, walks deep inside it in memory, and saves the whole
 * document back ({@code ProfitAndLossService}); no query anywhere filters inside {@code gainsByAssetAndSegment} or
 * {@code yearlyChargeSummary}.
 */
@Converter
public class RealisedProfitsConverter extends JsonColumnConverter<RealisedProfits> {

    private static final TypeReference<RealisedProfits> TYPE = new TypeReference<>() { };

    @Override
    protected TypeReference<RealisedProfits> type() {
        return TYPE;
    }

    /**
     * {@code null}, not {@link RealisedProfits#empty()}: a column with no stored JSON means the row was never
     * folded into, which {@code ProfitAndLossService}
     * already tells apart from a zero {@code RealisedProfits} via {@code TOptional.mapO}.
     */
    @Override
    protected RealisedProfits empty() {
        return null;
    }
}
