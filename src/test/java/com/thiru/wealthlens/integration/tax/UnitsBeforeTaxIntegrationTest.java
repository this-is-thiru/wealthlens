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
 * How many units can be sold before the year's tax goes up (W-959).
 *
 * <p>By hand, on the figures {@link SaleWhatIfIntegrationTest} works out. A share bought at 1,000 cost 1,000.18741. Sold at 1,262.86 it bears
 * 0.0000317 of that in exchange and SEBI charges, with 18 % GST 0.04724, so it gains 262.62535; the depository's 13 with GST, 15.34, is borne
 * once whatever the units. From 3-2-2027 the first 1,25,000 of the gain is untaxed: 476 units gain 1,25,009.67 − 15.34 = 1,24,994.33 and 477
 * gain 1,25,256.95. Total income is taxed rounded to ten: 24,49,994.32 as 24,49,990, which leaves 4.32 less at 25 % with cess, 1.12.
 */
@Import(AbstractTriedSaleIntegrationTest.FixedDay.class)
class UnitsBeforeTaxIntegrationTest extends AbstractTriedSaleIntegrationTest {

    private ResponseEntity<String> asked(String caller, String draftId, String price, String soldOn) {
        return call(HttpMethod.POST, caller, "/drafts/" + draftId + "/units-before-tax", """
                {"stockCode": "%s", "brokerName": "ZERODHA", "exchangeName": "NSE", "price": %s, "soldOn": "%s"}"""
                .formatted(SHARE, price, soldOn), null);
    }

    private JsonNode units(String draftId, String price, String soldOn) {
        ResponseEntity<String> answered = asked(OWNER, draftId, price, soldOn);
        assertThat(answered.getStatusCode()).as(answered.getBody()).isEqualTo(HttpStatus.OK);
        return JSON.readTree(answered.getBody());
    }

    private JsonNode tried(String draftId, String quantity, String price, String soldOn) {
        ResponseEntity<String> answered = call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/sale-what-if", """
                {"stockCode": "%s", "brokerName": "ZERODHA", "exchangeName": "NSE", "quantity": %s, "price": %s, "soldOn": "%s"}"""
                .formatted(SHARE, quantity, price, soldOn), null);
        assertThat(answered.getStatusCode()).as(answered.getBody()).isEqualTo(HttpStatus.OK);
        return JSON.readTree(answered.getBody()).get("sale");
    }

    @Test
    void unitsBeforeTax_whenPartOfTheGainIsUntaxed_stopsAtTheLastUnitThatFitsAndKeepsNothing() {
        // Given
        trade(SHARE, TransactionType.BUY, 1000, 1000, BOUGHT);
        String draftId = draft(true);
        Map<String, String> stored = stored();

        // When
        JsonNode view = units(draftId, "1262.86", "2027-02-03");

        // Then — all 1,000 gain 2,62,610.01: 12.5 % of what is over 1,25,000 is 17,201.25, with cess 17,889.30
        assertThat(view.get("held").asDouble()).isEqualTo(1000);
        assertThat(view.get("units").asDouble()).isEqualTo(476);
        assertRupees(view, "/sale/change/asItStands", "-1.12");
        assertRupees(view, "/saleOfAll/change/asItStands", "17889.30");
        assertThat(view.get("notIncluded").toString()).contains("Only whole units", "ask a tax expert");

        // And — the same as trying that sale, and one more unit is taxed
        assertThat(view.get("sale")).isEqualTo(tried(draftId, "476", "1262.86", "2027-02-03"));
        assertThat(tried(draftId, "477", "1262.86", "2027-02-03").at("/change/asItStands/amountInRupees").decimalValue()).isPositive();
        assertThat(stored()).isEqualTo(stored);
    }

    @Test
    void unitsBeforeTax_whenTheOldestUnitsAreAtALoss_countsTheGainsItCovers() {
        // Given — 100 bought at 1,500 lose about 30,045 at 1,200; units bought at 1,000 then gain 199.77 each, so 150 of them are covered
        trade(SHARE, TransactionType.BUY, 100, 1500, BOUGHT);
        trade(SHARE, TransactionType.BUY, 200, 1000, LocalDate.of(2026, 7, 1));
        String draftId = draft(true);

        // When
        JsonNode view = units(draftId, "1200", "2026-12-31");

        // Then
        assertThat(view.get("units").asDouble()).isEqualTo(250);
        assertThat(view.at("/sale/lots").size()).isEqualTo(2);
        assertThat(tried(draftId, "251", "1200", "2026-12-31").at("/change/asItStands/amountInRupees").decimalValue()).isPositive();
    }

    /**
     * At 1,005.20 a unit gains 4.975 while short-term, taxed at 20.8 % with cess. 12 units gain 59.70 − 15.34 = 44.36, taxed 9.23 less 1.13 for
     * rounding; 13 gain 49.33, taxed 10.43. Spreading the depository's 15.34 over all 1,000 units would stop at 9.
     */
    @Test
    void unitsBeforeTax_whenAChargeIsBorneOnceWhateverTheUnits_countsItWholeOnFewUnits() {
        // Given
        trade(SHARE, TransactionType.BUY, 1000, 1000, BOUGHT);
        String draftId = draft(true);

        // When
        JsonNode view = units(draftId, "1005.2", "2026-12-31");

        // Then
        assertThat(view.get("units").asDouble()).isEqualTo(12);
        assertThat(view.get("notIncluded").toString()).contains("less than ₹10");
    }

    @Test
    void unitsBeforeTax_whenNoSaleOrEverySaleRaisesIt_answersAllTheUnitsOrNone() {
        // Given — one unit gains about 247 after the depository's 15.34, taxed at 20 % while short-term; ten at a loss are never taxed
        trade(SHARE, TransactionType.BUY, 10, 1000, BOUGHT);
        String draftId = draft(true);

        // When
        JsonNode none = units(draftId, "1263.2", "2026-12-31");
        JsonNode all = units(draftId, "900", "2026-12-31");

        // Then
        assertThat(none.get("units").asDouble()).isZero();
        assertThat(none.get("sale").isNull()).isTrue();
        assertThat(all.get("units").asDouble()).isEqualTo(10);
        assertThat(all.get("sale")).isEqualTo(all.get("saleOfAll"));
    }

    @Test
    void unitsBeforeTax_whenNothingIsHeldOrTheDraftIsAnotherAccounts_expected400() {
        // Given
        String draftId = draft(true);

        // When / Then
        assertThat(refused(asked(OWNER, draftId, "1200", "2026-12-31")).at("/refusal/reason").asString()).isEqualTo("NOT_ENOUGH_SHARES");
        assertThat(refused(asked("stranger@example.com", draftId, "1200", "2026-12-31")).at("/refusal/reason").asString())
                .isEqualTo("NO_SUCH_DRAFT");
    }
}
