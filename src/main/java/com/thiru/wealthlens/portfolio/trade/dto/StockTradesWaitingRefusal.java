package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.WaitingTradesReason;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.util.List;

/**
 * Why a trade entered by hand is refused while others of its stock wait for an answer, as facts (W-829).
 *
 * @param pendingTradeIds the trades that wait, in trade order; answering them lets this one in
 */
public record StockTradesWaitingRefusal(WaitingTradesReason reason, String stockCode, BrokerName brokerName, String accountHolderId,
        List<String> pendingTradeIds) implements RefusalFacts {
}
