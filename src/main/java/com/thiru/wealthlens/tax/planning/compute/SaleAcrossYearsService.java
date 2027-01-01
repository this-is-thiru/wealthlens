package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.portfolio.trade.service.SaleTrial;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.tax.engine.api.NextYear;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.planning.assemble.EngineInputsAssembler;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Tries one sale in a draft's year and in the next, and works out both years for each (W-965). Not transactional itself, since the trial's
 * transaction is always rolled back.
 */
@Service
@RequiredArgsConstructor
public class SaleAcrossYearsService {

    static final List<String> NOT_INCLUDED = List.of("The price is the one you entered, and is taken to be the same on both days",
            "Next year's pay, homes, loans and payments are taken to be the same as this year's; a part year's pay stays a part year's",
            "A capital loss left this year is used next year only where this year's return is filed in time; a loss left from a house or a"
                    + " business is not taken into next year");

    static final String ESTIMATED = "Next year's rates and limits are a guess, this year's carried on, until its Finance Act is passed";

    private final SaleYearReader reader;
    private final SaleTrial saleTrial;
    private final NextYear nextYear;

    /**
     * @throws IllegalArgumentException if the draft is not this account's or is not ready to compute, its taxpayer takes no trades or has
     *     died, a day is not one of its year's left, or either sale would be refused if it were made
     */
    public SaleAcrossYears trySale(String email, String draftId, SaleAcrossYearsRequest request) {
        SaleYearReader.Year year = reader.year(email, draftId);
        TaxYearId next = NextYear.after(year.id());
        LocalDate thisDay = reader.dayOf(year, Optional.ofNullable(request.soldOn()));
        LocalDate nextDay = nextDay(next, Optional.ofNullable(request.soldNextYearOn()));
        SaleYearReader.Standing standing = reader.standing(year);
        SaleAcrossYears.BothYears noSale = SaleAcrossYears.BothYears.of(standing.side(), withNoSaleNext(standing.assembled(), next));
        SaleAcrossYears.Timing thisYearSale = saleTrial.whileSold(year.email(), year.holder(), request.on(thisDay), tried -> {
            SaleYearReader.SoldYear sold = reader.soldYear(year);
            DraftWhatIf.Side after = reader.side(sold.assembled());
            return SaleAcrossYears.Timing.of(reader.sale(sold, tried, noSale.thisYear(), after),
                    SaleAcrossYears.BothYears.of(after, withNoSaleNext(sold.assembled(), next)), noSale);
        });
        SaleAcrossYears.Timing nextYearSale = saleTrial.whileSold(year.email(), year.holder(), request.on(nextDay), tried -> {
            SaleYearReader.SoldYear sold = reader.soldNextYear(year, standing.assembled());
            DraftWhatIf.Side after = reader.nextYearSide(sold.assembled());
            return SaleAcrossYears.Timing.of(reader.sale(sold, tried, noSale.nextYear(), after),
                    SaleAcrossYears.BothYears.of(noSale.thisYear(), after), noSale);
        });
        boolean estimated = nextYear.isEstimated(next);
        return new SaleAcrossYears(year.owned().draft().getCurrentRevision(), next.label(), estimated, noSale, thisYearSale, nextYearSale,
                thisYearSale.years().bill().minus(nextYearSale.years().bill()), nextYear.heldOnce(standing.assembled().inputs()), year.isCoarse(),
                reader.says(year), SaleYearReader.notIncluded(Stream.concat(estimated ? Stream.of(ESTIMATED) : Stream.empty(), NOT_INCLUDED.stream())
                        .toArray(String[]::new)));
    }

    private DraftWhatIf.Side withNoSaleNext(EngineInputsAssembler.Assembled thisYear, TaxYearId next) {
        return reader.nextYearSide(reader.nextYear(thisYear, CapitalGainsInput.none(next.startsOn().atStartOfDay(ZoneOffset.UTC).toInstant(),
                "no-sale-next-year")));
    }

    private static LocalDate nextDay(TaxYearId next, Optional<LocalDate> asked) {
        LocalDate soldOn = asked.orElse(next.startsOn());
        if (soldOn.isBefore(next.startsOn()) || soldOn.isAfter(next.endsOn())) {
            throw new BadRequestException("The later sale is tried on a day of the next tax year, " + next.startsOn() + " to " + next.endsOn()
                    + "; " + soldOn + " is not one");
        }
        return soldOn;
    }
}
