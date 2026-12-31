package com.thiru.wealthlens.integration.tax;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import tools.jackson.databind.JsonNode;

/** A sale made after a plan was kept is named as what changed it (W-945), on the sale {@code SaleWhatIfIntegrationTest} works by hand. */
class PlanChangesTradeIntegrationTest extends AbstractTriedSaleIntegrationTest {

    @Test
    void planChanges_whenSharesAreSoldAfterThePlanWasKept_saysTheTradesDidIt() {
        // Given
        trade(SHARE, TransactionType.BUY, 1000, 1000, BOUGHT);
        String draftId = draft(true);
        JsonNode kept = JSON.readTree(call(HttpMethod.PUT, OWNER, "/drafts/" + draftId + "/plan/followed", null, null).getBody());
        assertThat(kept.get("causes").size()).isZero();

        // When — 20 % of 2,62,950 is 52,590, with cess 54,693.60
        trade(SHARE, TransactionType.SELL, 1000, 1263.2, TODAY);
        JsonNode changes = JSON.readTree(call(HttpMethod.GET, OWNER, "/drafts/" + draftId + "/plan/changes", null, null).getBody());

        // Then
        assertThat(changes.get("causes").size()).isEqualTo(1);
        assertThat(changes.at("/causes/0/kind").asString()).isEqualTo("TRADES");
        assertRupees(changes, "/causes/0/asItStands", "54693.60");
        assertRupees(changes, "/causes/0/withoutMoney", "54693.60");
        assertThat(changes.at("/causes/0/steps").size()).isZero();
    }
}
