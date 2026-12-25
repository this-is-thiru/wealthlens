package com.thiru.wealthlens.portfolio.profitloss.dto;

import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import java.time.Month;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor(staticName = "empty")
@Data
public class FinancialReportResponse extends ReportModelResponse {
	private Map<Month, MonthlyReportResponse> monthlyReport = new HashMap<>();

	/** Cost evidence across this asset-and-segment report's sale rows, read from the rows (W-586c). */
	private Set<CostEvidence> costEvidence = EnumSet.noneOf(CostEvidence.class);

	/** Sales in this asset-and-segment report whose lot cost was unknown, left out of every profit sum (W-586c). */
	private List<UnknownCostSale> unknownCostSales = List.of();
}
