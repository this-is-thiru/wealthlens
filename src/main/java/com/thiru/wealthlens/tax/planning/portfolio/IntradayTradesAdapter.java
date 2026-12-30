package com.thiru.wealthlens.tax.planning.portfolio;

import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.trade.dto.IntradayTradeDay;
import com.thiru.wealthlens.portfolio.trade.dto.TradeHolder;
import com.thiru.wealthlens.portfolio.trade.service.IntradayTradesService;
import com.thiru.wealthlens.shared.util.math.DoubleUtil;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.Charge;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.ChargeSide;
import com.thiru.wealthlens.tax.engine.input.IntradayTrade;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.planning.workspace.ComputationRefusal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Turns {@code portfolio}'s intraday days into the engine's intraday trades (W-621, D-1556). Apart from
 * {@link CapitalGainsAdapter}, because they are business income and the capital gains view must not wait on them.
 */
@Component
@RequiredArgsConstructor
public class IntradayTradesAdapter {

    private final IntradayTradesService intradayTradesService;
    private final InstrumentService instrumentService;

    /**
     * The intraday trades of {@code email} that {@code holder} takes for {@code year}.
     *
     * @throws IllegalArgumentException if a day's bought and sold quantities differ, since the rest may be a delivery trade
     *     recorded as intraday (C1a), or a trade's charges are incomplete
     */
    public List<IntradayTrade> tradesFor(String email, TradeHolder holder, TaxYearId year) {
        return intradayTradesService.tradesFor(email, new FinancialYear(year.startYear()).label(), holder).stream()
                .map(this::engineTrade)
                .toList();
    }

    private IntradayTrade engineTrade(IntradayTradeDay day) {
        if (!DoubleUtil.equal(day.quantityBought(), day.quantitySold())) {
            throw ComputationRefusal.notMatched(day,
                    Optional.ofNullable(instrumentService.namesOf(Set.of(day.stockCode())).get(day.stockCode())));
        }
        List<Charge> charges = new ArrayList<>(CapitalGainsAdapter.chargesOf(ChargeSide.ACQUISITION, day.acquisition()));
        charges.addAll(CapitalGainsAdapter.chargesOf(ChargeSide.TRANSFER, day.transfer()));
        return new IntradayTrade(day.stockCode(), day.tradedOn(), MoneyBridge.fromTMoney(day.considerationRupees()),
                MoneyBridge.fromTMoney(day.purchaseRupees()), charges);
    }
}
