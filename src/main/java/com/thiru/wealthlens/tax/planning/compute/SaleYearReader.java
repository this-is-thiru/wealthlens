package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.portfolio.profitloss.dto.SoldStock;
import com.thiru.wealthlens.portfolio.trade.dto.TradeHolder;
import com.thiru.wealthlens.portfolio.trade.dto.TriedSale;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.tax.engine.api.ComputedTax;
import com.thiru.wealthlens.tax.engine.api.NextYear;
import com.thiru.wealthlens.tax.engine.api.RegimeComparison;
import com.thiru.wealthlens.tax.engine.api.TaxCalculator;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.tax.planning.portfolio.CapitalGainsAdapter;
import com.thiru.wealthlens.tax.planning.portfolio.GiftedSaleIncome;
import com.thiru.wealthlens.tax.planning.profile.TaxProfileService;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfile;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import com.thiru.wealthlens.tax.planning.workspace.OnboardingStep;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Reads a draft's year as it stands, and as it would stand while sales are tried (W-957 to W-965). */
@Component
@RequiredArgsConstructor
class SaleYearReader {

    /** Stated beside {@link DraftComputationService#NOT_INCLUDED} with any sale that is only tried. */
    static final List<String> NOT_INCLUDED = List.of(
            "The oldest units go first within a broker and account holder; a newer purchase cannot be picked",
            "A sale on a later day is charged at the rates on file today",
            "A loss can be disallowed if you buy the units back, or sell around a dividend or bonus; that is not worked out here, so ask a"
                    + " tax expert",
            DraftComputationService.INTEREST_LEFT_OUT);

    static final String SMALL_CHANGES = "A change of less than ₹10 in the tax is not counted: rounding alone moves it by a rupee or two";

    /** Total income is rounded before it is taxed, so an untaxed gain still moves the bill a little either way. */
    private static final Money COUNTED_FROM = Money.TEN;

    private final DraftService draftService;
    private final TaxProfileService taxProfileService;
    private final EngineInputsAssembler assembler;
    private final DraftComputationService computationService;
    private final CapitalGainsAdapter capitalGainsAdapter;
    private final TaxCalculator taxCalculator;
    private final TaxLaw taxLaw;
    private final NextYear nextYear;
    private final Clock clock;

    /** Whose year sales are tried on, read once. */
    record Year(String email, DraftService.OwnedDraft owned, TaxpayerProfile profile, TradeHolder holder, TaxYearId id, LocalDate today) {

        boolean isCoarse() {
            return !owned.inputs().onboarding().answered().containsAll(EnumSet.allOf(OnboardingStep.class));
        }
    }

    /** The year as it stands, and its figures. */
    record Standing(EngineInputsAssembler.Assembled assembled, DraftWhatIf.Side side) {
    }

    /**
     * The year while sales stand, each purchase they took from in a bucket of its own.
     *
     * @param assembled the whole year, its gains those buckets
     * @param sold what each bucket sold, in the same order
     * @param gainsAlone the same gains with nothing else of the year, which a gain and a term are read from
     * @param gains each bucket's gain, in the same order
     */
    record SoldYear(EngineInputsAssembler.Assembled assembled, List<SoldStock> sold, EngineInputs gainsAlone, List<ComputedTax.Bucket> gains,
            Set<String> salesOfGivers) {

        List<CapitalGainsInput.Bucket> buckets() {
            return assembled.inputs().capitalGains().buckets();
        }

        /** The buckets of one sale in the order it took their lots, which is not the order the year's rows are stored in. */
        List<Integer> bucketsOf(TriedSale sale) {
            if (salesOfGivers.contains(sale.transactionId())) {
                throw new BadRequestException("Some of these shares were a gift whose gain or loss the law counts as the giver's, so this sale"
                        + " would change the giver's tax, not this person's");
            }
            return IntStream.range(0, sold.size()).filter(index -> sale.transactionId().equals(sold.get(index).saleTransactionId())).boxed()
                    .sorted(Comparator.comparingInt(index -> sale.lotIds().indexOf(sold.get(index).sourceLotId()))).toList();
        }
    }

    /**
     * @throws IllegalArgumentException if the draft is not this account's or is not ready to compute, or its taxpayer takes no trades
     */
    Year year(String email, String draftId) {
        DraftService.OwnedDraft owned = draftService.ownedDraft(email, draftId);
        TaxpayerProfile profile = taxProfileService.owned(email, owned.draft().getProfileId());
        return new Year(email, owned, profile, profile.tradeHolder().orElseThrow(TradesTakenRefusal::noHolder),
                TaxYearId.of(owned.draft().getTaxYearStart()), LocalDate.now(clock));
    }

    /** The day asked for, or today; refused where it is not one left of the draft's year. */
    LocalDate dayOf(Year year, Optional<LocalDate> asked) {
        LocalDate soldOn = asked.orElse(year.today());
        if (soldOn.isBefore(year.today()) || soldOn.isAfter(year.id().endsOn())) {
            throw new BadRequestException("A sale is tried on a day from today, " + year.today() + ", to the last of the draft's year, "
                    + year.id().endsOn() + "; " + soldOn + " is not one");
        }
        return soldOn;
    }

    Standing standing(Year year) {
        EngineInputsAssembler.Assembled assembled = assembled(year);
        return new Standing(assembled, computationService.side(assembled));
    }

    /** Called while the sales stand. */
    SoldYear soldYear(Year year) {
        EngineInputsAssembler.Assembled assembled = assembled(year);
        CapitalGainsAdapter.PortfolioSales sales = capitalGainsAdapter.salesFor(year.email(), year.holder(), year.id());
        CapitalGainsInput gains = sales.gains().input();
        EngineInputs gainsAlone = assembler.forCapitalGains(year.profile(), year.id(), taxLaw.defaultRegime(year.id()), year.id().endsOn(), gains);
        return new SoldYear(assembled.with(gains.withIntradayTrades(assembled.inputs().capitalGains().intradayTrades())), sales.sold(),
                gainsAlone, taxCalculator.gains(gainsAlone), salesOfGivers(year, year.id()));
    }

    /** What this person sells of a gift but the giver is taxed on (W-968). */
    private Set<String> salesOfGivers(Year year, TaxYearId soldIn) {
        return capitalGainsAdapter.giftedSalesFor(year.email(), year.holder(), soldIn).stream()
                .filter(sale -> sale.isCountedForGiver() && sale.receiverHolderId().equals(year.holder().accountHolderId()))
                .map(GiftedSaleIncome::saleTransactionId).collect(Collectors.toSet());
    }

    /** The year after {@code thisYear}, with the losses it leaves and {@code gains} as that year's own (W-965). */
    EngineInputsAssembler.Assembled nextYear(EngineInputsAssembler.Assembled thisYear, CapitalGainsInput gains) {
        EngineInputs standing = assembler.asItStands(thisYear).inputs();
        return thisYear.with(nextYear.inputs(standing, taxCalculator.capitalLossesToCarry(standing), gains));
    }

    /** As {@link #soldYear}, for sales that stand in the year after {@code thisYear}. */
    SoldYear soldNextYear(Year year, EngineInputsAssembler.Assembled thisYear) {
        TaxYearId next = NextYear.after(year.id());
        CapitalGainsAdapter.PortfolioSales sales = capitalGainsAdapter.salesFor(year.email(), year.holder(), next);
        CapitalGainsInput gains = sales.gains().input();
        EngineInputs gainsAlone = assembler.forCapitalGains(year.profile(), next, taxLaw.defaultRegime(year.id()), next.endsOn(), gains);
        return new SoldYear(nextYear(thisYear, gains), sales.sold(), gainsAlone, nextYear.calculator().gains(gainsAlone), salesOfGivers(year, next));
    }

    /** The next year's figures, staying in the regime this year stands on; {@code next} is what {@link #nextYear} answered. */
    DraftWhatIf.Side nextYearSide(EngineInputsAssembler.Assembled next) {
        TaxCalculator calculator = nextYear.calculator();
        RegimeComparison comparison = calculator.compareRegimes(next.inputs());
        DraftWhatIf.RegimeFigures standing = nextYearFigures(calculator, next, next.inputs().regime());
        DraftWhatIf.RegimeFigures cheapest = standing.regime().equals(comparison.chosen()) ? standing
                : nextYearFigures(calculator, next, new RegimeCode(comparison.chosen()));
        return new DraftWhatIf.Side(standing, cheapest, comparison.priced());
    }

    private DraftWhatIf.RegimeFigures nextYearFigures(TaxCalculator calculator, EngineInputsAssembler.Assembled next, RegimeCode regime) {
        ComputedTax.Figures figures = calculator.compute(next.inputs().under(regime)).figures();
        return new DraftWhatIf.RegimeFigures(regime.value(), taxLaw.regimeName(TaxYearId.of(next.draft().getTaxYearStart()), regime.value()),
                figures.totalIncome(), figures.bill());
    }

    private EngineInputsAssembler.Assembled assembled(Year year) {
        return assembler.assemble(year.email(), year.owned(), taxLaw.defaultRegime(year.id()), year.today());
    }

    /** One sale's figures, {@code after} being the year they are the difference to. */
    SaleWhatIf.Sale sale(SoldYear year, TriedSale tried, DraftWhatIf.Side before, DraftWhatIf.Side after) {
        List<Integer> lots = year.bucketsOf(tried);
        Money saleValue = sum(lots.stream().map(index -> year.buckets().get(index).consideration()));
        Money charges = sum(lots.stream().flatMap(index -> year.buckets().get(index).charges().stream())
                .filter(charge -> charge.side() == CapitalGainsInput.ChargeSide.TRANSFER).map(CapitalGainsInput.Charge::amount));
        DraftWhatIf.Change change = DraftWhatIf.Change.between(before, after);
        return new SaleWhatIf.Sale(year.buckets().get(lots.getFirst()).facts().transferredOn(),
                lots.stream().map(index -> RealisedSale.of(year.sold().get(index), year.buckets().get(index), year.gains().get(index))).toList(),
                saleValue, charges, tried.chargesPriced(), after, change, saleValue.minus(charges).minus(change.asItStands()),
                tried.fundSharesFrom());
    }

    DraftWhatIf.Side side(EngineInputsAssembler.Assembled assembled) {
        return computationService.side(assembled);
    }

    /** The bill alone, in the regime the person stands in, for trying many quantities. */
    Money bill(EngineInputsAssembler.Assembled assembled) {
        return taxCalculator.compute(assembler.asItStands(assembled).inputs()).figures().bill();
    }

    /** The year's capital loss its gains did not take. */
    Money lossLeft(EngineInputsAssembler.Assembled assembled) {
        return taxCalculator.capitalLossLeft(assembler.asItStands(assembled).inputs());
    }

    Optional<String> says(Year year) {
        return year.isCoarse() ? Optional.of(computationService.coarseSentence(year.id())) : Optional.empty();
    }

    /** What the figures leave out: the caller's own lines, then every tried sale's, then every computation's. */
    static List<String> notIncluded(String... own) {
        return Stream.of(Stream.of(own), NOT_INCLUDED.stream(), DraftComputationService.NOT_INCLUDED.stream()).flatMap(lines -> lines).toList();
    }

    /** Whether a bill rose, rounding aside. */
    static boolean raises(Money change) {
        return !change.isLessThan(COUNTED_FROM);
    }

    /** Whether a bill fell, rounding aside. */
    static boolean cuts(Money change) {
        return raises(Money.ZERO.minus(change));
    }

    static Money sum(Stream<Money> amounts) {
        return amounts.reduce(Money.ZERO, Money::plus);
    }
}
