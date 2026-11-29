package com.thiru.wealthlens.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.entity.LastlyPerformedCorporateAction;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.service.PerformedCorporateActions;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The rebuild replays an action as performed when the user's guard row says so, read against the date performing writes into
 * it, the ex-date (W-381a).
 */
class PerformedCorporateActionsIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "replayer@example.com";

    private static final String STOCK = "RELIANCE";

    @Autowired
    private PerformedCorporateActions performedCorporateActions;

    @Test
    void of_whenASplitWithItsExDateBeforeItsRecordDateWasPerformed_listsItAsPerformed() {
        // Given — a split with ex-date 2024-01-14 and record date 2024-01-15, performed: the guard holds 2024-01-14
        CorporateActionEntity split = new CorporateActionEntity();
        split.setStockCode(STOCK);
        split.setStockName("Reliance Industries");
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setAssetType(AssetType.EQUITY);
        split.setRecordDate(LocalDate.of(2024, 1, 15));
        split.setExDate(LocalDate.of(2024, 1, 14));
        split.setRatio("2:1");
        corporateActionRepository.save(split);
        lastlyPerformedCorporateActionRepo.save(LastlyPerformedCorporateAction.builder().email(EMAIL).stockCode(STOCK)
                .assetType(AssetType.EQUITY).actionType(CorporateActionType.STOCK_SPLIT).actionDate(split.getExDate())
                .brokerName(BrokerName.ZERODHA).build());

        // When
        PerformedCorporateActions.Replay replay = performedCorporateActions.of(EMAIL, Map.of(STOCK, Set.of(BrokerName.ZERODHA)));

        // Then
        assertEquals(1, replay.performed().size());
        assertTrue(replay.pending().isEmpty());
    }
}
