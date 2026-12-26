package com.thiru.wealthlens.portfolio.instrument.dto;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentAliasEntity;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentEntity;
import java.time.LocalDate;
import java.util.List;

/**
 * One stock, fund or bond a user may pick by name when recording shares (W-736).
 *
 * @param assetType null while nobody has stated it
 * @param kind null while nobody has stated it
 * @param isins every ISIN it has had, each with its days, since shares are recorded under the one of their own day
 */
public record InstrumentChoice(String stockCode, String name, AssetType assetType, InstrumentKind kind, List<IsinPeriod> isins) {

    /** An ISIN and the days it was the stock's; null at an open end. */
    public record IsinPeriod(String isin, LocalDate validFrom, LocalDate validTo) {
    }

    public static InstrumentChoice of(InstrumentEntity instrument, List<InstrumentAliasEntity> isins) {
        return new InstrumentChoice(instrument.getStockCode(), instrument.getName(), instrument.getAssetType(), instrument.getKind(),
                isins.stream().map(isin -> new IsinPeriod(isin.getValue(), isin.getValidFrom(), isin.getValidTo())).toList());
    }
}
