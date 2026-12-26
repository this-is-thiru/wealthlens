package com.thiru.wealthlens.portfolio.instrument.dto;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.Underlying;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentAliasEntity;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentEntity;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * One instrument as the owner reads it (W-650b).
 *
 * @param underlying what money put in it is in; null for a fund nobody has asked about yet (W-784)
 * @param bondFacts null for a bond whose facts nobody has stated, and for every other kind
 * @param maturesOn null where no day is on file
 * @param confirmedAt null while nobody has confirmed the name and kind
 * @param aliases its ISINs and what exchanges and brokers call it
 */
public record InstrumentResponse(String stockCode, String name, AssetType assetType, InstrumentKind kind, String category, Underlying underlying, BondFacts bondFacts,
        LocalDate maturesOn, LocalDateTime confirmedAt,
        List<InstrumentAliasResponse> aliases) {

    public static InstrumentResponse of(InstrumentEntity instrument, List<InstrumentAliasEntity> aliases) {
        return new InstrumentResponse(instrument.getStockCode(), instrument.getName(), instrument.getAssetType(), instrument.getKind(),
                instrument.getCategory(), instrument.underlying().orElse(null), instrument.bondFacts().orElse(null), instrument.getMaturesOn(), instrument.getConfirmedAt(), aliases.stream().map(InstrumentAliasResponse::from).toList());
    }
}
