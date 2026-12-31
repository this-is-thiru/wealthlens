package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.portfolio.trade.dto.SaleToTry;
import com.thiru.wealthlens.portfolio.trade.dto.TriedSale;
import com.thiru.wealthlens.portfolio.trade.service.SaleTrial;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.assemble.EngineInputsAssembler;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Tells which loss sales cut a year's tax and which only meet gains that bore none (W-960). Every sale is tried in one undone transaction;
 * each by itself is then the same year without the others' lots.
 */
@Service
@RequiredArgsConstructor
public class LossSalesService {

    private final SaleYearReader reader;
    private final SaleTrial saleTrial;

    /** The year with every sale made, and each sale in the order asked for. */
    private record AllSold(SaleYearReader.SoldYear year, List<TriedSale> sales) {
    }

    /**
     * @throws IllegalArgumentException if a holding is named twice, the draft is not this account's or is not ready to compute, its taxpayer
     *     takes no trades, the day is not one left of the draft's year, or a sale would be refused if it were made
     */
    public LossSales lossSales(String email, String draftId, LossSalesRequest request) {
        requireEachOnce(request.holdings());
        SaleYearReader.Year year = reader.year(email, draftId);
        LocalDate soldOn = reader.dayOf(year, Optional.ofNullable(request.soldOn()));
        SaleYearReader.Standing before = reader.standing(year);
        List<SaleToTry> asked = request.holdings().stream().map(holding -> holding.on(soldOn)).toList();
        AllSold all = saleTrial.whileAllSold(year.email(), year.holder(), asked, tried -> new AllSold(reader.soldYear(year), tried));
        Money lossBefore = reader.lossLeft(before.assembled());
        List<LossSales.OneSale> sales = IntStream.range(0, asked.size())
                .mapToObj(index -> byItself(asked.get(index), all, all.sales().get(index), before.side(), lossBefore)).toList();
        DraftWhatIf.Side after = reader.side(all.year().assembled());
        return new LossSales(year.owned().draft().getCurrentRevision(), before.side(), sales,
                new LossSales.AllSales(after, DraftWhatIf.Change.between(before.side(), after), reader.lossLeft(all.year().assembled())),
                year.isCoarse(), reader.says(year), SaleYearReader.notIncluded("The prices are the ones you entered", SaleYearReader.SMALL_CHANGES,
                        "A loss left over is carried to later years only where the return is filed in time"));
    }

    private static void requireEachOnce(List<LossSalesRequest.PricedHolding> holdings) {
        Set<String> named = new HashSet<>();
        holdings.stream().filter(holding -> !named.add(holding.stockCode() + " with " + holding.brokerName())).findFirst().ifPresent(twice -> {
            throw new BadRequestException(twice.stockCode() + " with " + twice.brokerName() + " is named twice; give its units once");
        });
    }

    private LossSales.OneSale byItself(SaleToTry asked, AllSold all, TriedSale tried, DraftWhatIf.Side before, Money lossBefore) {
        EngineInputsAssembler.Assembled alone = without(all, tried);
        SaleWhatIf.Sale sale = reader.sale(all.year(), tried, before, reader.side(alone));
        Money gain = SaleYearReader.sum(sale.lots().stream().map(RealisedSale::gain));
        Money loss = Money.ZERO.minus(gain).floorAtZero();
        Money left = Money.min(reader.lossLeft(alone).minus(lossBefore).floorAtZero(), loss);
        Money setOff = loss.minus(left);
        return new LossSales.OneSale(asked.stockCode(), asked.brokerName(), sale, gain, setOff, left,
                useOf(loss, setOff, sale.change().asItStands()));
    }

    /** The year with this sale alone of those tried. */
    private static EngineInputsAssembler.Assembled without(AllSold all, TriedSale kept) {
        CapitalGainsInput gains = all.year().assembled().inputs().capitalGains();
        Set<Integer> others = all.sales().stream().filter(sale -> !sale.equals(kept)).flatMap(sale -> all.year().bucketsOf(sale).stream())
                .collect(Collectors.toSet());
        return all.year().assembled().with(GainsInPart.without(gains, others));
    }

    private static LossSales.LossUse useOf(Money loss, Money setOff, Money change) {
        if (!loss.isGreaterThan(Money.ZERO)) {
            return LossSales.LossUse.NO_LOSS;
        }
        if (SaleYearReader.cuts(change)) {
            return LossSales.LossUse.CUTS_TAX;
        }
        return setOff.isGreaterThan(Money.ZERO) ? LossSales.LossUse.MEETS_UNTAXED_GAINS : LossSales.LossUse.LEFT_OVER;
    }
}
