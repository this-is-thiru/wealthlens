package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.MissingSaleFact;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.modulith.NamedInterface;

/**
 * A sale whose instrument lacks a registered fact its tax turns on: a fund's holdings shares for the year of sale, or a bond's facts
 * (W-650a), a sale whose charges kept no breakdown by code (W-643), or one that rests on an opening of unknown cost (W-741). Published beside the year's buckets, so the other sales can still be read; a tax is refused while one is there.
 *
 * @param missing what is not registered and where it is registered, as a sentence
 * @param reason the same as a code, so a front end can say it in its own words (W-815)
 * @param saleTransactionId the sale's trade; empty on a row that names none
 * @param stockName the stock's name as the sale recorded it; empty where it recorded none (W-914)
 */
@NamedInterface(name = "gains", propagate = false)
public record SaleWithoutFacts(AssetType assetType, String stockCode, LocalDate soldOn, double quantity, String missing,
        MissingSaleFact reason, Optional<String> saleTransactionId, Optional<String> stockName) {
}
