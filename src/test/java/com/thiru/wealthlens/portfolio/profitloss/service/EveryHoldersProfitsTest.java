package com.thiru.wealthlens.portfolio.profitloss.service;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.charges.entity.model.ChargeSummaryReport;
import com.thiru.wealthlens.portfolio.charges.entity.model.MonthlyChargeSummary;
import com.thiru.wealthlens.portfolio.charges.entity.model.YearlyChargeSummary;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.profitloss.entity.model.FinancialReport;
import com.thiru.wealthlens.portfolio.profitloss.entity.model.FortnightReport;
import com.thiru.wealthlens.portfolio.profitloss.entity.model.MonthlyReport;
import com.thiru.wealthlens.portfolio.profitloss.entity.model.RealisedProfits;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import java.time.LocalDateTime;
import java.time.Month;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Holders' years added into one (W-728). */
class EveryHoldersProfitsTest {

    private static final LocalDateTime MAY = LocalDateTime.of(2025, 5, 1, 10, 0);
    private static final LocalDateTime JUNE = LocalDateTime.of(2025, 6, 1, 10, 0);

    @Test
    void sumOf_whenHoldersSoldInDifferentFortnights_addsEachPeriodAndLeavesTheirYearsAlone() {
        // Given — ₹0.10 and ₹0.20 in the first and second fortnight of May, which a plain sum makes 0.30000000000000004
        RealisedProfits own = yearOf(TradeSegment.DELIVERY, 0.10, true, MAY);
        RealisedProfits ravi = yearOf(TradeSegment.DELIVERY, 0.20, false, JUNE);

        // When
        RealisedProfits total = EveryHoldersProfits.sumOf(List.of(own, ravi));

        // Then
        FinancialReport year = total.getGainsByAssetAndSegment().get(AssetType.EQUITY).get(TradeSegment.DELIVERY);
        assertThat(year.getProfit()).isEqualTo(0.30);
        MonthlyReport may = year.getMonthlyReport().get(Month.MAY);
        assertThat(may.getMonth()).isEqualTo(Month.MAY);
        assertMoney(0.30, may.getProfit());
        assertMoney(0.10, may.getFirstFortnightReport().getProfit());
        assertMoney(0.20, may.getSecondFortnightReport().getProfit());
        assertThat(total.getLastUpdatedTime()).isEqualTo(JUNE);
        assertMoney(0.10, own.getGainsByAssetAndSegment().get(AssetType.EQUITY).get(TradeSegment.DELIVERY).getProfit());
    }

    @Test
    void sumOf_whenHoldersTradedDifferentSegments_keepsThemApart() {
        // Given / When
        RealisedProfits total = EveryHoldersProfits.sumOf(List.of(yearOf(TradeSegment.DELIVERY, 5, true, MAY),
                yearOf(TradeSegment.INTRADAY, 7, true, MAY)));

        // Then
        assertMoney(5, total.getGainsByAssetAndSegment().get(AssetType.EQUITY).get(TradeSegment.DELIVERY).getProfit());
        assertMoney(7, total.getGainsByAssetAndSegment().get(AssetType.EQUITY).get(TradeSegment.INTRADAY).getProfit());
        assertThat(total.getYearlyChargeSummary()).isNull();
    }

    @Test
    void sumOf_whenHoldersPaidCharges_addsThemByCode() {
        // Given — STT 10 and 5, GST 2 on one side only, all in the first half of May
        RealisedProfits own = RealisedProfits.empty();
        own.setYearlyChargeSummary(chargesOf(Map.of("STT", 10.0, "GST", 2.0)));
        RealisedProfits ravi = RealisedProfits.empty();
        ravi.setYearlyChargeSummary(chargesOf(Map.of("STT", 5.0)));

        // When
        YearlyChargeSummary charges = EveryHoldersProfits.sumOf(List.of(own, ravi)).getYearlyChargeSummary();

        // Then
        assertThat(charges.getAmountByCode()).isEqualTo(Map.of("STT", 15.0, "GST", 2.0));
        assertMoney(17, charges.getTotalCharges());
        MonthlyChargeSummary may = charges.getMonthlyReport().get(Month.MAY);
        assertMoney(17, may.getTotalCharges());
        assertMoney(17, may.getFirstHalfCharges().getTotalCharges());
        assertThat(may.getSecondHalfCharges()).isNull();
        assertMoney(12, own.getYearlyChargeSummary().getTotalCharges());
    }

    @Test
    void sumOf_whenNobodyHasAYear_answersEmptyFigures() {
        // When
        RealisedProfits total = EveryHoldersProfits.sumOf(List.of());

        // Then
        assertThat(total.getGainsByAssetAndSegment()).isEmpty();
        assertThat(total.getLastUpdatedTime()).isNull();
    }

    private static RealisedProfits yearOf(TradeSegment segment, double profit, boolean firstFortnight, LocalDateTime updatedAt) {
        FortnightReport fortnight = FortnightReport.from();
        fortnight.setProfit(profit);
        MonthlyReport may = new MonthlyReport(Month.MAY);
        may.setProfit(profit);
        if (firstFortnight) {
            may.setFirstFortnightReport(fortnight);
        } else {
            may.setSecondFortnightReport(fortnight);
        }
        FinancialReport report = FinancialReport.empty();
        report.setProfit(profit);
        report.getMonthlyReport().put(Month.MAY, may);
        RealisedProfits year = RealisedProfits.empty();
        year.getGainsByAssetAndSegment().put(AssetType.EQUITY, new EnumMap<>(Map.of(segment, report)));
        year.setLastUpdatedTime(updatedAt);
        return year;
    }

    private static YearlyChargeSummary chargesOf(Map<String, Double> amounts) {
        ChargeSummaryReport half = new ChargeSummaryReport();
        half.merge(amounts, MAY);
        MonthlyChargeSummary may = new MonthlyChargeSummary(Month.MAY);
        may.merge(amounts, MAY);
        may.setFirstHalfCharges(half);
        YearlyChargeSummary year = new YearlyChargeSummary();
        year.merge(amounts, MAY);
        year.getMonthlyReport().put(Month.MAY, may);
        return year;
    }
}
