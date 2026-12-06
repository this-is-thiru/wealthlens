package com.thiru.wealthlens.portfolio.dto;

import java.time.LocalDateTime;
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

	private LocalDateTime lastUpdatedTime;

}
