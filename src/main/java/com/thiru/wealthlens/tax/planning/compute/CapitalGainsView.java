package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.trade.dto.SaleWithoutFacts;
import com.thiru.wealthlens.tax.engine.api.GainsTax;
import com.thiru.wealthlens.tax.planning.portfolio.GiftedSaleIncome;
import java.time.LocalDate;
import java.util.List;

/**
 * A holder's capital gains as the year's rows read them: the view {@code portfolio} stopped holding when the term and deductible
 * charges left it (W-160g; D-362, D-377).
 *
 * @param realised what was sold in the year, one row for each sale and purchase it took from, with each charge's limb
 * @param salesWithoutFacts the year's sales not among {@code realised}, each saying what is not registered; while one is there the year
 *     has no total, since {@code realised} is short of it (W-650a)
 * @param tax the flat-rate tax on {@code realised}, for a year held for gains only whose rates changed inside it (W-639); null for any
 *     other year, whose drafts work out the whole tax, and while {@code salesWithoutFacts} is not empty
 * @param heldAsOf the date the held lots are read as if sold on; null where none was asked for
 * @param giftedSales the year's sales of shares this holder gave or was given, and whose income each is (W-968)
 * @param held each held lot's term if it were sold then. A what-if, not a sale
 */
public record CapitalGainsView(List<RealisedSale> realised, List<SaleWithoutFacts> salesWithoutFacts, GainsTax tax,
        LocalDate heldAsOf, List<HeldLot> held, List<GiftedSaleIncome> giftedSales) {

    /**
     * One held lot.
     *
     * @param stockCode what it is
     * @param quantity how much
     * @param acquiredOn since when
     * @param term the term if sold on {@code heldAsOf}; null where {@code refusal} says why not
     * @param termRow the row that decided it
     * @param monthsRead that row's holding period
     * @param refusal why the rows give no term, as a sentence
     * @param refusalReason the refusal as a code (W-816); null where there is a term
     * @param estimatedFromYear as {@link HeldAssetsView.Lot#estimatedFromYear()}
     * @param broker where it is held (W-925)
     * @param accountHolder whose it is, by name (W-925)
     * @param stockName as {@link HeldAssetsView.Lot#stockName()} (W-925)
     * @param instrumentKind as {@link HeldAssetsView.Lot#instrumentKind()} (W-925)
     */
    public record HeldLot(String stockCode, double quantity, LocalDate acquiredOn, String term, String termRow, Integer monthsRead,
            String refusal, HeldLotNoteReason refusalReason, String estimatedFromYear, String broker, String accountHolder, String stockName,
            InstrumentKind instrumentKind) {
    }
}
