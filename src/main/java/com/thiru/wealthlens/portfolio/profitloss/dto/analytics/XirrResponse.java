package com.thiru.wealthlens.portfolio.profitloss.dto.analytics;

import com.thiru.wealthlens.portfolio.profitloss.dto.enums.NoReturnReason;
import java.time.LocalDate;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** The yearly return; where there is none, {@code xirr} is 0, {@code converged} is false and {@code noReturnReason} says why (W-848). */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class XirrResponse {
    private Double xirr;
    private Double xirrPercentage;
    private LocalDate calculationDate;
    private Integer cashFlowsCount;
    private Boolean converged;
    private Boolean includesOpenPositions;
    private String message;
    private NoReturnReason noReturnReason;
    private XirrCoverage coverage;
}
