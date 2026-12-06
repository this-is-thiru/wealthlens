package com.thiru.wealthlens.portfolio.dto;

import java.util.List;

/**
 * What the by-holder rebuild of one login's profit and loss found (W-505a, D-1276 C2a; removed by W-507).
 *
 * @param written whether the rebuilt rows replaced the stored ones; never on a dry run, on a difference, or when they already agree
 * @param legacyRows the stored rows naming no holder, written before W-505a
 * @param rebuiltRows one per holder and year with anything to fold
 * @param differences each year's figure that the rebuilt rows do not reproduce to the paisa; any refuses the run
 */
public record ProfitAndLossRebuildResponse(boolean written, int legacyRows, int rebuiltRows, List<String> differences) {

    public ProfitAndLossRebuildResponse {
        differences = List.copyOf(differences);
    }
}
