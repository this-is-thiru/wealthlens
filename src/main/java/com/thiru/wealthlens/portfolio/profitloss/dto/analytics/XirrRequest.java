package com.thiru.wealthlens.portfolio.profitloss.dto.analytics;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class XirrRequest {
    private List<@NotNull @Valid MarketPriceEntry> currentPrices;
}
