package com.thiru.wealthlens.portfolio.dto;

import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ProfitAndLossResponse {
	private String email;
	private String financialYear;
	private boolean isProfit;
	private RealisedProfitsResponse realisedProfits;
	private RealisedProfitsResponse outSourcedRealisedProfits;
	private double unrealisedProfit;

	/** Trades held for the owner's answer (W-440e3, D-1063 C16): none of them is in these figures until it is answered. */
	private long heldTrades;

	private LocalDateTime lastUpdatedTime;

}
