package com.thiru.wealthlens.portfolio.profitloss.service;

import com.thiru.wealthlens.portfolio.charges.entity.model.ChargeSummaryReport;
import com.thiru.wealthlens.portfolio.charges.entity.model.MonthlyChargeSummary;
import com.thiru.wealthlens.portfolio.charges.entity.model.YearlyChargeSummary;
import com.thiru.wealthlens.portfolio.profitloss.entity.model.FinancialReport;
import com.thiru.wealthlens.portfolio.profitloss.entity.model.FortnightReport;
import com.thiru.wealthlens.portfolio.profitloss.entity.model.MonthlyReport;
import com.thiru.wealthlens.portfolio.profitloss.entity.model.RealisedProfits;
import com.thiru.wealthlens.portfolio.profitloss.entity.model.ReportModel;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.shared.util.money.TMoney;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * One financial year of several account holders added into one (W-728): every period's figures and charges, so each is the sum of the
 * figures the holders' own years show. The stored years are read, never changed.
 */
final class EveryHoldersProfits {

    private EveryHoldersProfits() {
    }

    static RealisedProfits sumOf(Collection<RealisedProfits> years) {
        RealisedProfits total = RealisedProfits.empty();
        for (RealisedProfits year : years) {
            year.getGainsByAssetAndSegment().forEach((asset, segments) -> segments.forEach((segment, report) ->
                    addYear(total.getGainsByAssetAndSegment().computeIfAbsent(asset, _ -> new EnumMap<>(TradeSegment.class))
                            .computeIfAbsent(segment, _ -> FinancialReport.empty()), report)));
            if (year.getYearlyChargeSummary() != null) {
                total.setYearlyChargeSummary(Optional.ofNullable(total.getYearlyChargeSummary()).orElseGet(YearlyChargeSummary::new));
                addCharges(total.getYearlyChargeSummary(), year.getYearlyChargeSummary());
            }
            total.setLastUpdatedTime(later(total.getLastUpdatedTime(), year.getLastUpdatedTime()));
        }
        return total;
    }

    private static void addYear(FinancialReport total, FinancialReport year) {
        add(total, year);
        year.getMonthlyReport().forEach((name, month) -> {
            MonthlyReport monthTotal = total.getMonthlyReport().computeIfAbsent(name, MonthlyReport::new);
            add(monthTotal, month);
            monthTotal.setFirstFortnightReport(sum(monthTotal.getFirstFortnightReport(), month.getFirstFortnightReport()));
            monthTotal.setSecondFortnightReport(sum(monthTotal.getSecondFortnightReport(), month.getSecondFortnightReport()));
        });
    }

    /** Null while neither holder traded in the fortnight, as in one holder's year. */
    private static FortnightReport sum(FortnightReport total, FortnightReport fortnight) {
        if (fortnight == null) {
            return total;
        }
        FortnightReport sum = total == null ? FortnightReport.from() : total;
        add(sum, fortnight);
        return sum;
    }

    private static void add(ReportModel total, ReportModel period) {
        total.setPurchaseAmount(TMoney.add(total.getPurchaseAmount(), period.getPurchaseAmount()));
        total.setSellAmount(TMoney.add(total.getSellAmount(), period.getSellAmount()));
        total.setProfit(TMoney.add(total.getProfit(), period.getProfit()));
        total.setMiscCharges(TMoney.add(total.getMiscCharges(), period.getMiscCharges()));
        total.setBrokerage(TMoney.add(total.getBrokerage(), period.getBrokerage()));
        total.setLastUpdatedTime(later(total.getLastUpdatedTime(), period.getLastUpdatedTime()));
    }

    private static void addCharges(YearlyChargeSummary total, YearlyChargeSummary year) {
        merge(total, year);
        year.getMonthlyReport().forEach((name, month) -> {
            MonthlyChargeSummary monthTotal = total.getMonthlyReport().computeIfAbsent(name, MonthlyChargeSummary::new);
            merge(monthTotal, month);
            monthTotal.setFirstHalfCharges(sum(monthTotal.getFirstHalfCharges(), month.getFirstHalfCharges()));
            monthTotal.setSecondHalfCharges(sum(monthTotal.getSecondHalfCharges(), month.getSecondHalfCharges()));
        });
    }

    private static ChargeSummaryReport sum(ChargeSummaryReport total, ChargeSummaryReport half) {
        if (half == null) {
            return total;
        }
        ChargeSummaryReport sum = total == null ? new ChargeSummaryReport() : total;
        merge(sum, half);
        return sum;
    }

    private static void merge(ChargeSummaryReport total, ChargeSummaryReport period) {
        total.merge(period.getAmountByCode(), later(total.getLastUpdatedTime(), period.getLastUpdatedTime()));
    }

    private static LocalDateTime later(LocalDateTime one, LocalDateTime other) {
        return Stream.of(Optional.ofNullable(one), Optional.ofNullable(other)).flatMap(Optional::stream)
                .max(Comparator.naturalOrder()).orElse(null);
    }
}
