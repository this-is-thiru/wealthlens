package com.thiru.wealthlens.portfolio.dto;

import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.entity.InstrumentAliasEntity;
import com.thiru.wealthlens.portfolio.entity.InstrumentEntity;
import java.time.LocalDateTime;
import java.util.List;

/**
 * One instrument as the owner reads it (W-650b).
 *
 * @param confirmedAt null while nobody has confirmed the name and kind
 * @param aliases its ISINs and what exchanges and brokers call it
 */
public record InstrumentResponse(String stockCode, String name, AssetType assetType, InstrumentKind kind, String category, LocalDateTime confirmedAt,
        List<InstrumentAliasResponse> aliases) {

    public static InstrumentResponse of(InstrumentEntity instrument, List<InstrumentAliasEntity> aliases) {
        return new InstrumentResponse(instrument.getStockCode(), instrument.getName(), instrument.getAssetType(), instrument.getKind(),
                instrument.getCategory(), instrument.getConfirmedAt(), aliases.stream().map(InstrumentAliasResponse::from).toList());
    }
}
