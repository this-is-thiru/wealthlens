package com.thiru.wealthlens.integration.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.LinkedMultiValueMap;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A request the caller got wrong answers with the caller's status on the real routes, through the real filter chain
 * (W-263): one request for each kind of binding failure the controllers can meet, on a route of each module that has
 * it. {@code ControllerAdviserTest} holds the same wording per bound type; only this tier shows a route is reached.
 */
class CallerMistakeIntegrationTest extends AbstractIntegrationTest {

    private static final String OPERATOR = "caller-mistake-it@example.com";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private ResponseEntity<String> exchange(HttpMethod method, String path, MediaType contentType, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(contentType);
        headers.setBearerAuth(generateToken(OPERATOR, "SUPER_USER"));
        return exchange(URI.create(serverUrl + path), method, new HttpEntity<>(body, headers),
                String.class);
    }

    private static void assertAnswered(ResponseEntity<String> response, HttpStatus status, String message) {
        assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(status);
        assertThat(JSON.readTree(response.getBody()).get("detail").asString()).isEqualTo(message);
    }

    @Test
    void due_whenTheFrequencyIsNotOne_expected400ListingTheFrequencies() {
        assertAnswered(exchange(HttpMethod.GET, "/api/v1/admin/charges/charge-accounts/due?frequency=WEEKLY&billedThrough=2026-11-01",
                MediaType.APPLICATION_JSON, null), HttpStatus.BAD_REQUEST,
                "Parameter 'frequency' must be one of [ANNUALLY, QUARTERLY], but was 'WEEKLY'");
    }

    @Test
    void due_whenBilledThroughIsNotADate_expected400NamingTheDateFormat() {
        assertAnswered(exchange(HttpMethod.GET, "/api/v1/admin/charges/charge-accounts/due?frequency=ANNUALLY&billedThrough=01-11-2026",
                MediaType.APPLICATION_JSON, null), HttpStatus.BAD_REQUEST,
                "Parameter 'billedThrough' must be a date as yyyy-MM-dd, but was '01-11-2026'");
    }

    @Test
    void updatePriority_whenThePriorityIsNotANumber_expected400NamingAWholeNumber() {
        // Since W-358c3a the priority is a body field, not a path segment (D-859)
        assertAnswered(exchange(HttpMethod.PATCH, "/api/v1/admin/corporate-actions/any-id", MediaType.APPLICATION_JSON,
                Map.of("priority", "high")), HttpStatus.BAD_REQUEST, "Field 'priority' must be a whole number, but was 'high'");
    }

    @Test
    void uploadTransactions_whenTheFileIsMissing_expected400NamingThePart() {
        // Given — a multipart request carrying the quarter and no file
        LinkedMultiValueMap<String, Object> parts = new LinkedMultiValueMap<>();
        parts.add("quarter", "Q1");

        // When / Then
        assertAnswered(exchange(HttpMethod.POST, "/api/v1/me/portfolio/transactions/uploads",
                MediaType.MULTIPART_FORM_DATA, parts), HttpStatus.BAD_REQUEST, "Required part 'file' is not present");
    }

    @Test
    void due_whenTheMethodIsNotServed_expected405() {
        ResponseEntity<String> response = exchange(HttpMethod.DELETE,
                "/api/v1/admin/charges/charge-accounts/due?frequency=ANNUALLY&billedThrough=2026-11-01", MediaType.APPLICATION_JSON, null);

        assertAnswered(response, HttpStatus.METHOD_NOT_ALLOWED, "This route does not accept DELETE; it accepts GET");
    }

    @Test
    void addTransactionV2_whenTheBodyIsNotJson_expected415() {
        ResponseEntity<String> response = exchange(HttpMethod.POST, "/api/v1/me/portfolio/transaction/v2",
                MediaType.APPLICATION_PDF, "not json");

        // Then — W-388b: the types named are the route's converters', so only the JSON one is pinned
        assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(JSON.readTree(response.getBody()).get("detail").asString()).startsWith("This route does not read application/pdf; send ")
                .contains("application/json");
    }

    @Test
    void anUnknownRoute_whenCalledWithALogin_expected404InOurWords() {
        // When — W-388b: Spring said "No static resource …"
        ResponseEntity<String> response = exchange(HttpMethod.GET, "/api/v1/me/portfolio/no-such-route", MediaType.APPLICATION_JSON, null);

        // Then
        assertAnswered(response, HttpStatus.NOT_FOUND, "No route answers this path");
    }

    @Test
    void simulate_whenThereIsNoBody_expected400SayingSo() {
        assertAnswered(exchange(HttpMethod.POST, "/api/v1/me/charges/simulate", MediaType.APPLICATION_JSON, null), HttpStatus.BAD_REQUEST,
                "The request body is missing");
    }

    @Test
    void simulate_whenTheBodyNamesAnEmail_expected400NamingIt() {
        // W-382a: the body's email priced against that user's charges; the caller now comes from the token
        assertAnswered(exchange(HttpMethod.POST, "/api/v1/me/charges/simulate", MediaType.APPLICATION_JSON,
                "{\"email\":\"someone-else@example.com\",\"brokerName\":\"ZERODHA\",\"assetType\":\"EQUITY\",\"event\":\"SELL\","
                        + "\"transactionDate\":\"2025-06-02\",\"stockCode\":\"INFY\",\"price\":1000.0,\"quantity\":10}"),
                HttpStatus.BAD_REQUEST, "Field 'email' is not one this request accepts");
    }

    @Test
    void simulate_whenThePriceIsNotANumber_expected400NamingTheFieldAndValue() {
        assertAnswered(exchange(HttpMethod.POST, "/api/v1/me/charges/simulate", MediaType.APPLICATION_JSON, "{\"price\":\"abc\"}"),
                HttpStatus.BAD_REQUEST, "Field 'price' must be a number, but was 'abc'");
    }

    @Test
    void publish_whenARuleOmitsAPrimitive_expected400NamingItsPath() {
        // W-264b scenario 4: Jackson's text named DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES
        assertAnswered(exchange(HttpMethod.POST, "/api/v1/admin/charges/charge-schedules", MediaType.APPLICATION_JSON,
                "{\"scheduleCode\":\"X\",\"rules\":[{\"code\":\"STT\"}]}"), HttpStatus.BAD_REQUEST,
                "Field 'rules[0].perLot' must be true or false");
    }

    @Test
    void registerChargeAccount_whenTheBodyNamesNothing_expected400NamingEachRequiredFieldAndStoresNothing() {
        // W-358d4: an empty body was stored as an account with every field null — no broker, no demat id, no AMC frequency
        assertAnswered(exchange(HttpMethod.POST, "/api/v1/me/charges/charge-accounts", MediaType.APPLICATION_JSON, "{}"), HttpStatus.BAD_REQUEST,
                "Field 'amcFrequency' must not be null; field 'brokerName' must not be null; field 'dematAccountId' must not be blank");
        assertThat(chargeAccountRepository.count()).isZero();
    }

    @Test
    void addCorporateAction_whenTheActionHasNoType_expected400NamingIt() {
        // W-358d4: a missing type crashed the perform with a 500 naming the code's insides; since W-356a an action's body is
        // read only where it is recorded
        assertAnswered(exchange(HttpMethod.POST, "/api/v1/admin/corporate-actions", MediaType.APPLICATION_JSON, "{\"stockCode\": \"RELIANCE\"}"),
                HttpStatus.BAD_REQUEST, "Field 'type' must not be null");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "/api/v1/me/portfolio/transaction/v2 | stockCode       | A trade must name its stock code",
        "/api/v1/me/portfolio/transaction/v2 | brokerName      | A trade must name its broker",
        "/api/v1/me/portfolio/transaction/v2 | transactionType | A trade must say whether it is a BUY or a SELL",
        "/api/v1/me/portfolio/transaction/v2 | transactionDate | A trade must carry its transaction date; it is not taken to be today"})
    void addTransaction_whenARequiredFieldIsMissing_expected400NamingItAndStoresNothing(String route, String missing, String message) {
        // W-365: without a stock, broker or date the trade was stored; without a type it crashed with a 500
        Map<String, Object> trade = new LinkedHashMap<>(Map.of("stockCode", "RELIANCE", "brokerName", "ZERODHA", "assetType", "EQUITY",
                "exchangeName", "NSE", "transactionType", "BUY", "price", 1000.0, "quantity", 10.0, "transactionDate", "2025-06-10"));
        trade.remove(missing);

        assertAnswered(exchange(HttpMethod.POST, route, MediaType.APPLICATION_JSON, trade), HttpStatus.BAD_REQUEST, message);
        assertThat(transactionRepository.count()).isZero();
    }

    @Test
    void calculate_whenTheCalculationTypeIsMissing_expected400NamingIt() {
        // W-365: the service switched on a null type, a 500
        assertAnswered(exchange(HttpMethod.POST, "/api/v1/public/finances/calculate", MediaType.APPLICATION_JSON,
                "{\"principalAmount\": 100000, \"rateOfInterest\": 9, \"timePeriod\": 12, \"finalAmount\": 0, \"emiAmount\": 0}"), HttpStatus.BAD_REQUEST, "Field 'calculationType' must not be null");
    }

    @Test
    void calculateInterestRate_whenTheStepUpFrequencyIsMissing_expected400NamingIt() {
        // W-365: the calculator read a null frequency's months, a 500
        assertAnswered(exchange(HttpMethod.POST, "/api/v1/public/finances/interest-rate", MediaType.APPLICATION_JSON,
                "{\"initialAmount\": 5000, \"stepUpRate\": 10, \"months\": 12, \"targetAmount\": 100000}"), HttpStatus.BAD_REQUEST, "Field 'stepUpFrequency' must not be null");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "price     | price is required; it may be 0 for a free allotment",
        "stockCode | stockCode is required on a BUY or a SELL of anything but a share: it finds the scheme's own charges, such as an exit load"})
    void simulate_whenATradeLeavesOutWhatPricesIt_expected400NamingIt(String missing, String message) {
        // W-365: a missing price was read as 0 and a missing stock code priced no instrument charge, both answered 200
        Map<String, Object> trade = new LinkedHashMap<>(Map.of("brokerName", "ZERODHA", "assetType", "MUTUAL_FUND", "event", "SELL",
                "transactionDate", "2025-06-02", "stockCode", "INFY", "price", 1000.0, "quantity", 10));
        trade.remove(missing);

        assertAnswered(exchange(HttpMethod.POST, "/api/v1/me/charges/simulate", MediaType.APPLICATION_JSON, trade),
                HttpStatus.BAD_REQUEST, message);
    }

    @Test
    void searchAssets_whenADateFilterIsNotADate_expected400NamingIt() {
        // Given — W-415: a date filter's value one digit short, as the api-collection once sent it (a 500 until then)
        String body = """
                {"queryFilters": [{"filterKey": "transaction_date", "operation": "LESSER_THAN_OR_EQUAL_TO", "value": "2024-12-3",
                  "logicalOperation": "AND", "expressionLogicalOperation": "AND", "allowEmptyOrNull": false, "caseSensitive": false,
                  "isDateField": true}]}""";

        // When / Then
        assertAnswered(exchange(HttpMethod.POST, "/api/v1/me/portfolio/assets/search", MediaType.APPLICATION_JSON, body),
                HttpStatus.BAD_REQUEST, "A date filter's value must be a date as yyyy-MM-dd; got '2024-12-3' for transaction_date");
    }

    @Test
    void searchAssets_whenAFilterAsksForOrOutsideAGroup_expected400NamingTheGroup() {
        // Given — W-663: OR was accepted and joined by AND; the field's own type now says whether a value is a date
        String body = """
                {"queryFilters": [{"filterKey": "stock_code", "operation": "EQUALS", "value": "TCS", "logicalOperation": "OR"}]}""";

        // When / Then
        assertAnswered(exchange(HttpMethod.POST, "/api/v1/me/portfolio/assets/search", MediaType.APPLICATION_JSON, body),
                HttpStatus.BAD_REQUEST, "Filters are joined by AND; put the ones of which any may hold in a group: {\"anyOf\": [...]}");
    }

    @Test
    void uploadTransactions_whenTheMultipartBodyCannotBeParsed_expected400() {
        // Given — W-415: a part that opens and never closes, as a client that could not finish reading its file sends (a 500)
        MediaType multipart = MediaType.parseMediaType("multipart/form-data; boundary=wl415");
        String cutOff = "--wl415\r\nContent-Disposition: form-data; name=\"file\"; filename=\"trades.csv\"\r\n\r\nstock_code,quan";

        // When / Then
        assertAnswered(exchange(HttpMethod.POST, "/api/v1/me/portfolio/transactions/uploads?quarter=Q1", multipart, cutOff),
                HttpStatus.BAD_REQUEST, "The upload could not be read as multipart form data");
    }

    private JsonNode answered(HttpMethod method, String path, Object body, HttpStatus status) {
        ResponseEntity<String> response = exchange(method, path, MediaType.APPLICATION_JSON, body);
        assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(status);
        return JSON.readTree(response.getBody());
    }

    private static void assertFault(JsonNode answer, String field, String code) {
        assertThat(answer.at("/refusal/reason").asString()).isEqualTo("FIELDS_NOT_VALID");
        assertThat(answer.at("/refusal/fields")).extracting(fault -> fault.get("field").asString(), fault -> fault.get("reason").asString())
                .containsExactly(tuple(field, code));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "/api/v1/me/portfolio/holding-entries?from=31-12-2026&to=2026-12-31|from|WRONG_FORMAT|a date as yyyy-MM-dd, but was '31-12-2026'",
            "/api/v1/me/portfolio/holding-entries?fromCorporateAction=perhaps|fromCorporateAction|WRONG_FORMAT|true or false, but was 'perhaps'",
            "/api/v1/me/charges/user-charges?from=June|from|WRONG_FORMAT|a date as yyyy-MM-dd, but was 'June'"})
    void aListsFilter_whenItIsOfTheWrongType_expected400InOurWords(String path, String field, String code, String accepted) {
        // When — W-905: Spring's text, naming its classes, reached the caller
        JsonNode answer = answered(HttpMethod.GET, path, null, HttpStatus.BAD_REQUEST);

        // Then
        assertThat(answer.get("detail").asString()).isEqualTo("Parameter '" + field + "' must be " + accepted);
        assertFault(answer, field, code);
    }

    @Test
    void pendingTrades_whenTheBrokerIsNotOne_expected400ListingTheBrokers() {
        // When
        JsonNode answer = answered(HttpMethod.GET, "/api/v1/me/portfolio/pending-trades?brokerName=FOO", null, HttpStatus.BAD_REQUEST);

        // Then
        assertThat(answer.get("detail").asString()).startsWith("Parameter 'brokerName' must be one of [").endsWith("], but was 'FOO'");
        assertFault(answer, "brokerName", "VALUE_NOT_ACCEPTED");
        assertThat(answer.at("/refusal/fields/0/accepted")).extracting(JsonNode::asString).contains("ZERODHA");
    }

    @ParameterizedTest
    @CsvSource({"/api/v1/me/portfolio/properties/sales?search=%00", "/api/v1/me/portfolio/pending-trades?search=Tata%00"})
    void search_whenItHoldsAZeroCharacter_expected400NamingIt(String path) {
        // When / Then — W-906: the database refused the text, a 500
        assertFault(answered(HttpMethod.GET, path, null, HttpStatus.BAD_REQUEST), "search", "ZERO_CHARACTER");
    }

    @ParameterizedTest
    @CsvSource({"POST, /api/v1/me/portfolio/account-holders, name", "PATCH, /api/v1/me/tax/drafts/none, value",
            "POST, /api/v1/public/auth/login, email"})
    void body_whenATextHoldsAZeroCharacter_expected400NamingTheField(String method, String path, String field) {
        // Given — read before the route's own type is bound, so any body is covered
        String body = "{\"" + field + "\": \"a" + "\\" + "u0000" + "b\"}";

        // When / Then
        assertFault(answered(HttpMethod.valueOf(method), path, body, HttpStatus.BAD_REQUEST), field, "ZERO_CHARACTER");
    }

    @ParameterizedTest
    @CsvSource({"transactions, 10737419", "transactions, 99999999999999", "holding-entries, 2147483647"})
    void aPagedList_whenThePageIsPastTheLast_expected400NamingIt(String list, String page) {
        // When — W-907: 2,147,483,647 rows can be counted to, 200 a page, so page 10,737,418 is the last
        JsonNode answer = answered(HttpMethod.GET, "/api/v1/me/portfolio/" + list + "?page=" + page, null, HttpStatus.BAD_REQUEST);

        // Then
        assertThat(answer.get("detail").asString()).isEqualTo("Parameter 'page' must be at most 10737418");
        assertFault(answer, "page", "TOO_LARGE");
    }

    @Test
    void aPagedList_whenThePageIsTheLastAllowed_isAnEmptyPage() {
        assertThat(answered(HttpMethod.GET, "/api/v1/me/portfolio/transactions?page=10737418&size=200", null, HttpStatus.OK).get("content")).isEmpty();
    }

    @Test
    void accountHolders_whenAskedForInXml_expected406() {
        // Given
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(OPERATOR, "SUPER_USER"));
        headers.set(HttpHeaders.ACCEPT, "text/xml");

        // When
        ResponseEntity<String> response = exchange(URI.create(serverUrl + "/api/v1/me/portfolio/account-holders"), HttpMethod.GET,
                new HttpEntity<>(null, headers), String.class);

        // Then — W-907: a 500 until then
        assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        assertThat(JSON.readTree(response.getBody()).get("detail").asString())
                .startsWith("This route does not answer in the format asked for").contains("application/json");
    }

    @Test
    void loans_whenTwoFieldsAreWrong_expected400GivingEachWithItsCode() {
        // When
        JsonNode answer = answered(HttpMethod.POST, "/api/v1/public/finances/loans",
                "{\"calculationType\":\"EMI\",\"principalAmount\":-5,\"rateOfInterest\":8,\"months\":0}", HttpStatus.BAD_REQUEST);

        // Then — W-908: the sentence is as it was
        assertThat(answer.get("detail").asString())
                .isEqualTo("Field 'months' must be greater than or equal to 1; field 'principalAmount' must be greater than 0");
        assertThat(answer.at("/refusal/fields")).extracting(fault -> fault.get("field").asString(), fault -> fault.get("reason").asString())
                .containsExactly(tuple("months", "TOO_SMALL"), tuple("principalAmount", "TOO_SMALL"));
    }

    @ParameterizedTest
    @CsvSource({"/api/v1/me/portfolio/account-holders", "/api/v1/me/tax/profiles"})
    void aName_whenItIsPastTwoHundredCharacters_expected400(String path) {
        // When / Then — W-909
        assertFault(answered(HttpMethod.POST, path, Map.of("name", "x".repeat(201)), HttpStatus.BAD_REQUEST), "name", "TOO_LONG");
    }
}
