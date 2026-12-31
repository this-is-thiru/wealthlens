package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.portfolio.trade.dto.SaleToTry;
import com.thiru.wealthlens.portfolio.trade.dto.TradeHolder;
import com.thiru.wealthlens.portfolio.trade.dto.TriedSale;
import com.thiru.wealthlens.portfolio.trade.service.SaleTrial;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.tax.engine.api.ComputedTax;
import com.thiru.wealthlens.tax.engine.api.TaxCalculator;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.tax.planning.portfolio.CapitalGainsAdapter;
import com.thiru.wealthlens.tax.planning.profile.TaxProfileService;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfile;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import com.thiru.wealthlens.tax.planning.workspace.OnboardingStep;
import java.time.Clock;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Tries a sale on a draft (W-957) and the same sale once its units are long-term (W-958): each is made by {@link SaleTrial}, the year
 * read and computed while it stands, and undone. Not transactional itself, since the trial's transaction is always rolled back.
 */
@Service
@RequiredArgsConstructor
public class SaleWhatIfService {

    /** Stated beside {@link DraftComputationService#NOT_INCLUDED} with a sale that is only tried. */
    static final List<String> SALE_NOT_INCLUDED = List.of(
            "The price is the one you entered, and waiting assumes it stays the same",
            "The oldest units go first within a broker and account holder; a newer purchase cannot be picked",
            "A sale on a later day is charged at the rates on file today",
            "A loss can be disallowed if you buy the units back, or sell around a dividend or bonus; that is not worked out here, so ask a"
                    + " tax expert",
            DraftComputationService.INTEREST_LEFT_OUT);

    private final DraftService draftService;
    private final TaxProfileService taxProfileService;
    private final EngineInputsAssembler assembler;
    private final DraftComputationService computationService;
    private final CapitalGainsAdapter capitalGainsAdapter;
    private final SaleTrial saleTrial;
    private final TaxCalculator taxCalculator;
    private final TaxLaw taxLaw;
    private final Clock clock;

    /** Whose year the sale is tried on, read once. */
    private record Year(String email, DraftService.OwnedDraft owned, TaxpayerProfile profile, TradeHolder holder, TaxYearId id, LocalDate today) {
    }

    /** A sale tried, and when all of its units are long-term or why no day is given. */
    private record Attempt(SaleWhatIf.Sale sale, Optional<LocalDate> longTermFrom, String noDay) {
    }

    /**
     * @throws IllegalArgumentException if the draft is not this account's or is not ready to compute, its taxpayer takes no trades, the day is
     *     not one left of the draft's year, or the sale would be refused if it were made
     */
    public SaleWhatIf trySale(String email, String draftId, SaleWhatIfRequest request) {
        DraftService.OwnedDraft owned = draftService.ownedDraft(email, draftId);
        TaxpayerProfile profile = taxProfileService.owned(email, owned.draft().getProfileId());
        Year year = new Year(email, owned, profile, profile.tradeHolder().orElseThrow(TradesTakenRefusal::noHolder),
                TaxYearId.of(owned.draft().getTaxYearStart()), LocalDate.now(clock));
        SaleToTry asked = request.on(Optional.ofNullable(request.soldOn()).orElse(year.today()));
        requireLeftOfTheYear(year, asked.soldOn());
        DraftWhatIf.Side before = sideOf(year);
        Attempt attempt = attempt(year, asked, before);
        boolean coarse = !owned.inputs().onboarding().answered().containsAll(EnumSet.allOf(OnboardingStep.class));
        return new SaleWhatIf(owned.draft().getCurrentRevision(), before, attempt.sale(), waiting(year, asked, before, attempt), coarse,
                coarse ? Optional.of(computationService.coarseSentence(year.id())) : Optional.empty(),
                Stream.concat(SALE_NOT_INCLUDED.stream(), DraftComputationService.NOT_INCLUDED.stream()).toList());
    }

    private static void requireLeftOfTheYear(Year year, LocalDate soldOn) {
        if (soldOn.isBefore(year.today()) || soldOn.isAfter(year.id().endsOn())) {
            throw new BadRequestException("A sale is tried on a day from today, " + year.today() + ", to the last of the draft's year, "
                    + year.id().endsOn() + "; " + soldOn + " is not one");
        }
    }

    private DraftWhatIf.Side sideOf(Year year) {
        return computationService.side(assembler.assemble(year.email(), year.owned(), taxLaw.defaultRegime(year.id()), year.today()));
    }

    private Attempt attempt(Year year, SaleToTry sale, DraftWhatIf.Side before) {
        return saleTrial.whileSold(year.email(), year.holder(), sale, tried -> read(year, sale, before, tried));
    }

    private Attempt read(Year year, SaleToTry asked, DraftWhatIf.Side before, TriedSale tried) {
        DraftWhatIf.Side after = sideOf(year);
        CapitalGainsAdapter.PortfolioSales sales = capitalGainsAdapter.salesFor(year.email(), year.holder(), year.id());
        List<CapitalGainsInput.Bucket> recorded = sales.gains().input().buckets();
        EngineInputs inputs = assembler.forCapitalGains(year.profile(), year.id(), taxLaw.defaultRegime(year.id()), year.id().endsOn(),
                sales.gains().input());
        List<ComputedTax.Bucket> gains = taxCalculator.gains(inputs);
        List<Integer> sold = IntStream.range(0, recorded.size())
                .filter(index -> tried.transactionId().equals(sales.sold().get(index).saleTransactionId())).boxed().toList();
        Money saleValue = sum(sold.stream().map(index -> recorded.get(index).consideration()));
        Money charges = sum(sold.stream().flatMap(index -> recorded.get(index).charges().stream())
                .filter(charge -> charge.side() == CapitalGainsInput.ChargeSide.TRANSFER).map(CapitalGainsInput.Charge::amount));
        DraftWhatIf.Change change = DraftWhatIf.Change.between(before, after);
        SaleWhatIf.Sale sale = new SaleWhatIf.Sale(asked.soldOn(),
                sold.stream().map(index -> RealisedSale.of(sales.sold().get(index), recorded.get(index), gains.get(index))).toList(),
                saleValue, charges, tried.chargesPriced(), after, change, saleValue.minus(charges).minus(change.asItStands()),
                tried.fundSharesFrom());
        return turning(year, sale, inputs);
    }

    /** The first day every unit sold is long-term, from the same rows its gain was read by. */
    private Attempt turning(Year year, SaleWhatIf.Sale sale, EngineInputs inputs) {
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

    private SaleWhatIf.Waiting waiting(Year year, SaleToTry asked, DraftWhatIf.Side before, Attempt now) {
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

    private static Money sum(Stream<Money> amounts) {
        return amounts.reduce(Money.ZERO, Money::plus);
    }
}
