package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.holding.repository.AccountHolderRepository;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.testsupport.UploadForm;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** An entry or a file that makes no sense is refused, naming what to correct, and a person's first request works (W-950 to W-954). */
class WrongEntryIntegrationTest extends AbstractIntegrationTest {

    private static final String USER = "wrong-entry-it@example.com";
    private static final String ME = "/api/v1/me/portfolio";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final String TRADE = "\"stockCode\":\"ACME\",\"brokerName\":\"ZERODHA\",\"assetType\":\"EQUITY\",\"exchangeName\":\"NSE\","
            + "\"transactionType\":\"BUY\",\"transactionDate\":\"2025-06-10\"";
    private static final String TRANSFER = "\"fromBroker\":\"ZERODHA\",\"toBroker\":\"UPSTOX\",\"assetType\":\"EQUITY\",\"stockCode\":\"ACME\"";
    private static final String MOVEMENT = "\"brokerName\":\"ZERODHA\",\"assetType\":\"EQUITY\",\"stockCode\":\"ACME\",\"direction\":\"CREDIT\","
            + "\"reasonCode\":\"ESOP_CREDIT\"";
    private static final String PROPERTY = "\"propertyName\":\"Plot\",\"transferredOn\":\"2025-06-10\",\"considerationRupees\":900000,"
            + "\"stampDutyValueRupees\":900000";

    @Autowired
    private AccountHolderRepository accountHolderRepository;

    @BeforeEach
    void haveTheUserAndTheStock() {
        haveAccounts(USER);
        registerIsins("ACME");
    }

    private static JsonNode answered(HttpMethod method, String path, MediaType type, Object body, String token, HttpStatus status) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(type);
        headers.setBearerAuth(token);
        ResponseEntity<String> response = exchange(URI.create(serverUrl + path), method, new HttpEntity<>(body, headers), String.class);
        assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(status);
        return response.getBody().startsWith("{") ? JSON.readTree(response.getBody()) : JSON.nullNode();
    }

    private JsonNode refused(String path, String body) {
        return answered(HttpMethod.POST, path, MediaType.APPLICATION_JSON, "{" + body + "}", generateToken(USER), HttpStatus.BAD_REQUEST);
    }

    private JsonNode uploaded(String path, UploadForm form, HttpStatus status) {
        return answered(HttpMethod.POST, ME + path, MediaType.MULTIPART_FORM_DATA, form.parts(), generateToken(USER), status);
    }

    private static void assertFault(JsonNode answer, String field, String code) {
        assertThat(answer.at("/refusal/fields")).extracting(fault -> fault.get("field").asString(), fault -> fault.get("reason").asString())
                .containsExactly(tuple(field, code));
    }

    private static byte[] fyersStatement(LocalDate day) {
        return ("Report Title,Holding statements report\nDate," + day.format(DateTimeFormatter.ofPattern("dd/MM/yyyy")) + "\n\n"
                + "Name,Qty,Buy price,Invested value,Current value,Unrealised P&L,Unrealised P&L %,Previous close,ISIN\n"
                + "NSE:ACME-EQ,1.00,100.00,100.00,100.00,0.00,0.00,0.00," + isinFor("ACME") + "\n").getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void coveredPeriods_whenThePersonIsNew_answersAndMakesTheirHolder() {
        // Given
        assertThat(accountHolderRepository.findByEmail(USER)).isEmpty();

        // When — W-950: the holder was written in a read-only transaction, a 500
        answered(HttpMethod.GET, ME + "/covered-periods?brokerName=ZERODHA", MediaType.APPLICATION_JSON, null, generateToken(USER), HttpStatus.OK);

        // Then
        assertThat(accountHolderRepository.findByEmail(USER)).singleElement().satisfies(holder -> assertThat(holder.isOwn()).isTrue());
    }

    @Test
    void reconcile_whenThePersonIsNew_setsTheStatementBesideNothing() {
        // When
        JsonNode answer = uploaded("/holdings/reconciliations",
                UploadForm.of("holdings.csv", fyersStatement(LocalDate.of(2026, 11, 1))).with("brokerName", "FYERS"), HttpStatus.OK);

        // Then
        assertThat(answer.get("lines")).hasSize(1);
        assertThat(accountHolderRepository.findByEmail(USER)).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '~', value = {
            "/transaction/v2     | trade    | \"quantity\":1,\"price\":\"NaN\"         | price",
            "/transaction/v2     | trade    | \"price\":1,\"quantity\":\"Infinity\"    | quantity",
            "/transaction/v2     | trade    | \"price\":1e999,\"quantity\":1           | price",
            "/transaction/v2     | trade    | \"price\":1,\"quantity\":1,\"miscCharges\":\"NaN\" | miscCharges",
            "/custody-transfers  | transfer | \"transferDate\":\"2025-06-10\",\"quantity\":\"NaN\" | quantity",
            "/properties/sales   | property | \"acquisitionExpenses\":{\"STAMP_DUTY\":\"NaN\"} | acquisitionExpenses.STAMP_DUTY"})
    void anEntry_whenANumberIsNone_expected400NamingItAndStoresNothing(String route, String kind, String number, String field) {
        // When — W-951: saved, and the person's totals then failed
        JsonNode answer = refused(ME + route, base(kind) + "," + number);

        // Then
        assertFault(answer, field, "WRONG_FORMAT");
        assertThat(answer.get("detail").asString()).startsWith("Field '" + field + "' must be a number, but was '");
        assertThat(transactionRepository.count()).isZero();
    }

    private static String base(String kind) {
        return switch (kind) {
            case "trade" -> TRADE;
            case "transfer" -> TRANSFER;
            case "movement" -> MOVEMENT;
            case "property" -> PROPERTY;
            default -> "\"kind\":\"AMEND\",\"reason\":\"typo\"";
        };
    }

    @Test
    void loans_whenAnAmountDoesNotFit_saysSoInPlainWords() {
        // Given
        String loan = "\"calculationType\":\"EMI\",\"rateOfInterest\":8,\"months\":12,\"principalAmount\":";

        // When / Then — 11 digits are taken before the point
        assertThat(refused("/api/v1/public/finances/loans", loan + "\"abc\"").get("detail").asString())
                .isEqualTo("Field 'principalAmount' must be a number, but was 'abc'");
        assertThat(refused("/api/v1/public/finances/loans", loan + "123456789012").get("detail").asString())
                .isEqualTo("Field 'principalAmount' must have at most 11 digits before the decimal point and 2 after it");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '~', value = {
            "/custody-transfers | transfer | \"transferDate\":\"2025-06-10\",\"quantity\":1e200 | quantity | TOO_LARGE",
            "/custody-transfers | transfer | \"transferDate\":\"0202-06-10\",\"quantity\":1 | transferDate | TOO_EARLY",
            "/movements | movement | \"movementDate\":\"2025-06-10\",\"quantity\":1000000000001 | quantity | TOO_LARGE",
            "/movements | movement | \"movementDate\":\"1899-12-31\",\"quantity\":1 | movementDate | TOO_EARLY",
            "/transactions/any/amendments/preview | amendment | \"price\":1e200 | price | TOO_LARGE",
            "/transactions/any/amendments/preview | amendment | \"transactionDate\":\"0202-06-02\" | transactionDate | TOO_EARLY",
            "/properties/sales | property | \"acquiredOn\":\"0001-01-01\",\"costRupees\":1 | acquiredOn | TOO_EARLY",
            "/properties/sales | property | \"acquiredOn\":\"2001-01-01\",\"costRupees\":1e300 | costRupees | TOO_LARGE",
            "/properties/sales | property | \"acquiredOn\":\"2001-01-01\",\"costRupees\":1,\"transferExpenses\":{\"BROKERAGE\":1e300} | transferExpenses[BROKERAGE] | TOO_LARGE",
            "/properties/sales | property | \"acquiredOn\":\"2001-01-01\",\"costRupees\":1,\"improvements\":[{\"improvedOn\":\"2002-01-01\",\"costRupees\":1e300}] | improvements[0].costRupees | TOO_LARGE"})
    void anEntry_whenItsSizeOrDateIsImpossible_expected400NamingIt(String route, String kind, String fact, String field, String code) {
        // When / Then — W-952
        assertFault(refused(ME + route, base(kind) + "," + fact), field, code);
    }

    @Test
    void aProperty_whenAPreviousOwnersExpenseIsImpossible_expected400NamingIt() {
        // When / Then — an amount inside a map inside a record
        assertFault(refused(ME + "/properties/sales", PROPERTY + ",\"acquiredOn\":\"2001-01-01\",\"acquisitionMode\":\"GIFT\",\"previousOwner\":"
                + "{\"acquiredOn\":\"1990-01-01\",\"costRupees\":1,\"acquisitionExpenses\":{\"LEGAL_FEE\":1e300},\"improvements\":[]}"),
                "previousOwner.acquisitionExpenses[LEGAL_FEE]", "TOO_LARGE");
    }

    @Test
    void openings_whenTheSharesWereBoughtByAnImpossibleDay_expected400NamingIt() {
        // Given — only a statement of today opens positions
        byte[] today = fyersStatement(LocalDate.now(ZoneId.of("Asia/Kolkata")));

        // When / Then
        assertFault(uploaded("/holdings/openings", UploadForm.of("holdings.csv", today).with("brokerName", "FYERS")
                .with("acquiredOnOrBefore", "0202-06-02"), HttpStatus.BAD_REQUEST), "acquiredOnOrBefore", "TOO_EARLY");
    }

    @Test
    void addTransaction_whenTheSegmentIsEmpty_recordsADelivery() {
        // When — W-954: a 500 until then
        answered(HttpMethod.POST, ME + "/transaction/v2", MediaType.APPLICATION_JSON, "{" + TRADE + ",\"price\":100,\"quantity\":10,\"segment\":null}",
                generateToken(USER), HttpStatus.OK);

        // Then
        assertThat(transactionRepository.findByEmail(USER)).extracting(TransactionEntity::getSegment).containsExactly(TradeSegment.DELIVERY);
    }

    @Test
    void addTransaction_whenItIsDatedInTheYear202_expected400AndStoresNothing() {
        // When
        JsonNode answer = refused(ME + "/transaction/v2", TRADE.replace("2025-06-10", "0202-06-02") + ",\"price\":100,\"quantity\":10");

        // Then
        assertThat(answer.at("/refusal/reason").asString()).isEqualTo("DATED_TOO_EARLY");
        assertThat(answer.at("/refusal/field").asString()).isEqualTo("transactionDate");
        assertThat(transactionRepository.count()).isZero();
    }

    @ParameterizedTest
    @CsvSource({"/properties/sales, property, propertyName, 201", "/movements, movement, notes, 1001", "/custody-transfers, transfer, notes, 1001",
            "/transactions/any/amendments/preview, amendment, reason, 1001"})
    void anEntry_whenATextIsTooLong_expected400NamingIt(String route, String kind, String field, int length) {
        // Given — the last of two values under one name is the one read
        String dates = switch (kind) {
            case "transfer" -> ",\"transferDate\":\"2025-06-10\",\"quantity\":1";
            case "movement" -> ",\"movementDate\":\"2025-06-10\",\"quantity\":1";
            case "property" -> ",\"acquiredOn\":\"2001-01-01\",\"costRupees\":1";
            default -> "";
        };

        // When / Then — W-954
        assertFault(refused(ME + route, base(kind) + dates + ",\"" + field + "\":\"" + "x".repeat(length) + "\""), field, "TOO_LONG");
    }

    @ParameterizedTest
    @CsvSource({"/holdings/reconciliations, ZERODHA", "/holdings/reconciliations, UPSTOX", "/holdings/reconciliations, FYERS", "/tradebook-imports, ZERODHA",
            "/tradebook-checks, UPSTOX"})
    void aBrokersFile_whenItIsEmptyOrDamaged_saysWhichInOurWords(String route, String broker) {
        // When — W-953
        JsonNode empty = uploaded(route, UploadForm.of("a.xlsx", new byte[0]).with("brokerName", broker), HttpStatus.BAD_REQUEST);
        JsonNode damaged = uploaded(route, UploadForm.of("a.xlsx", new byte[] {1, 2, 3, 4, 5, 6, 7, 8, 9}).with("brokerName", broker), HttpStatus.BAD_REQUEST);

        // Then
        assertThat(empty.at("/refusal/reason").asString()).isEqualTo("FILE_EMPTY");
        assertThat(damaged.at("/refusal/reason").asString()).isEqualTo("NOT_THIS_BROKERS_FILE");
        assertThat(damaged.get("detail").asString()).doesNotContain("OOXML").doesNotContain("Office Open XML");
    }

    @Test
    void aTemplate_whenItIsEmpty_saysSo() {
        assertThat(uploaded("/transactions/template-imports?quarter=Q1", UploadForm.ofWorkbook("a.xlsx", new byte[0]), HttpStatus.BAD_REQUEST)
                .at("/refusal/reason").asString()).isEqualTo("FILE_EMPTY");
    }

    @Test
    void aDraftsSave_whenItNamesNoRevision_saysSoAsACode() {
        // When / Then — W-955: a sentence only until then
        assertThat(answered(HttpMethod.PATCH, "/api/v1/me/tax/drafts/any", MediaType.APPLICATION_JSON, "[]", generateToken(USER), HttpStatus.BAD_REQUEST)
                .at("/refusal/reason").asString()).isEqualTo("REVISION_MISSING");
    }

    @Test
    void aStockSearch_whenNothingIsTyped_namesTheParameter() {
        // When / Then
        assertFault(answered(HttpMethod.GET, "/api/v1/me/portfolio/instruments?search=", MediaType.APPLICATION_JSON, null, generateToken(USER), HttpStatus.BAD_REQUEST),
                "search", "MISSING");
    }

    @Test
    void xirr_whenAPriceIsEmpty_expected400NamingIt() {
        // When / Then — a 500 until W-955
        assertFault(refused(ME + "/analytics/xirr", "\"currentPrices\":[null]"), "currentPrices[0]", "MISSING");
    }
}
