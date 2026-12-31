package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.portfolio.trade.dto.SaleToTry;
import com.thiru.wealthlens.portfolio.trade.service.SaleTrial;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.tax.engine.api.TaxCalculator;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Tries a sale on a draft (W-957) and the same sale once its units are long-term (W-958): each is made by {@link SaleTrial}, the year
 * read and computed while it stands, and undone. Not transactional itself, since the trial's transaction is always rolled back.
 */
@Service
@RequiredArgsConstructor
public class SaleWhatIfService {

    private final SaleYearReader reader;
    private final SaleTrial saleTrial;
    private final TaxCalculator taxCalculator;

    /** A sale tried, and when all of its units are long-term or why no day is given. */
    private record Attempt(SaleWhatIf.Sale sale, Optional<LocalDate> longTermFrom, String noDay) {
    }

    /**
     * @throws IllegalArgumentException if the draft is not this account's or is not ready to compute, its taxpayer takes no trades, the day is
     *     not one left of the draft's year, or the sale would be refused if it were made
     */
    public SaleWhatIf trySale(String email, String draftId, SaleWhatIfRequest request) {
        SaleYearReader.Year year = reader.year(email, draftId);
        SaleToTry asked = request.on(reader.dayOf(year, Optional.ofNullable(request.soldOn())));
        DraftWhatIf.Side before = reader.standing(year).side();
        Attempt attempt = attempt(year, asked, before);
        return new SaleWhatIf(year.owned().draft().getCurrentRevision(), before, attempt.sale(), waiting(year, asked, before, attempt),
                year.isCoarse(), reader.says(year),
                SaleYearReader.notIncluded("The price is the one you entered, and waiting assumes it stays the same"));
    }

    private Attempt attempt(SaleYearReader.Year year, SaleToTry sale, DraftWhatIf.Side before) {
        return saleTrial.whileSold(year.email(), year.holder(), sale, tried -> {
            SaleYearReader.SoldYear sold = reader.soldYear(year);
            return turning(year, reader.sale(sold, tried, before, reader.side(sold.assembled())), sold.gainsAlone());
        });
    }

    /** The first day every unit sold is long-term, from the same rows its gain was read by. */
    private Attempt turning(SaleYearReader.Year year, SaleWhatIf.Sale sale, EngineInputs inputs) {
        if (sale.lots().stream().anyMatch(lot -> lot.term().isEmpty())) {
            return new Attempt(sale, Optional.empty(), "The year's rules give these units no term, so waiting changes nothing they decide");
        }
        List<Optional<LocalDate>> days = sale.lots().stream()
                .map(lot -> taxCalculator.termIfSold(inputs, lot.facts()).longTermFrom()).toList();
        if (days.stream().anyMatch(Optional::isEmpty)) {
            return new Attempt(sale, Optional.empty(), "Some of these units stay short-term however long they are held");
        }
        Optional<LocalDate> last = days.stream().flatMap(Optional::stream).max(LocalDate::compareTo);
        if (last.filter(day -> day.isAfter(year.id().endsOn())).isPresent()) {
            return new Attempt(sale, Optional.empty(), "Some of these units turn long-term only after " + year.id().endsOn()
                    + ", under the rules of a later year; a sale is tried within the draft's year alone");
        }
        return new Attempt(sale, last, null);
    }

    private SaleWhatIf.Waiting waiting(SaleYearReader.Year year, SaleToTry asked, DraftWhatIf.Side before, Attempt now) {
        if (now.longTermFrom().isEmpty()) {
            return new SaleWhatIf.Waiting(Optional.empty(), Optional.empty(), Optional.of(now.noDay()));
        }
        LocalDate longTermFrom = now.longTermFrom().get();
        if (!longTermFrom.isAfter(asked.soldOn())) {
            return new SaleWhatIf.Waiting(now.longTermFrom(), Optional.empty(), Optional.of("Every unit sold is long-term already"));
        }
        try {
            return new SaleWhatIf.Waiting(now.longTermFrom(), Optional.of(attempt(year, asked.on(longTermFrom), before).sale()), Optional.empty());
        } catch (ExplainedRefusalException refused) {
            return new SaleWhatIf.Waiting(now.longTermFrom(), Optional.empty(), Optional.of(refused.getMessage()));
        }
    }
}
