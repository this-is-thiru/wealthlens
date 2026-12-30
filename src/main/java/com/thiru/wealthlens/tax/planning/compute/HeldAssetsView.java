package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import java.time.LocalDate;
import java.util.List;

/**
 * The lots a holder still holds, each with the term a sale on one date would have by the year's rows, and each stock's
 * quantity by term (W-262): what {@code portfolio}'s one-year split answered before the term left it (D-362, D-370). A
 * what-if on a date, never a sale, so nothing here is a gain or a tax.
 *
 * @param asOf the date the lots are read as if sold on
 * @param lots the lots listed, those of one term where one was asked for
 * @param totals each listed stock's quantity by term, over all of that stock's lots
 */
public record HeldAssetsView(LocalDate asOf, List<Lot> lots, List<StockTotal> totals) {

    public HeldAssetsView {
        lots = List.copyOf(lots);
        totals = List.copyOf(totals);
    }

    /**
     * One held lot.
     *
     * @param stockCode what it is
     * @param broker the broker it is held with; null where none is recorded
     * @param accountHolder whose account holds it, by the name the register gives that holder (W-502b)
     * @param quantity how much is still held
     * @param acquiredOn since when
     * @param term the term if sold on {@code asOf}; null where {@code note} says why the rows give none
     * @param termRow the row that decided it
     * @param monthsRead that row's holding period
     * @param longTermFrom the first day a sale is long-term; null where no term is given, or the year deciding it is not known
     * @param note why there is no term or no date, as a sentence; null where both are given
     * @param noteReason the note as a code (W-816); null where there is no note
     * @param estimatedFromYear the earlier year, such as {@code 2025-2026}, whose fund shares were read since the year's own are not
     *     registered (W-650a): the term may change once they are; null where nothing was estimated
     * @param saleRoutes a gold bond's term each way it can leave the holder; null for any other asset
     * @param stockName the stock's name on file (W-917); null while it has none
     * @param instrumentKind what the stock is, as on file now (W-917); null while its kind is not on file
     */
    public record Lot(String stockCode, String broker, String accountHolder, double quantity, LocalDate acquiredOn, String term,
            String termRow, Integer monthsRead, LocalDate longTermFrom, String note, HeldLotNoteReason noteReason,
            String estimatedFromYear, SaleRoutes saleRoutes, String stockName, InstrumentKind instrumentKind) {
    }

    /**
     * A gold bond's term sold on an exchange, and off one, as a redemption is: the rows give the two different holding periods (W-650a).
     */
    public record SaleRoutes(RouteTerm onExchange, RouteTerm offExchange) {
    }

    /** What the rows give one route; each part as {@link Lot} gives it. */
    public record RouteTerm(String term, String termRow, Integer monthsRead, LocalDate longTermFrom, String note,
            HeldLotNoteReason noteReason) {
    }

    /**
     * One stock's held quantity by term.
     *
     * @param quantityWithoutTerm what the rows give no term for, so the three add up to all that is held
     * @param stockName as {@link Lot} gives it
     * @param instrumentKind as {@link Lot} gives it
     */
    public record StockTotal(String stockCode, double longTermQuantity, double shortTermQuantity, double quantityWithoutTerm,
            String stockName, InstrumentKind instrumentKind) {
    }
}
