package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.portfolio.trade.dto.SaleToTry;
import com.thiru.wealthlens.portfolio.trade.service.SaleTrial;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Finds how many units of a holding can be sold before the year's tax goes up (W-959). The sale of every unit is tried once; the bill of
 * each smaller sale is worked out from its lots, and the quantity found is then tried itself, since a charge that does not grow with the
 * units, such as the depository's, weighs more on fewer. So the units answered are always a sale that was tried.
 */
@Service
@RequiredArgsConstructor
public class UnitsBeforeTaxService {

    private final SaleYearReader reader;
    private final SaleTrial saleTrial;

    /** A sale tried: its figures, what it was charged by code, and the year it was read from. */
    private record Trial(SaleWhatIf.Sale sale, BigDecimal units, Map<String, Money> charges, SaleYearReader.SoldYear year, List<Integer> lots) {

        boolean raisesTax() {
            return SaleYearReader.raises(sale.change().asItStands());
        }
    }

    /** The quantity found, and its sale where there is one. */
    private record Found(BigDecimal units, Optional<SaleWhatIf.Sale> sale) {
    }

    /**
     * @throws IllegalArgumentException if the draft is not this account's or is not ready to compute, its taxpayer takes no trades, the day is
     *     not one left of the draft's year, or a sale of the holding would be refused if it were made
     */
    public UnitsBeforeTax unitsBeforeTax(String email, String draftId, UnitsBeforeTaxRequest request) {
        SaleYearReader.Year year = reader.year(email, draftId);
        LocalDate soldOn = reader.dayOf(year, Optional.ofNullable(request.soldOn()));
        DraftWhatIf.Side before = reader.standing(year).side();
        SaleToTry everyUnit = request.everyUnitOn(soldOn);
        Trial all = attempt(year, everyUnit, before);
        Found found = search(year, everyUnit, before, all);
        return new UnitsBeforeTax(year.owned().draft().getCurrentRevision(), soldOn, all.units().doubleValue(), found.units().doubleValue(),
                before, found.sale(), all.sale(), year.isCoarse(), reader.says(year),
                SaleYearReader.notIncluded("The price is the one you entered", SaleYearReader.SMALL_CHANGES,
                        "Only whole units are looked at, unless every unit can be sold"));
    }

    private Trial attempt(SaleYearReader.Year year, SaleToTry sale, DraftWhatIf.Side before) {
        return saleTrial.whileSold(year.email(), year.holder(), sale, tried -> {
            SaleYearReader.SoldYear sold = reader.soldYear(year);
            List<Integer> lots = sold.bucketsOf(tried);
            Map<String, Money> charges = lots.stream().flatMap(index -> sold.buckets().get(index).charges().stream())
                    .filter(charge -> charge.side() == CapitalGainsInput.ChargeSide.TRANSFER)
                    .collect(Collectors.toMap(CapitalGainsInput.Charge::code, CapitalGainsInput.Charge::amount, Money::plus));
            BigDecimal units = lots.stream().map(index -> unitsOf(sold, index)).reduce(BigDecimal.ZERO, BigDecimal::add);
            return new Trial(reader.sale(sold, tried, before, reader.side(sold.assembled())), units, charges, sold, lots);
        });
    }

    private static BigDecimal unitsOf(SaleYearReader.SoldYear year, int index) {
        return BigDecimal.valueOf(year.sold().get(index).quantity());
    }

    /**
     * Narrows between a quantity known not to raise the bill and one that does. Each trial's own charges give the next guess, and the
     * search ends once they say one more unit would raise it.
     */
    private Found search(SaleYearReader.Year year, SaleToTry everyUnit, DraftWhatIf.Side before, Trial all) {
        Money billBefore = before.asItStands().bill();
        BigDecimal guess = mostUnits(all, all, billBefore);
        if (!all.raisesTax() && guess.compareTo(all.units()) == 0) {
            return new Found(all.units(), Optional.of(all.sale()));
        }
        Found most = new Found(BigDecimal.ZERO, Optional.empty());
        long fits = 0;
        long raises = wholeUnitsCovering(all.units());
        while (raises - fits > 1) {
            long next = Math.clamp(guess.longValue(), fits + 1, raises - 1);
            Trial tried = attempt(year, everyUnit.of(next), before);
            if (tried.raisesTax()) {
                raises = next;
            } else {
                fits = next;
                most = new Found(tried.units(), Optional.of(tried.sale()));
            }
            guess = mostUnits(all, tried, billBefore);
            if (guess.longValue() == fits) {
                return most;
            }
        }
        return most;
    }

    private static long wholeUnitsCovering(BigDecimal units) {
        long whole = units.longValue();
        return BigDecimal.valueOf(whole).compareTo(units) < 0 ? whole + 1 : whole;
    }

    /**
     * The most units whose sale does not raise the bill, were they charged at {@code charged}'s rate a unit. Within one lot the gain only
     * rises or only falls with the units, so the lot that first raises the bill is found by whole lots and the unit by halving.
     */
    private BigDecimal mostUnits(Trial all, Trial charged, Money billBefore) {
        BigDecimal below = BigDecimal.ZERO;
        for (int index : all.lots()) {
            BigDecimal end = below.add(unitsOf(all.year(), index));
            if (raises(all, charged, end, billBefore)) {
                return lastWholeUnit(all, charged, below, end, billBefore);
            }
            below = end;
        }
        return all.units();
    }

    private BigDecimal lastWholeUnit(Trial all, Trial charged, BigDecimal below, BigDecimal end, Money billBefore) {
        long fits = below.longValue();
        long raises = wholeUnitsCovering(end);
        while (raises - fits > 1) {
            long middle = fits + (raises - fits) / 2;
            if (raises(all, charged, BigDecimal.valueOf(middle), billBefore)) {
                raises = middle;
            } else {
                fits = middle;
            }
        }
        return BigDecimal.valueOf(fits);
    }

    private boolean raises(Trial all, Trial charged, BigDecimal units, Money billBefore) {
        CapitalGainsInput gains = all.year().assembled().inputs().capitalGains();
        Set<Integer> untouched = new HashSet<>();
        BigDecimal left = units;
        for (int index : all.lots()) {
            BigDecimal held = unitsOf(all.year(), index);
            BigDecimal taken = left.min(held);
            left = left.subtract(taken);
            if (taken.signum() == 0) {
                untouched.add(index);
            } else {
                gains = GainsInPart.taking(gains, index, taken.divide(held, Money.CALC), chargesOn(charged, taken));
            }
        }
        return SaleYearReader.raises(reader.bill(all.year().assembled().with(GainsInPart.without(gains, untouched))).minus(billBefore));
    }

    private static List<CapitalGainsInput.Charge> chargesOn(Trial charged, BigDecimal taken) {
        BigDecimal share = taken.divide(charged.units(), Money.CALC);
        return charged.charges().entrySet().stream().map(charge -> new CapitalGainsInput.Charge(CapitalGainsInput.ChargeSide.TRANSFER,
                charge.getKey(), GainsInPart.partOf(charge.getValue(), share))).toList();
    }
}
