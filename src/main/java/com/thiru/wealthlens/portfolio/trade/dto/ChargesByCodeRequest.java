package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.shared.dto.AmountLimit;
import com.thiru.wealthlens.shared.dto.NoteLength;
import jakarta.validation.constraints.NotBlank;
import java.util.Map;

/**
 * What the charges of a recorded sale were, in rupees by charge code (W-644): those its lots bore when bought, and its own. A side
 * with nothing to break down is left out.
 */
public record ChargesByCodeRequest(Map<String, @AmountLimit Double> buyCharges, Map<String, @AmountLimit Double> sellCharges,
        @NotBlank @NoteLength String reason) {

    public ChargesByCodeRequest {
        buyCharges = buyCharges == null ? Map.of() : Map.copyOf(buyCharges);
        sellCharges = sellCharges == null ? Map.of() : Map.copyOf(sellCharges);
    }
}
