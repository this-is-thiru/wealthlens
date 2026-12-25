package com.thiru.wealthlens.portfolio.profitloss.dto;

import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ProfitAndLossResponse {
	private String email;
	private String financialYear;

	/** The holder whose trades these figures fold, by id and by the register's name (W-505a). */
	private String accountHolderId;
	private String accountHolder;
	private boolean isProfit;
	private RealisedProfitsResponse realisedProfits;
	private double unrealisedProfit;

	/** Trades held for the owner's answer (W-440e3, D-1063 C16): none of them is in these figures until it is answered. */
	private long heldTrades;

	/** Cost evidence across the year's sale rows, read from the rows (W-586c). */
	private Set<CostEvidence> costEvidence = EnumSet.noneOf(CostEvidence.class);

	/** Sales in the year whose lot cost was unknown, left out of every profit sum (W-586c). */
	private List<UnknownCostSale> unknownCostSales = List.of();

	private LocalDateTime lastUpdatedTime;

}
