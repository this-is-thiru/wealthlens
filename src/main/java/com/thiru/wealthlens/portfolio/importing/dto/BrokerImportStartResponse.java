package com.thiru.wealthlens.portfolio.importing.dto;

import com.thiru.wealthlens.portfolio.importing.entity.BrokerImportStartEntity;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDate;

/** The date a user's imports from one broker, for one account holder, start from, as {@link BrokerImportStartRequest} set it (W-704). */
public record BrokerImportStartResponse(BrokerName brokerName, String accountHolderId, LocalDate startsOn, String accountHolderName) {

    public static BrokerImportStartResponse from(BrokerImportStartEntity start, String accountHolderName) {
        return new BrokerImportStartResponse(start.getBrokerName(), start.getAccountHolderId(), start.getStartsOn(), accountHolderName);
    }
}
