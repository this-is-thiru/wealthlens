package com.thiru.wealthlens.portfolio.event.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionPerformOutcome;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionSkipReason;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingRebuildStatus;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import java.time.LocalDate;
import java.util.List;

/**
 * What a quarterly perform did (W-540d3b): every action it considered, whether it was performed, already performed or skipped
 * (and why), and the holding keys each performed action rebuilt, with each key's outcome. The figures a rebuild moved are read
 * at {@code GET /api/v1/me/portfolio/holding-corrections} (d2b). A read model naming its fields, never the stored entity
 * (W-358c2); {@code recordDate} is a date, written as {@code yyyy-MM-dd} (W-403).
 *
 * @param actions one entry per action, per broker it was considered for
 */
public record CorporateActionPerformResult(List<PerformedAction> actions) {

    /**
     * @param reason why it was skipped or already performed, else null
     * @param skipReason the same as a code, null unless it was skipped (W-836)
     * @param stockName the stock's name on file (W-923); null while it has none
     * @param holdings the keys it rebuilt; empty for anything but {@code PERFORMED}
     */
    public record PerformedAction(String corporateActionId, CorporateActionType type, String stockCode,
            @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT) LocalDate recordDate,
            BrokerName brokerName, CorporateActionPerformOutcome outcome, String reason, List<HoldingOutcome> holdings,
            CorporateActionSkipReason skipReason, String stockName) {
    }

    /**
     * One key the action reached: the rebuild's own status, and its reason when refused.
     *
     * @param stockName the stock's name on file (W-923); null while it has none
     * @param accountHolderName the name the account holder goes by now (W-923)
     */
    public record HoldingOutcome(String stockCode, BrokerName brokerName, String accountHolderId, HoldingRebuildStatus status,
            String reason, String stockName, String accountHolderName) {
    }
}
