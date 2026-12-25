package com.thiru.wealthlens.portfolio.event.dto;

import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;

public record CorporateActionPerformDto(
        String month,
        int year,
        BrokerName brokerName
) {
}
