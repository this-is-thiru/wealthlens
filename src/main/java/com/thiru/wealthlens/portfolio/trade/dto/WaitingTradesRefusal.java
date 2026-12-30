package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.WaitingTradesReason;
import com.thiru.wealthlens.shared.exception.RefusalFacts;

/**
 * Why figures worked out from every trade are refused while some wait for an answer, as facts (W-767).
 *
 * @param waitingTrades how many wait
 */
public record WaitingTradesRefusal(WaitingTradesReason reason, long waitingTrades) implements RefusalFacts {
}
