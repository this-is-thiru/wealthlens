package com.thiru.wealthlens.integration.tax;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;

/**
 * Which loss sales cut the year's tax (W-960).
 *
 * <p>By hand, on the figures {@link SaleWhatIfIntegrationTest} works out: 1,000 bought at 1,000 cost 10,00,187.41. At 995.80 they lose 4,440.
 * At 700 they fetch 7,00,000 and bear exchange 21.49, SEBI 0.70, DP 13 and GST 6.33, in all 41.52, so they lose 3,00,228.93. The gain sold
 * beside them is 2,62,950, taxed at 20 % with 4 % cess: 54,693.60.
 */
@Import(AbstractTriedSaleIntegrationTest.FixedDay.class)
class LossSalesIntegrationTest extends AbstractTriedSaleIntegrationTest {

    private static final String SMALL = SHARE;
    private static final String LARGE = "LARGELOSS";
    private static final String GAINED = "GAINED";

    private ResponseEntity<String> asked(String caller, String draftId, String holdings) {
        return call(HttpMethod.POST, caller, "/drafts/" + draftId + "/loss-sales", "{\"holdings\": [" + holdings + "]}", null);
    }

    private static String holding(String code, String price) {
        return "{\"stockCode\": \"" + code + "\", \"brokerName\": \"ZERODHA\", \"exchangeName\": \"NSE\", \"price\": " + price + "}";
    }

    private JsonNode losses(String draftId, String... holdings) {
        ResponseEntity<String> answered = asked(OWNER, draftId, String.join(",", holdings));
        assertThat(answered.getStatusCode()).as(answered.getBody()).isEqualTo(HttpStatus.OK);
        return JSON.readTree(answered.getBody());
    }

    private void bought(String... codes) {
        registerIsins(codes);
        for (String code : codes) {
            trade(code, TransactionType.BUY, 1000, 1000, BOUGHT);
        }
    }

    private static void assertUse(JsonNode sale, String use, String gain, String setOff, String left, String change) {
        assertThat(sale.get("use").asString()).isEqualTo(use);
        assertRupees(sale, "/gain", gain);
        assertRupees(sale, "/lossSetOff", setOff);
        assertRupees(sale, "/lossLeft", left);
        assertRupees(sale, "/sale/change/asItStands", change);
    }

    @Test
    void lossSales_whenATaxedGainIsThere_saysWhatEachCutsAndWhatAllDoAndKeepsNothing() {
        // Given
        bought(SMALL, LARGE, GAINED);
        trade(GAINED, TransactionType.SELL, 1000, 1263.2, TODAY);
        String draftId = draft(true);
        Map<String, String> stored = stored();

        // When
        JsonNode view = losses(draftId, holding(SMALL, "995.8"), holding(LARGE, "700"));

        // Then — the large loss alone takes the whole gain, so with the small one no more is saved
        assertRupees(view, "/before/asItStands/bill", "347193.60");
        assertUse(view.at("/sales/0"), "CUTS_TAX", "-4440", "4440", "0", "-923.52");
        assertUse(view.at("/sales/1"), "CUTS_TAX", "-300228.93", "262950", "37278.93", "-54693.60");
        assertRupees(view, "/together/change/asItStands", "-54693.60");
        assertRupees(view, "/together/lossLeft", "41718.93");
        assertThat(view.get("notIncluded").toString()).contains("filed in time", "ask a tax expert");

        // And — each is what trying it alone answers
        ResponseEntity<String> alone = call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/sale-what-if", """
                {"stockCode": "%s", "brokerName": "ZERODHA", "exchangeName": "NSE", "quantity": 1000, "price": 995.8}""".formatted(SMALL), null);
        assertThat(view.at("/sales/0/sale")).isEqualTo(JSON.readTree(alone.getBody()).get("sale"));
        assertThat(stored()).isEqualTo(stored);
    }

    @Test
    void lossSales_whenTheYearsGainIsUntaxed_saysTheLossOnlyMeetsIt() {
        // Given — 500 held since June 2025 gain about 50,000, under the 1,25,000 of long-term gain that is untaxed
        bought(SMALL);
        registerIsins(GAINED);
        trade(GAINED, TransactionType.BUY, 500, 1000, LocalDate.of(2025, 6, 2));
        trade(GAINED, TransactionType.SELL, 500, 1100, TODAY);

        String draftId = draft(true);

        // When — 500 units at 995.50 lose about 2,378, and rounding alone then takes the bill down by less than a rupee
        JsonNode view = losses(draftId, holding(SMALL, "995.8"));
        JsonNode half = losses(draftId, holding(SMALL, "995.5, \"quantity\": 500"));

        // Then
        assertUse(view.at("/sales/0"), "MEETS_UNTAXED_GAINS", "-4440", "4440", "0", "0");
        assertThat(half.at("/sales/0/sale/lots/0/quantity").asDouble()).isEqualTo(500);
        assertThat(half.at("/sales/0/sale/change/asItStands/amountInRupees").decimalValue()).isNegative();
        assertThat(half.at("/sales/0/use").asString()).isEqualTo("MEETS_UNTAXED_GAINS");
    }

    @Test
    void lossSales_whenThereIsNoGainOrNoLoss_saysSo() {
        // Given
        bought(SMALL, GAINED);

        // When — by itself, the loss has no gain to meet; together, it meets the other sale's: 20 % of 2,58,510 is 51,702, with cess 53,770.08
        JsonNode view = losses(draft(true), holding(SMALL, "995.8"), holding(GAINED, "1263.2"));

        // Then
        assertUse(view.at("/sales/0"), "LEFT_OVER", "-4440", "0", "4440", "0");
        assertUse(view.at("/sales/1"), "NO_LOSS", "262950", "0", "0", "54693.60");
        assertRupees(view, "/together/change/asItStands", "53770.08");
        assertRupees(view, "/together/lossLeft", "0");
    }

    @Test
    void lossSales_whenAHoldingIsNamedTwiceOrNoneIsOrTheDraftIsAnotherAccounts_expected400() {
        // Given
        bought(SMALL);
        String draftId = draft(true);
        String one = holding(SMALL, "995.8");

        // When / Then
        assertThat(refused(asked(OWNER, draftId, one + "," + one)).get("detail").asString()).contains("is named twice");
        assertThat(refused(asked(OWNER, draftId, "")).get("detail").asString()).contains("holdings");
        assertThat(refused(asked("stranger@example.com", draftId, one)).at("/refusal/reason").asString()).isEqualTo("NO_SUCH_DRAFT");
    }
}
