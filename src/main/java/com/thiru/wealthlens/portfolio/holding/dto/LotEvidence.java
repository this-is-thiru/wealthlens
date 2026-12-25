package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import java.time.LocalDate;

/**
 * What one group of held lots' cost and acquisition date rest on, summed over lots sharing the same buy date, cost
 * evidence and acquisition-date bound (W-598, D-1486).
 */
public record LotEvidence(LocalDate buyDate, CostEvidence costEvidence, AcquisitionDateBound acquisitionDateBound,
                          double quantity) {
}
