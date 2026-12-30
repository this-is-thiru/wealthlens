package com.thiru.wealthlens.shared.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.identity.privacy.GrievanceStatement;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitMonthlyRequest;
import com.thiru.wealthlens.portfolio.charges.dto.request.ChargeAccountChanges;
import com.thiru.wealthlens.portfolio.charges.dto.request.ChargeAccountRequest;
import com.thiru.wealthlens.portfolio.charges.dto.request.ChargeSimulationRequest;
import com.thiru.wealthlens.portfolio.holding.dto.CustodyTransferRequest;
import com.thiru.wealthlens.portfolio.holding.dto.SecurityMovementRequest;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerImportStartRequest;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.XirrRequest;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.ShareEvidence;
import com.thiru.wealthlens.tax.planning.profile.BankAccountRequest;
import com.thiru.wealthlens.tax.planning.profile.EmployerRequest;
import com.thiru.wealthlens.tax.planning.profile.FamilyMemberRequest;
import com.thiru.wealthlens.tax.planning.profile.LandlordRequest;
import com.thiru.wealthlens.tax.planning.profile.LenderRequest;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfileRequest;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.json.JsonMapper;

/** What a person types has the same limits wherever they type it (W-955). */
class EntryLimitsTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String CHIT = "\"grossAmount\":1000000,\"instalmentCount\":20,\"firstInstalmentDate\":\"2026-01-01\",\"defaultMonthlyAmount\":50000,"
            + "\"payout\":{\"amount\":900000,\"monthNumber\":10}";

    private static List<String> faults(Class<?> type, String body) {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            return factory.getValidator().validate((Object) JSON.readValue("{" + body + "}", type)).stream()
                    .map(fault -> fault.getPropertyPath() + " " + fault.getMessage()).toList();
        }
    }

    private static Stream<Arguments> datesBefore1900() {
        String offer = "\"offer\":{\"transferredOn\":\"%1$s\",\"valuedOn\":\"%1$s\",\"listedOn\":\"2025-02-01\",\"listingExchange\":\"NSE\",\"valuePerUnitRupees\":1}";
        return Stream.of(
                Arguments.of(TaxpayerProfileRequest.class, "\"dateOfBirth\":\"0202-06-02\"", List.of("dateOfBirth")),
                Arguments.of(TaxpayerProfileRequest.class, "\"dateOfDeath\":\"0202-06-02\"", List.of("dateOfDeath")),
                Arguments.of(FamilyMemberRequest.class, "\"dateOfBirth\":\"0202-06-02\"", List.of("dateOfBirth")),
                Arguments.of(FamilyMemberRequest.class, "\"dateOfDeath\":\"0202-06-02\"", List.of("dateOfDeath")),
                Arguments.of(BrokerImportStartRequest.class, "\"brokerName\":\"ZERODHA\",\"startsOn\":\"0202-06-02\"", List.of("startsOn")),
                Arguments.of(ChargeAccountRequest.class, "\"brokerName\":\"ZERODHA\",\"dematAccountId\":\"1234567890123456\",\"amcFrequency\":\"ANNUALLY\","
                        + "\"openedOn\":\"0202-06-02\"", List.of("openedOn")),
                Arguments.of(ChargeAccountChanges.class, "\"accountHolderId\":\"h\",\"amcFrequency\":\"ANNUALLY\",\"status\":\"ACTIVE\",\"openedOn\":\"0202-06-02\"",
                        List.of("openedOn")),
                Arguments.of(ChitMonthlyRequest.class, CHIT.replace("2026-01-01", "0202-06-02"), List.of("firstInstalmentDate")),
                Arguments.of(ChitMonthlyRequest.class, CHIT + ",\"valuationDate\":\"0202-06-02\"", List.of("valuationDate")),
                Arguments.of(ChitMonthlyRequest.class, CHIT.replace("\"monthNumber\":10", "\"date\":\"0202-06-02\""), List.of("payout.date")),
                Arguments.of(ChitMonthlyRequest.class, CHIT + ",\"difference\":{\"deferred\":{\"amount\":1,\"date\":\"0202-06-02\"}}",
                        List.of("difference.deferred.date")),
                Arguments.of(ShareEvidence.class, offer.formatted("0202-06-02"), List.of("offer.transferredOn", "offer.valuedOn")),
                Arguments.of(ShareEvidence.class, "\"acquisition\":{\"acquiredOn\":\"0202-06-02\",\"choice\":\"ACTUAL_COST\"}", List.of("acquisition.acquiredOn")));
    }

    @ParameterizedTest
    @MethodSource("datesBefore1900")
    void aRequest_whenADateIsBefore1900_namesIt(Class<?> type, String body, List<String> fields) {
        // When / Then
        assertThat(faults(type, body)).containsExactlyInAnyOrderElementsOf(fields.stream().map(field -> field + " must be 1900-01-01 or later").toList());
    }

    private static Stream<Arguments> amountsTooLarge() {
        String most = " must be at most 1000000000000";
        String digits = " must have at most 11 digits before the decimal point and 2 after it";
        return Stream.of(
                Arguments.of(XirrRequest.class, "\"currentPrices\":[{\"stockCode\":\"TCS\",\"price\":1000000000001}]", "currentPrices[0].price" + most),
                Arguments.of(ChargeSimulationRequest.class, "\"price\":1000000000001", "price" + most),
                Arguments.of(ChargeSimulationRequest.class, "\"quantity\":1000000000001", "quantity" + most),
                Arguments.of(ShareEvidence.class, "\"acquisition\":{\"acquiredOn\":\"2001-01-01\",\"choice\":\"FAIR_MARKET_VALUE\",\"valuedOn\":\"2001-04-01\","
                        + "\"valuePerUnitRupees\":1000000000001}", "acquisition.valuePerUnitRupees" + most),
                Arguments.of(ChitMonthlyRequest.class, CHIT.replace("1000000,", "100000000000,"), "grossAmount" + digits),
                Arguments.of(ChitMonthlyRequest.class, CHIT.replace("900000,", "900000.123,"), "payout.amount" + digits));
    }

    @ParameterizedTest
    @MethodSource("amountsTooLarge")
    void aRequest_whenAnAmountIsImpossible_namesIt(Class<?> type, String body, String fault) {
        // When / Then
        assertThat(faults(type, body)).containsExactly(fault);
    }

    private static Stream<Arguments> texts() {
        return Stream.of(
                Arguments.of(EmployerRequest.class, "", "address", 1000),
                Arguments.of(LandlordRequest.class, "", "address", 1000),
                Arguments.of(LenderRequest.class, "", "address", 1000),
                Arguments.of(BankAccountRequest.class, "", "bankName", 200),
                Arguments.of(BankAccountRequest.class, "", "ifsc", 200),
                Arguments.of(BankAccountRequest.class, "", "maskedNumber", 200),
                Arguments.of(AssetRequest.class, "", "idempotencyKey", 200),
                Arguments.of(GrievanceStatement.class, "", "text", 10_000),
                Arguments.of(SecurityMovementRequest.class, "\"stockCode\":\"ACME\",\"direction\":\"CREDIT\",\"reasonCode\":\"ESOP_CREDIT\",\"quantity\":1,"
                        + "\"movementDate\":\"2025-06-10\",", "stockName", 1000),
                Arguments.of(CustodyTransferRequest.class, "\"fromBroker\":\"ZERODHA\",\"toBroker\":\"UPSTOX\",\"assetType\":\"EQUITY\",\"stockCode\":\"ACME\","
                        + "\"quantity\":1,\"transferDate\":\"2025-06-10\",", "stockName", 1000));
    }

    @ParameterizedTest
    @MethodSource("texts")
    void aRequest_whenATextIsPastItsLimit_namesItAndTakesTheLongest(Class<?> type, String rest, String field, int longest) {
        // When / Then
        assertThat(faults(type, rest + "\"" + field + "\":\"" + "x".repeat(longest) + "\"")).isEmpty();
        assertThat(faults(type, rest + "\"" + field + "\":\"" + "x".repeat(longest + 1) + "\""))
                .containsExactly(field + " must be at most " + longest + " characters long");
    }
}
