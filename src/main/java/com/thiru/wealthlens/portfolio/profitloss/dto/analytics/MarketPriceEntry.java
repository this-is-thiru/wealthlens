package com.thiru.wealthlens.portfolio.profitloss.dto.analytics;

import com.thiru.wealthlens.shared.dto.AmountLimit;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class MarketPriceEntry {
    private String stockCode;
    @AmountLimit
    private Double price;
}
