package com.thiru.wealthlens.integration;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.brokercharges.service.ChargeSeederService;
import com.thiru.wealthlens.corporate.dto.CorporateActionDto;
import com.thiru.wealthlens.corporate.dto.CorporateActionPerformDto;
import com.thiru.wealthlens.corporate.dto.CorporateActionPerformResult;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionLegKind;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionPerformOutcome;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.AppliedCorporateActionEntity;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.entity.CorporateActionLegEntity;
import com.thiru.wealthlens.corporate.entity.model.DemergerDetail;
import com.thiru.wealthlens.corporate.repository.CorporateActionLegRepository;
import com.thiru.wealthlens.corporate.repository.CorporateActionRepository;
import com.thiru.wealthlens.corporate.service.CorporateActionService;
import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.CapitalGainsSummary;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.service.CapitalGainsSummaryService;
import com.thiru.wealthlens.portfolio.service.PortfolioService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import io.restassured.RestAssured;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.*;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public class CorporateActionIntegrationTest extends AbstractIntegrationTest {

    /** The codes these tests trade, so each trade carries an ISIN (W-522). */
    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("RELIANCE", "TCS", "RIL", "RELIANCE_RE", "RELIANCE_EPL", "MAINSCHEME", "SIDEPOCKET");
    }

    @Autowired
    private CorporateActionService corporateActionService;

    @Autowired
    private CorporateActionRepository corporateActionRepository;

    @Autowired
    private CorporateActionLegRepository corporateActionLegRepository;

    @Autowired
    private PortfolioService portfolioService;

    @Autowired
    private CapitalGainsSummaryService capitalGainsSummaryService;

    @Autowired
    private ChargeSeederService chargeSeederService;

    private String baseUrl() {
        return "http://localhost:" + RestAssured.port;
    }

    private RestTemplate createNoErrorRestTemplate() {
        RestTemplate rt = new RestTemplate();
        rt.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) throws IOException {
                return false;
            }
        });
        return rt;
    }

    // ========== VALIDATION: addCorporateAction null DTO body ==========

    @Test
    void addCorporateAction_whenNullDtoBody_throwsException() {
        // GIVEN
        String token = generateToken("test@example.com", "SUPER_USER");

        // WHEN / THEN
        given()
                .header("Authorization", "Bearer " + token)
                .contentType("application/json")
                .body("null")
                .when()
                .post("/api/v1/admin/corporate-actions")
                .then()
                .statusCode(HttpStatus.BAD_REQUEST.value());
    }

    // ========== VALIDATION: addCorporateAction blank stock code ==========

    @Test
    void addCorporateAction_whenBlankStockCode_throwsException() {
        // GIVEN
        CorporateActionDto dto = new CorporateActionDto();
        dto.setStockCode("");
        dto.setType(CorporateActionType.BONUS);
        dto.setRecordDate(LocalDate.of(2024, 1, 15));
        dto.setExDate(LocalDate.of(2024, 1, 20));
        dto.setRatio("1:1");

        String token = generateToken("test@example.com", "SUPER_USER");

        // WHEN / THEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> corporateActionService.addCorporateAction(dto));

        assertEquals("Stock code is missing", exception.getMessage());
    }

    @Test
    void addCorporateAction_whenAStockCodeHasAnOuterSpace_throwsException() {
        // GIVEN — a bonus on "INFY ", a target " TCS" and a demerged "ITCHOTELS ": each would name a stock apart from the clean
        // code (W-345)
        CorporateActionDto spacedStock = spacedAction("INFY ", null, CorporateActionType.BONUS);
        CorporateActionDto spacedTarget = spacedAction("INFY", " TCS", CorporateActionType.BONUS);
        CorporateActionDto spacedDemerged = spacedAction("ITC", null, CorporateActionType.DEMERGER);
        spacedDemerged.setDemergerDetail(new CorporateActionDto.DemergerDetailDto("1:10", "100", "ITC", "ITC",
                List.of(new CorporateActionDto.DemergerStockDto("ITCHOTELS ", "ITC Hotels"))));

        // WHEN / THEN
        for (var refused : List.of(List.of(spacedStock, "\"INFY \""), List.of(spacedTarget, "\" TCS\""),
                List.of(spacedDemerged, "\"ITCHOTELS \""))) {
            IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                    () -> corporateActionService.addCorporateAction((CorporateActionDto) refused.get(0)));
            assertTrue(exception.getMessage().contains(refused.get(1) + " has a leading or trailing space"), exception.getMessage());
        }
    }

    private static CorporateActionDto spacedAction(String stockCode, String toStockCode, CorporateActionType type) {
        CorporateActionDto dto = new CorporateActionDto();
        dto.setStockCode(stockCode);
        dto.setToStockCode(toStockCode);
        dto.setType(type);
        dto.setRecordDate(LocalDate.of(2024, 1, 15));
        dto.setExDate(LocalDate.of(2024, 1, 20));
        dto.setRatio("1:1");
        return dto;
    }

    // ========== VALIDATION: addCorporateAction null type ==========

    @Test
    void addCorporateAction_whenNullType_throwsException() {
        // GIVEN
        CorporateActionDto dto = new CorporateActionDto();
        dto.setStockCode("RELIANCE");
        dto.setType(null);
        dto.setRecordDate(LocalDate.of(2024, 1, 15));
        dto.setExDate(LocalDate.of(2024, 1, 20));

        // WHEN / THEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> corporateActionService.addCorporateAction(dto));

        assertEquals("Invalid corporate action type", exception.getMessage());
    }

    // ========== VALIDATION: addCorporateAction null recordDate ==========

    @Test
    void addCorporateAction_whenNullRecordDate_throwsException() {
        // GIVEN
        CorporateActionDto dto = new CorporateActionDto();
        dto.setStockCode("RELIANCE");
        dto.setType(CorporateActionType.BONUS);
        dto.setRecordDate(null);
        dto.setExDate(LocalDate.of(2024, 1, 20));
        dto.setRatio("1:1");

        // WHEN / THEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> corporateActionService.addCorporateAction(dto));

        assertEquals("Record date is invalid", exception.getMessage());
    }

    // ========== W-561: a buyback without an ex-date, as runbook §1.51 enters it ==========

    @Test
    void addCorporateAction_whenABuybackGivesNoExDate_storesItWithItsWindowAndLeg() {
        // Given — runbook §1.51's request, word for word: the Bajaj Auto buyback, no ex-date (its Letter of Offer gives none)
        String body = """
                {"stockCode": "BAJAJ-AUTO", "stockName": "Bajaj Auto Ltd", "type": "BUYBACK", "assetType": "EQUITY",
                 "recordDate": "2024-02-29", "announcementDate": "2024-02-16",
                 "windowOpens": "2024-03-06", "windowCloses": "2024-03-13", "windowSettles": "2024-03-20",
                 "actionPrice": "10000", "priority": 1,
                 "legs": [{"kind": "CASH_PER_UNIT", "cashPerUnit": 10000}]}""";

        // When
        given().header("Authorization", "Bearer " + generateToken("admin@example.com", "SUPER_USER")).contentType("application/json")
                .body(body).post("/api/v1/admin/corporate-actions").then().statusCode(200);

        // Then — one buyback, no ex-date, the window as entered, one CASH_PER_UNIT leg of 10000
        List<CorporateActionEntity> buybacks = corporateActionRepository.findAll().stream()
                .filter(action -> action.getType() == CorporateActionType.BUYBACK).toList();
        assertEquals(1, buybacks.size());
        CorporateActionEntity stored = buybacks.getFirst();
        assertNull(stored.getExDate());
        assertEquals(LocalDate.of(2024, 3, 6), stored.getWindowOpens());
        assertEquals(LocalDate.of(2024, 3, 13), stored.getWindowCloses());
        assertEquals(LocalDate.of(2024, 3, 20), stored.getWindowSettles());
        List<CorporateActionLegEntity> legs = corporateActionLegRepository.findByCorporateActionIdOrderByLegIndexAsc(stored.getId());
        assertEquals(1, legs.size());
        assertEquals(CorporateActionLegKind.CASH_PER_UNIT, legs.getFirst().getKind());
        assertEquals(0, new BigDecimal("10000").compareTo(legs.getFirst().getCashPerUnit()));

        // And — a second run is refused, so §1.51 cannot store it twice
        given().header("Authorization", "Bearer " + generateToken("admin@example.com", "SUPER_USER")).contentType("application/json")
                .body(body).post("/api/v1/admin/corporate-actions").then().statusCode(400);
    }

    // ========== VALIDATION: addCorporateAction null exDate ==========

    @Test
    void addCorporateAction_whenNullExDate_throwsException() {
        // GIVEN
        CorporateActionDto dto = new CorporateActionDto();
        dto.setStockCode("RELIANCE");
        dto.setType(CorporateActionType.BONUS);
        dto.setRecordDate(LocalDate.of(2024, 1, 15));
        dto.setExDate(null);
        dto.setRatio("1:1");

        // WHEN / THEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> corporateActionService.addCorporateAction(dto));

        assertEquals("Ex date is invalid", exception.getMessage());
    }

    // ========== VALIDATION: addCorporateAction DEMERGER null demergerDetail ==========

    @Test
    void addCorporateActionDemerger_whenNullDemergerDetail_throwsException() {
        // GIVEN
        CorporateActionDto dto = new CorporateActionDto();
        dto.setStockCode("RELIANCE");
        dto.setType(CorporateActionType.DEMERGER);
        dto.setRecordDate(LocalDate.of(2024, 1, 15));
        dto.setExDate(LocalDate.of(2024, 1, 20));
        dto.setDemergerDetail(null);

        // WHEN / THEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> corporateActionService.addCorporateAction(dto));

        assertEquals("Demerger data is missing", exception.getMessage());
    }

    // ========== VALIDATION: addCorporateAction DEMERGER invalid ratio format ==========

    @Test
    void addCorporateActionDemerger_whenInvalidRatioFormat_throwsException() {
        // GIVEN
        CorporateActionDto.DemergerDetailDto demergerDetail = new CorporateActionDto.DemergerDetailDto(
                "INVALID",
                "1:1",
                "RELIANCE",
                "Reliance Industries",
                List.of(new CorporateActionDto.DemergerStockDto("RELIANCE_RE", "Reliance Retail"))
        );

        CorporateActionDto dto = new CorporateActionDto();
        dto.setStockCode("RELIANCE");
        dto.setType(CorporateActionType.DEMERGER);
        dto.setRecordDate(LocalDate.of(2024, 1, 15));
        dto.setExDate(LocalDate.of(2024, 1, 20));
        dto.setDemergerDetail(demergerDetail);

        // WHEN / THEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> corporateActionService.addCorporateAction(dto));

        // The ratio is refused at entry by its form (W-313)
        assertEquals("A demerger's ratio is new shares to shares held, two whole numbers above nil such as 1:10, but it was INVALID",
                exception.getMessage());
    }

    // ========== VALIDATION: addCorporateAction DEMERGER mismatched ratios vs stocks count ==========

    @Test
    void addCorporateActionDemerger_whenMismatchedRatiosVsStocksCount_throwsException() {
        // GIVEN
        CorporateActionDto.DemergerDetailDto demergerDetail = new CorporateActionDto.DemergerDetailDto(
                "1:1:1",
                "1:1:1",
                "RELIANCE",
                "Reliance Industries",
                List.of(new CorporateActionDto.DemergerStockDto("RELIANCE_RE", "Reliance Retail"))
        );

        CorporateActionDto dto = new CorporateActionDto();
        dto.setStockCode("RELIANCE");
        dto.setType(CorporateActionType.DEMERGER);
        dto.setRecordDate(LocalDate.of(2024, 1, 15));
        dto.setExDate(LocalDate.of(2024, 1, 20));
        dto.setDemergerDetail(demergerDetail);

        // WHEN / THEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> corporateActionService.addCorporateAction(dto));

        // The ratio is refused at entry by its form (W-313)
        assertEquals("A demerger's ratio is new shares to shares held, two whole numbers above nil such as 1:10, but it was 1:1:1",
                exception.getMessage());
    }

    // ========== VALIDATION: addCorporateAction DEMERGER price ratio length mismatch ==========

    @Test
    void addCorporateActionDemerger_whenPriceRatioLengthMismatch_throwsException() {
        // GIVEN
        CorporateActionDto.DemergerDetailDto demergerDetail = new CorporateActionDto.DemergerDetailDto(
                "1:1",
                "1:1:1",
                "RELIANCE",
                "Reliance Industries",
                List.of(new CorporateActionDto.DemergerStockDto("RELIANCE_RE", "Reliance Retail"))
        );

        CorporateActionDto dto = new CorporateActionDto();
        dto.setStockCode("RELIANCE");
        dto.setType(CorporateActionType.DEMERGER);
        dto.setRecordDate(LocalDate.of(2024, 1, 15));
        dto.setExDate(LocalDate.of(2024, 1, 20));
        dto.setDemergerDetail(demergerDetail);

        // WHEN / THEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> corporateActionService.addCorporateAction(dto));

        assertEquals("Demerger ratios and price ratios must have the same length", exception.getMessage());
    }

    // ========== VALIDATION: addCorporateAction BONUS invalid ratio ==========

    @Test
    void addCorporateActionBonus_whenInvalidRatio_throwsException() {
        // GIVEN
        CorporateActionDto dto = new CorporateActionDto();
        dto.setStockCode("RELIANCE");
        dto.setType(CorporateActionType.BONUS);
        dto.setRecordDate(LocalDate.of(2024, 1, 15));
        dto.setExDate(LocalDate.of(2024, 1, 20));
        dto.setRatio("INVALID");

        // WHEN / THEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> corporateActionService.addCorporateAction(dto));

        assertEquals("A bonus ratio is new shares to shares held, two whole numbers above nil such as 1:1, but it was INVALID",
                exception.getMessage());
    }

    // ========== HAPPY: addCorporateAction BONUS success ==========

    @Test
    void addCorporateActionBonus_whenValidData_success() {
        // GIVEN
        CorporateActionDto dto = new CorporateActionDto();
        dto.setStockCode("RELIANCE");
        dto.setStockName("Reliance Industries");
        dto.setType(CorporateActionType.BONUS);
        dto.setRecordDate(LocalDate.of(2024, 1, 15));
        dto.setExDate(LocalDate.of(2024, 1, 20));
        dto.setRatio("1:1");
        dto.setPriority(1);

        // WHEN
        String result = corporateActionService.addCorporateAction(dto);

        // THEN
        assertEquals("Corporate action: BONUS added successfully for stock: RELIANCE", result);

        List<CorporateActionEntity> actions = corporateActionRepository.findAll();
        assertEquals(1, actions.size());
        assertEquals("RELIANCE", actions.get(0).getStockCode());
        assertEquals(CorporateActionType.BONUS, actions.get(0).getType());
    }

    // ========== D-389: "date" is no field of a corporate action ==========

    // D-389 accepted a body still carrying "date" for older clients; D-406 refuses it, as every unknown property
    // (W-202): api-collection is the only client (owner) and stopped sending it in W-166.
    @Test
    void addCorporateAction_whenTheRequestStillCarriesDate_answers400NamingIt() {
        // GIVEN — a body with the removed "date" field
        String token = generateToken("test@example.com", "SUPER_USER");
        String body = """
                {"stockCode": "RELIANCE", "stockName": "Reliance Industries", "type": "BONUS", "ratio": "1:1",
                 "recordDate": "2024-01-15", "exDate": "2024-01-20", "date": "2024-01-20"}
                """;

        // WHEN / THEN
        given()
                .header("Authorization", "Bearer " + token)
                .contentType("application/json")
                .body(body)
                .when()
                .post("/api/v1/admin/corporate-actions")
                .then()
                .statusCode(HttpStatus.BAD_REQUEST.value())
                .body("detail", containsString("'date'"));

        assertEquals(0, corporateActionRepository.count());
    }

    @Test
    void getCorporateActions_whenRead_answersNoDateField() {
        // GIVEN
        String token = generateToken("test@example.com", "SUPER_USER");
        CorporateActionDto dto = new CorporateActionDto();
        dto.setStockCode("RELIANCE");
        dto.setStockName("Reliance Industries");
        dto.setType(CorporateActionType.BONUS);
        dto.setRecordDate(LocalDate.of(2024, 1, 15));
        dto.setExDate(LocalDate.of(2024, 1, 20));
        dto.setRatio("1:1");
        corporateActionService.addCorporateAction(dto);
        String id = corporateActionRepository.findAll().get(0).getId();

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);

        // WHEN
        ResponseEntity<String> response = createNoErrorRestTemplate().exchange(
                URI.create(baseUrl() + "/api/v1/me/corporate-actions?ids=" + id), HttpMethod.GET, new HttpEntity<>(headers), String.class);

        // THEN — a page since W-358c3b: the rows are under content
        assertEquals(HttpStatus.OK.value(), response.getStatusCode().value());
        JsonNode action = JsonMapper.builder().build().readTree(response.getBody())
                .get("content").get(0);
        assertEquals("RELIANCE", action.get("stockCode").asString());
        assertFalse(action.has("date"));
    }

    // ========== HAPPY: addCorporateAction DEMERGER success ==========

    @Test
    void addCorporateActionDemerger_whenValidData_success() {
        // GIVEN
        CorporateActionDto.DemergerDetailDto demergerDetail = new CorporateActionDto.DemergerDetailDto(
                "1:1",
                "80:20",
                "RELIANCE",
                "Reliance Industries",
                List.of(new CorporateActionDto.DemergerStockDto("RELIANCE_RE", "Reliance Retail"))
        );

        CorporateActionDto dto = new CorporateActionDto();
        dto.setStockCode("RELIANCE");
        dto.setStockName("Reliance Industries");
        dto.setType(CorporateActionType.DEMERGER);
        dto.setRecordDate(LocalDate.of(2024, 1, 15));
        dto.setExDate(LocalDate.of(2024, 1, 20));
        dto.setDemergerDetail(demergerDetail);
        dto.setPriority(1);

        // WHEN
        String result = corporateActionService.addCorporateAction(dto);

        // THEN
        assertEquals("Corporate action: DEMERGER added successfully for stock: RELIANCE", result);

        List<CorporateActionEntity> actions = corporateActionRepository.findAll();
        assertEquals(1, actions.size());
        assertEquals(CorporateActionType.DEMERGER, actions.get(0).getType());
    }

    // ========== BLOCK: addCorporateAction duplicate CA for same stock+type ==========

    @Test
    void addCorporateAction_whenDuplicateCAForSameStockAndType_throwsException() {
        // GIVEN
        CorporateActionEntity existing = new CorporateActionEntity();
        existing.setStockCode("RELIANCE");
        existing.setType(CorporateActionType.BONUS);
        existing.setRecordDate(LocalDate.of(2024, 1, 15));
        existing.setExDate(LocalDate.of(2024, 1, 20));
        existing.setRatio("1:1");
        existing.setPriority(1);
        corporateActionRepository.save(existing);

        CorporateActionDto dto = new CorporateActionDto();
        dto.setStockCode("RELIANCE");
        dto.setType(CorporateActionType.BONUS);
        dto.setRecordDate(LocalDate.of(2024, 1, 15));
        dto.setExDate(LocalDate.of(2024, 1, 20));
        dto.setRatio("2:1");
        dto.setPriority(2);

        // WHEN / THEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> corporateActionService.addCorporateAction(dto));

        assertTrue(exception.getMessage().contains("Corporate actions is already present"));
    }

    // ========== BLOCK: addCorporateAction duplicate priority ==========

    @Test
    void addCorporateAction_whenDuplicatePriority_throwsException() {
        // GIVEN
        CorporateActionEntity existing = new CorporateActionEntity();
        existing.setStockCode("RELIANCE");
        existing.setType(CorporateActionType.BONUS);
        existing.setRecordDate(LocalDate.of(2024, 1, 15));
        existing.setExDate(LocalDate.of(2024, 1, 20));
        existing.setRatio("1:1");
        existing.setPriority(1);
        corporateActionRepository.save(existing);

        CorporateActionDto dto = new CorporateActionDto();
        dto.setStockCode("RELIANCE");
        dto.setType(CorporateActionType.DEMERGER);
        dto.setRecordDate(LocalDate.of(2024, 1, 15));
        dto.setExDate(LocalDate.of(2024, 1, 20));
        dto.setPriority(1);
        dto.setDemergerDetail(new CorporateActionDto.DemergerDetailDto(
                "1:1", "80:20", "RELIANCE", "Reliance",
                List.of(new CorporateActionDto.DemergerStockDto("REL_RE", "Reliance Retail"))
        ));

        // WHEN / THEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> corporateActionService.addCorporateAction(dto));

        assertTrue(exception.getMessage().contains("Update the priorities"));
    }

    // ========== HAPPY: getCorporateActionDetails found ==========

    @Test
    void getCorporateActionDetails_whenExists_returnsEntity() {
        // GIVEN
        CorporateActionEntity existing = new CorporateActionEntity();
        existing.setStockCode("RELIANCE");
        existing.setType(CorporateActionType.BONUS);
        existing.setRecordDate(LocalDate.of(2024, 1, 15));
        existing.setExDate(LocalDate.of(2024, 1, 20));
        existing.setRatio("1:1");
        existing.setPriority(1);
        CorporateActionEntity saved = corporateActionRepository.save(existing);

        // WHEN
        CorporateActionEntity result = corporateActionService.getCorporateActionDetails(saved.getId());

        // THEN
        assertNotNull(result);
        assertEquals("RELIANCE", result.getStockCode());
        assertEquals(CorporateActionType.BONUS, result.getType());
    }

    // ========== VALID: getCorporateActionDetails not found ==========

    @Test
    void getCorporateActionDetails_whenNotFound_throwsException() {
        // GIVEN
        String nonExistentId = "nonexistent123";

        // WHEN / THEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> corporateActionService.getCorporateActionDetails(nonExistentId));

        assertEquals("No corporate action found with id: " + nonExistentId, exception.getMessage());
    }

    // ========== HAPPY: updateCorporateActionPriority success ==========

    @Test
    void updateCorporateActionPriority_whenValidData_success() {
        // GIVEN
        CorporateActionEntity existing = new CorporateActionEntity();
        existing.setStockCode("RELIANCE");
        existing.setType(CorporateActionType.BONUS);
        existing.setRecordDate(LocalDate.of(2024, 1, 15));
        existing.setExDate(LocalDate.of(2024, 1, 20));
        existing.setRatio("1:1");
        existing.setPriority(1);
        CorporateActionEntity saved = corporateActionRepository.save(existing);

        // WHEN
        String result = corporateActionService.updateCorporateActionPriority(saved.getId(), 5);

        // THEN
        assertTrue(result.contains("Priority has been updated"));
        assertTrue(result.contains("from: 1 to: 5"));

        CorporateActionEntity updated = corporateActionService.getCorporateActionDetails(saved.getId());
        assertEquals(5, updated.getPriority());
    }

    // ========== VALID: updateCorporateActionPriority not found ==========

    @Test
    void updateCorporateActionPriority_whenNotFound_throwsException() {
        // GIVEN
        String nonExistentId = "nonexistent123";

        // WHEN / THEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> corporateActionService.updateCorporateActionPriority(nonExistentId, 5));

        assertEquals("No corporate actions found with id: " + nonExistentId, exception.getMessage());
    }

    // ========== VALID: updateCorporateActionPriority same priority ==========

    @Test
    void updateCorporateActionPriority_whenSamePriority_throwsException() {
        // GIVEN
        CorporateActionEntity existing = new CorporateActionEntity();
        existing.setStockCode("RELIANCE");
        existing.setType(CorporateActionType.BONUS);
        existing.setRecordDate(LocalDate.of(2024, 1, 15));
        existing.setExDate(LocalDate.of(2024, 1, 20));
        existing.setRatio("1:1");
        existing.setPriority(1);
        CorporateActionEntity saved = corporateActionRepository.save(existing);

        // WHEN / THEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> corporateActionService.updateCorporateActionPriority(saved.getId(), 1));

        assertEquals("Existing priority and new priority is same.", exception.getMessage());
    }

    // ========== HAPPY: getCorporateActions by id list ==========

    @Test
    void getCorporateActions_whenValidIds_returnsActions() {
        // GIVEN
        CorporateActionEntity existing1 = new CorporateActionEntity();
        existing1.setStockCode("RELIANCE");
        existing1.setType(CorporateActionType.BONUS);
        existing1.setRecordDate(LocalDate.of(2024, 1, 15));
        existing1.setExDate(LocalDate.of(2024, 1, 20));
        existing1.setRatio("1:1");
        existing1.setPriority(1);
        CorporateActionEntity saved1 = corporateActionRepository.save(existing1);

        CorporateActionEntity existing2 = new CorporateActionEntity();
        existing2.setStockCode("TCS");
        existing2.setType(CorporateActionType.BONUS);
        existing2.setRecordDate(LocalDate.of(2024, 2, 15));
        existing2.setExDate(LocalDate.of(2024, 2, 20));
        existing2.setRatio("2:1");
        existing2.setPriority(1);
        CorporateActionEntity saved2 = corporateActionRepository.save(existing2);

        // WHEN
        var result = corporateActionService.getCorporateActions(List.of(saved1.getId(), saved2.getId()), PageRequest.of(0, 50));

        // THEN
        assertEquals(2, result.getTotalElements());
    }

    // ========== HAPPY: getAllCorporateActions ==========

    @Test
    void getAllCorporateActions_whenExists_returnsAll() {
        // GIVEN
        CorporateActionEntity existing1 = new CorporateActionEntity();
        existing1.setStockCode("RELIANCE");
        existing1.setType(CorporateActionType.BONUS);
        existing1.setRecordDate(LocalDate.of(2024, 1, 15));
        existing1.setExDate(LocalDate.of(2024, 1, 20));
        existing1.setRatio("1:1");
        existing1.setPriority(1);
        corporateActionRepository.save(existing1);

        CorporateActionEntity existing2 = new CorporateActionEntity();
        existing2.setStockCode("TCS");
        existing2.setType(CorporateActionType.STOCK_SPLIT);
        existing2.setRecordDate(LocalDate.of(2024, 2, 15));
        existing2.setExDate(LocalDate.of(2024, 2, 20));
        existing2.setRatio("1:10");
        existing2.setPriority(1);
        corporateActionRepository.save(existing2);

        // WHEN
        List<CorporateActionEntity> result = corporateActionService.getAllCorporateActions(PageRequest.of(0, 50)).getContent();

        // THEN
        assertEquals(2, result.size());
    }

    // ========== AUTH: deleteCorporateActions non-SUPER_USER ==========

    @Test
    void deleteCorporateActions_whenNotSuperUser_forbidden() {
        // GIVEN
        String token = generateToken("test@example.com", "USER");
        String id = "some-id";

        // WHEN / THEN
        String url = baseUrl() + "/api/v1/admin/corporate-actions/" + id;
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        HttpEntity<Void> entity = new HttpEntity<>(headers);

        RestTemplate rt = createNoErrorRestTemplate();
        ResponseEntity<String> response = rt.exchange(URI.create(url), HttpMethod.DELETE, entity, String.class);
        assertEquals(HttpStatus.FORBIDDEN.value(), response.getStatusCode().value());
    }

    // ========== HAPPY: deleteCorporateActions success ==========

    @Test
    void deleteCorporateActions_whenSuperUser_success() {
        // GIVEN
        CorporateActionEntity existing = new CorporateActionEntity();
        existing.setStockCode("RELIANCE");
        existing.setType(CorporateActionType.BONUS);
        existing.setRecordDate(LocalDate.of(2024, 1, 15));
        existing.setExDate(LocalDate.of(2024, 1, 20));
        existing.setRatio("1:1");
        existing.setPriority(1);
        CorporateActionEntity saved = corporateActionRepository.save(existing);

        String token = generateToken("test@example.com", "SUPER_USER");

        // WHEN / THEN
        String url = baseUrl() + "/api/v1/admin/corporate-actions/" + saved.getId();
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        HttpEntity<Void> entity = new HttpEntity<>(headers);

        RestTemplate rt = createNoErrorRestTemplate();
        ResponseEntity<String> response = rt.exchange(URI.create(url), HttpMethod.DELETE, entity, String.class);
        assertEquals(HttpStatus.OK.value(), response.getStatusCode().value());

        List<CorporateActionEntity> actions = corporateActionRepository.findAll();
        assertEquals(0, actions.size());
    }

    // ========== HAPPY: performCorporateAction STOCK_SPLIT ==========

    @Test
    void performCorporateAction_stockSplit_refusesAndChangesNoLot() {
        // GIVEN
        saveUpstoxRelianceBuy();

        CorporateActionDto dto = new CorporateActionDto();
        dto.setStockCode("RELIANCE");
        dto.setStockName("Reliance Industries");
        dto.setType(CorporateActionType.STOCK_SPLIT);
        dto.setRecordDate(LocalDate.of(2024, 1, 15));
        dto.setExDate(LocalDate.of(2024, 1, 20));
        dto.setRatio("1:10");

        // WHEN / THEN — a split applies per user and broker (W-213, D-438): this path changed every user's lots
        IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class,
                () -> corporateActionService.performCorporateAction(corporateActionRepository.save(dto.getAsEntity()).getId()));
        assertTrue(refusal.getMessage().contains("/api/v1/me/corporate-actions/perform"));
        assertThat(portfolioRepository.findAll().getFirst().getQuantity()).isEqualTo(100.0);
    }

    // ========== HAPPY: performCorporateAction NAME_OR_SYMBOL_CHANGE ==========

    @Test
    void performCorporateAction_nameChange_whenValidData_success() {
        // GIVEN
        saveUpstoxRelianceBuy();

        CorporateActionDto dto = new CorporateActionDto();
        dto.setStockCode("RELIANCE");
        dto.setStockName("Reliance Industries");
        dto.setType(CorporateActionType.NAME_OR_SYMBOL_CHANGE);
        dto.setToStockCode("RIL");
        dto.setToStockName("Reliance Industries Ltd");
        dto.setRecordDate(LocalDate.of(2024, 1, 15));
        dto.setExDate(LocalDate.of(2024, 1, 20));

        // WHEN
        String result = corporateActionService.performCorporateAction(corporateActionRepository.save(dto.getAsEntity()).getId());

        // THEN
        assertEquals("Corporate action: NAME_OR_SYMBOL_CHANGE noted successfully for stock: RELIANCE", result);
    }

    // ========== BLOCK: performCorporateAction invalid type ==========

    @Test
    void performCorporateAction_whenInvalidType_throwsException() {
        // GIVEN
        CorporateActionDto dto = new CorporateActionDto();
        dto.setStockCode("RELIANCE");
        dto.setType(CorporateActionType.RIGHTS_ISSUANCE);
        dto.setRecordDate(LocalDate.of(2024, 1, 15));
        dto.setExDate(LocalDate.of(2024, 1, 20));
        dto.setRatio("1:1");

        // WHEN / THEN — a rights issue is recorded, not applied (W-316)
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> corporateActionService.performCorporateAction(corporateActionRepository.save(dto.getAsEntity()).getId()));

        assertEquals("A RIGHTS_ISSUANCE is recorded, not performed", exception.getMessage());
    }

    // ========== HAPPY: performPendingCorporateActions single broker ==========

    @Test
    void performPendingCorporateActions_singleBroker_success() {
        // GIVEN
        CorporateActionEntity ca = new CorporateActionEntity();
        ca.setStockCode("RELIANCE");
        ca.setStockName("Reliance Industries");
        ca.setType(CorporateActionType.BONUS);
        ca.setAssetType(AssetType.EQUITY);
        ca.setRecordDate(LocalDate.of(2024, 1, 15));
        ca.setExDate(LocalDate.of(2024, 1, 20));
        ca.setAllotmentDate(LocalDate.of(2024, 1, 17));
        ca.setRatio("1:1");
        ca.setPriority(1);
        corporateActionRepository.save(ca);

        AssetEntity asset = new AssetEntity();
        asset.setEmail("test@example.com");
        asset.setAccountHolderId(ownHolderId("test@example.com"));
        asset.setStockCode("RELIANCE");
        asset.setStockName("Reliance Industries");
        asset.setBrokerName(BrokerName.UPSTOX);
        asset.setAssetType(AssetType.EQUITY);
        asset.setQuantity(100.0);
        asset.setPrice(2500.0);
        asset.setTransactionDate(LocalDate.of(2024, 1, 10));
        asset.setTransactionType(TransactionType.BUY);
        saveAsset(asset);

        TransactionEntity transaction = new TransactionEntity();
        transaction.setEmail("test@example.com");
        transaction.setAccountHolderId(ownHolderId("test@example.com"));
        transaction.setStockCode("RELIANCE");
        transaction.setStockName("Reliance Industries");
        transaction.setBrokerName(BrokerName.UPSTOX);
        transaction.setAssetType(AssetType.EQUITY);
        transaction.setQuantity(100.0);
        transaction.setPrice(2500.0);
        transaction.setTransactionType(TransactionType.BUY);
        transaction.setTransactionDate(LocalDate.of(2024, 1, 10));
        saveTransaction(transaction);

        CorporateActionPerformDto performDto = new CorporateActionPerformDto("JANUARY", 2024, BrokerName.UPSTOX);

        // WHEN
        corporateActionService.performPendingCorporateActions("test@example.com", performDto, false);

        // THEN
        List<AppliedCorporateActionEntity> performed = appliedCorporateActionRepository.findAll();
        assertEquals(1, performed.size());
    }

    // ========== W-088k4a: a bonus lot dated from its allotment ==========

    private void saveHolding() {
        AssetEntity asset = new AssetEntity();
        asset.setEmail("test@example.com");
        asset.setAccountHolderId(ownHolderId("test@example.com"));
        asset.setStockCode("RELIANCE");
        asset.setStockName("Reliance Industries");
        asset.setBrokerName(BrokerName.UPSTOX);
        asset.setAssetType(AssetType.EQUITY);
        asset.setQuantity(100.0);
        asset.setPrice(2500.0);
        asset.setTransactionDate(LocalDate.of(2024, 1, 10));
        asset.setTransactionType(TransactionType.BUY);
        saveAsset(asset);

        TransactionEntity transaction = new TransactionEntity();
        transaction.setEmail("test@example.com");
        transaction.setAccountHolderId(ownHolderId("test@example.com"));
        transaction.setStockCode("RELIANCE");
        transaction.setStockName("Reliance Industries");
        transaction.setBrokerName(BrokerName.UPSTOX);
        transaction.setAssetType(AssetType.EQUITY);
        transaction.setQuantity(100.0);
        transaction.setPrice(2500.0);
        transaction.setTransactionType(TransactionType.BUY);
        transaction.setTransactionDate(LocalDate.of(2024, 1, 10));
        saveTransaction(transaction);
    }

    private CorporateActionEntity bonus(LocalDate allotmentDate) {
        CorporateActionEntity ca = new CorporateActionEntity();
        ca.setStockCode("RELIANCE");
        ca.setStockName("Reliance Industries");
        ca.setType(CorporateActionType.BONUS);
        ca.setAssetType(AssetType.EQUITY);
        ca.setRecordDate(LocalDate.of(2024, 1, 15));
        ca.setExDate(LocalDate.of(2024, 1, 20));
        ca.setAllotmentDate(allotmentDate);
        ca.setRatio("1:1");
        ca.setPriority(1);
        return ca;
    }

    @Test
    void performPendingCorporateActions_whenABonusHasItsAllotmentDate_datesTheLotAndItsTransactionByIt() {
        // GIVEN -- W-088k4a case 1: allotted 17-1-2024, ex-date 20-1-2024 (test values)
        corporateActionRepository.save(bonus(LocalDate.of(2024, 1, 17)));
        saveHolding();
        CorporateActionPerformDto performDto = new CorporateActionPerformDto("JANUARY", 2024, BrokerName.UPSTOX);

        // WHEN
        corporateActionService.performPendingCorporateActions("test@example.com", performDto, false);

        // THEN -- the holding period runs from the allotment (Explanation 1(i)(f); D-307)
        List<AssetEntity> bonusLots = portfolioRepository.findAll().stream()
                .filter(asset -> asset.getCorporateActionType() == CorporateActionType.BONUS).toList();
        assertEquals(1, bonusLots.size());
        assertEquals(LocalDate.of(2024, 1, 17), bonusLots.getFirst().getTransactionDate());
        List<TransactionEntity> bonusTransactions = transactionRepository.findAll().stream()
                .filter(txn -> txn.getCorporateActionType() == CorporateActionType.BONUS).toList();
        assertEquals(1, bonusTransactions.size());
        assertEquals(LocalDate.of(2024, 1, 17), bonusTransactions.getFirst().getTransactionDate());
    }

    @Test
    void performPendingCorporateActions_whenABonusCopiesAV1Buy_recordsNoFlowOnTheBonus() {
        // GIVEN -- the holding's buy came through V1; the bonus transaction is a copy of it (W-283a1 C1a, D-580)
        corporateActionRepository.save(bonus(LocalDate.of(2024, 1, 17)));
        saveHolding();
        TransactionEntity buy = transactionRepository.findAll().getFirst();
        buy.setTradeFlow(TradeFlow.V1);
        saveTransaction(buy);
        CorporateActionPerformDto performDto = new CorporateActionPerformDto("JANUARY", 2024, BrokerName.UPSTOX);

        // WHEN
        corporateActionService.performPendingCorporateActions("test@example.com", performDto, false);

        // THEN -- no flow received the bonus; the buy keeps its own
        Map<Boolean, List<TransactionEntity>> byBonus = transactionRepository.findAll().stream()
                .collect(Collectors.partitioningBy(txn -> txn.getCorporateActionType() == CorporateActionType.BONUS));
        assertEquals(1, byBonus.get(true).size());
        assertNull(byBonus.get(true).getFirst().getTradeFlow());
        assertEquals(TradeFlow.V1, byBonus.get(false).getFirst().getTradeFlow());
    }

    @Test
    void performPendingCorporateActions_whenABonusHasNoAllotmentDate_isRefusedWritingNothing() {
        // GIVEN -- W-088k4a case 2
        corporateActionRepository.save(bonus(null));
        saveHolding();
        CorporateActionPerformDto performDto = new CorporateActionPerformDto("JANUARY", 2024, BrokerName.UPSTOX);

        // WHEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> corporateActionService.performPendingCorporateActions("test@example.com", performDto, false));

        // THEN
        assertTrue(exception.getMessage().contains("The bonus on RELIANCE (record date 2024-01-15) has no allotment date"));
        assertTrue(portfolioRepository.findAll().stream()
                .noneMatch(asset -> asset.getCorporateActionType() == CorporateActionType.BONUS));
        assertTrue(appliedCorporateActionRepository.findAll().isEmpty());
    }

    @Test
    void addCorporateActionBonus_whenTheAllotmentDateIsGiven_savesIt() {
        // GIVEN -- W-088k4a case 3
        CorporateActionDto dto = new CorporateActionDto();
        dto.setStockCode("RELIANCE");
        dto.setStockName("Reliance Industries");
        dto.setType(CorporateActionType.BONUS);
        dto.setRecordDate(LocalDate.of(2024, 1, 15));
        dto.setExDate(LocalDate.of(2024, 1, 20));
        dto.setAllotmentDate(LocalDate.of(2024, 1, 17));
        dto.setRatio("1:1");
        dto.setPriority(1);

        // WHEN
        corporateActionService.addCorporateAction(dto);

        // THEN
        assertEquals(LocalDate.of(2024, 1, 17), corporateActionRepository.findAll().getFirst().getAllotmentDate());
    }

    @Test
    void addCorporateActionBonus_whenTheAllotmentDateIsNotYetKnown_savesItWithout() {
        // GIVEN -- W-088k4a case 4: entered when announced, before allotment; only performing needs the date
        CorporateActionDto dto = new CorporateActionDto();
        dto.setStockCode("RELIANCE");
        dto.setStockName("Reliance Industries");
        dto.setType(CorporateActionType.BONUS);
        dto.setRecordDate(LocalDate.of(2024, 1, 15));
        dto.setExDate(LocalDate.of(2024, 1, 20));
        dto.setRatio("1:1");
        dto.setPriority(1);

        // WHEN
        corporateActionService.addCorporateAction(dto);

        // THEN
        assertNull(corporateActionRepository.findAll().getFirst().getAllotmentDate());
    }

    // ========== HAPPY: performPendingCorporateActions all brokers ==========

    @Test
    void performPendingCorporateActions_whenAllBrokersAndNoHoldings_recordsPerformedMarkerPerBroker() {
        // GIVEN — a bonus due in the quarter, but no holding for any broker
        CorporateActionEntity ca = new CorporateActionEntity();
        ca.setStockCode("RELIANCE");
        ca.setStockName("Reliance Industries");
        ca.setType(CorporateActionType.BONUS);
        ca.setAssetType(AssetType.EQUITY);
        ca.setRecordDate(LocalDate.of(2024, 1, 15));
        ca.setExDate(LocalDate.of(2024, 1, 20));
        ca.setAllotmentDate(LocalDate.of(2024, 1, 17));
        ca.setRatio("1:1");
        ca.setPriority(1);
        corporateActionRepository.save(ca);

        CorporateActionPerformDto performDto = new CorporateActionPerformDto("JANUARY", 2024, null);

        // WHEN
        corporateActionService.performPendingCorporateActions("test@example.com", performDto, true);

        // THEN — one marker row per broker, none tied to an account holder, so the action is not run again
        List<AppliedCorporateActionEntity> performed = appliedCorporateActionRepository.findAll();
        assertThat(performed).hasSize(BrokerName.values().length);
        assertThat(performed).allSatisfy(row -> {
            assertThat(row.getCorporateActionId()).isEqualTo(ca.getId());
            assertThat(row.getAccountHolderId()).isNull();
        });
        assertThat(performed.stream().map(AppliedCorporateActionEntity::getBrokerName).distinct().toList())
                .containsExactlyInAnyOrder(BrokerName.values());
    }

    // ========== VALID: performPendingCorporateActions invalid month ==========

    @Test
    void performPendingCorporateActions_whenInvalidMonth_throwsException() {
        // GIVEN
        CorporateActionPerformDto performDto = new CorporateActionPerformDto("INVALID", 2024, BrokerName.UPSTOX);

        // WHEN / THEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> corporateActionService.performPendingCorporateActions("test@example.com", performDto, false));

        assertTrue(exception.getMessage().contains("INVALID"));
    }

    // ========== TRANSACTION: performPendingCorporateActions records a due bonus once ==========

    @Test
    void performPendingCorporateActions_whenABonusIsDue_recordsItPerformedOnce() {
        // GIVEN
        CorporateActionEntity ca = new CorporateActionEntity();
        ca.setStockCode("RELIANCE");
        ca.setStockName("Reliance Industries");
        ca.setType(CorporateActionType.BONUS);
        ca.setAssetType(AssetType.EQUITY);
        ca.setRecordDate(LocalDate.of(2024, 1, 15));
        ca.setExDate(LocalDate.of(2024, 1, 20));
        ca.setAllotmentDate(LocalDate.of(2024, 1, 17));
        ca.setRatio("1:1");
        ca.setPriority(1);
        corporateActionRepository.save(ca);

        AssetEntity asset = new AssetEntity();
        asset.setEmail("test@example.com");
        asset.setAccountHolderId(ownHolderId("test@example.com"));
        asset.setStockCode("RELIANCE");
        asset.setStockName("Reliance Industries");
        asset.setBrokerName(BrokerName.UPSTOX);
        asset.setAssetType(AssetType.EQUITY);
        asset.setQuantity(100.0);
        asset.setPrice(2500.0);
        asset.setTransactionDate(LocalDate.of(2024, 1, 10));
        asset.setTransactionType(TransactionType.BUY);
        saveAsset(asset);

        TransactionEntity transaction = new TransactionEntity();
        transaction.setEmail("test@example.com");
        transaction.setAccountHolderId(ownHolderId("test@example.com"));
        transaction.setStockCode("RELIANCE");
        transaction.setStockName("Reliance Industries");
        transaction.setBrokerName(BrokerName.UPSTOX);
        transaction.setAssetType(AssetType.EQUITY);
        transaction.setQuantity(100.0);
        transaction.setPrice(2500.0);
        transaction.setTransactionType(TransactionType.BUY);
        transaction.setTransactionDate(LocalDate.of(2024, 1, 10));
        saveTransaction(transaction);

        CorporateActionPerformDto performDto = new CorporateActionPerformDto("JANUARY", 2024, BrokerName.UPSTOX);

        // WHEN - calling performPendingCorporateActions which is @Transactional
        corporateActionService.performPendingCorporateActions("test@example.com", performDto, false);

        // THEN - verify CA was performed (no rollback scenario in test container)
        List<AppliedCorporateActionEntity> performed = appliedCorporateActionRepository.findAll();
        assertEquals(1, performed.size());
    }

    /** 100 RELIANCE at ₹2,500 bought through Upstox on 10-1-2024: the lot and its buy. */
    private void saveUpstoxRelianceBuy() {
        AssetEntity asset = new AssetEntity();
        asset.setEmail("test@example.com");
        asset.setAccountHolderId(ownHolderId("test@example.com"));
        asset.setStockCode("RELIANCE");
        asset.setStockName("Reliance Industries");
        asset.setBrokerName(BrokerName.UPSTOX);
        asset.setAssetType(AssetType.EQUITY);
        asset.setQuantity(100.0);
        asset.setPrice(2500.0);
        asset.setTransactionDate(LocalDate.of(2024, 1, 10));
        saveAsset(asset);

        TransactionEntity transaction = new TransactionEntity();
        transaction.setEmail("test@example.com");
        transaction.setAccountHolderId(ownHolderId("test@example.com"));
        transaction.setStockCode("RELIANCE");
        transaction.setStockName("Reliance Industries");
        transaction.setBrokerName(BrokerName.UPSTOX);
        transaction.setAssetType(AssetType.EQUITY);
        transaction.setQuantity(100.0);
        transaction.setPrice(2500.0);
        transaction.setTransactionType(TransactionType.BUY);
        transaction.setTransactionDate(LocalDate.of(2024, 1, 10));
        saveTransaction(transaction);
    }

    // ========== W-540i1: a merger and a segregated portfolio convert a holding ==========

    @Test
    void performPendingCorporateActions_whenAMergerConvertsTheHolding_opensTheTargetLots() {
        // GIVEN -- a V2 buy of 100 RELIANCE at ₹2,500 merging 1:1 into RIL on 20-1-2024 (W-540i1)
        CorporateActionEntity merger = conversionAction(CorporateActionType.MERGER, "RELIANCE");
        corporateActionRepository.save(merger);
        corporateActionLegRepository.save(instrumentLeg(merger.getId(), "RIL", "1:1", "100"));
        TransactionEntity buy = saveV2RelianceBuy();

        CorporateActionPerformDto performDto = new CorporateActionPerformDto("JANUARY", 2024, BrokerName.UPSTOX);

        // WHEN
        corporateActionService.performPendingCorporateActions("test@example.com", performDto, false);

        // THEN -- the whole stored lot list is the target alone: the source lot is gone, not left open beside it
        List<AssetEntity> stored = portfolioRepository.findByEmail("test@example.com");
        assertEquals(1, stored.size());
        AssetEntity target = stored.getFirst();
        assertEquals("RIL", target.getStockCode());
        assertThat(target.getQuantity()).isCloseTo(100.0, within(1e-6));
        assertMoney(2500.0, target.getPrice());
        assertEquals(LocalDate.of(2024, 1, 10), target.getTransactionDate());
        List<TransactionEntity> credits = transactionRepository.findAll().stream()
                .filter(txn -> txn.getCorporateActionType() == CorporateActionType.MERGER).toList();
        assertEquals(1, credits.size());
        assertEquals(buy.getId(), credits.getFirst().getSourceLotId());

        // And a second run of the same quarter changes nothing
        corporateActionService.performPendingCorporateActions("test@example.com", performDto, false);
        List<AssetEntity> afterSecond = portfolioRepository.findByEmail("test@example.com");
        assertEquals(1, afterSecond.size());
        assertEquals(target.getId(), afterSecond.getFirst().getId());
        assertThat(afterSecond.getFirst().getQuantity()).isCloseTo(100.0, within(1e-6));
        assertMoney(2500.0, afterSecond.getFirst().getPrice());
    }

    @Test
    void performPendingCorporateActions_whenASegregatedPortfolioSplitsAFundHolding_splitsByCostShare() {
        // GIVEN -- 100 units at ₹10 split 90:10 between the main scheme and the side pocket (W-540i1)
        CorporateActionEntity segregated = conversionAction(CorporateActionType.SEGREGATED_PORTFOLIO, "RELIANCE");
        segregated.setAssetType(AssetType.MUTUAL_FUND);
        corporateActionRepository.save(segregated);
        corporateActionLegRepository.save(instrumentLeg(segregated.getId(), "MAINSCHEME", "1:1", "90"));
        CorporateActionLegEntity sidePocket = instrumentLeg(segregated.getId(), "SIDEPOCKET", "1:1", "10");
        sidePocket.setLegIndex(1);
        corporateActionLegRepository.save(sidePocket);
        saveV2FundBuy();

        CorporateActionPerformDto performDto = new CorporateActionPerformDto("JANUARY", 2024, BrokerName.UPSTOX);

        // WHEN
        corporateActionService.performPendingCorporateActions("test@example.com", performDto, false);

        // THEN -- the whole stored lot list is two target lots of 100 units each, priced 9 and 1 (900 + 100 = 1,000 by hand)
        List<AssetEntity> stored = portfolioRepository.findByEmail("test@example.com");
        assertEquals(2, stored.size());
        Map<String, AssetEntity> converted = stored.stream().collect(Collectors.toMap(AssetEntity::getStockCode, asset -> asset));
        assertEquals(Set.of("MAINSCHEME", "SIDEPOCKET"), converted.keySet());
        assertThat(converted.get("MAINSCHEME").getQuantity()).isCloseTo(100.0, within(1e-6));
        assertThat(converted.get("SIDEPOCKET").getQuantity()).isCloseTo(100.0, within(1e-6));
        assertEquals(LocalDate.of(2024, 1, 10), converted.get("MAINSCHEME").getTransactionDate());
        assertMoney(9.0, converted.get("MAINSCHEME").getPrice());
        assertMoney(1.0, converted.get("SIDEPOCKET").getPrice());
        assertMoney(1000.0, converted.get("MAINSCHEME").getQuantity() * converted.get("MAINSCHEME").getPrice()
                + converted.get("SIDEPOCKET").getQuantity() * converted.get("SIDEPOCKET").getPrice());
    }

    @Test
    void performPendingCorporateActions_whenRightsEntitlementLapses_leavesNoEntitlementLot() {
        // GIVEN -- 100 RELIANCE shares earn 20 entitlements on 20 Jan, which lapse on 25 Jan
        CorporateActionEntity rights = conversionAction(CorporateActionType.RIGHTS_ENTITLEMENT, "RELIANCE");
        corporateActionRepository.save(rights);
        corporateActionLegRepository.save(instrumentLeg(rights.getId(), "RELIANCE_RE", "1:5", "0"));
        CorporateActionEntity lapse = conversionAction(CorporateActionType.RIGHTS_ENTITLEMENT_LAPSE, "RELIANCE_RE");
        lapse.setRecordDate(LocalDate.of(2024, 1, 20));
        lapse.setExDate(LocalDate.of(2024, 1, 25));
        corporateActionRepository.save(lapse);
        saveV2RelianceBuy();
        CorporateActionPerformDto performDto = new CorporateActionPerformDto("JANUARY", 2024, BrokerName.UPSTOX);

        // WHEN
        corporateActionService.performPendingCorporateActions("test@example.com", performDto, false);

        // THEN -- the whole stored lot list is the original RELIANCE lot alone; no RELIANCE_RE entitlement remains
        List<AssetEntity> stored = portfolioRepository.findByEmail("test@example.com");
        assertEquals(1, stored.size());
        assertEquals("RELIANCE", stored.getFirst().getStockCode());
        assertThat(stored.getFirst().getQuantity()).isCloseTo(100.0, within(1e-6));
    }

    @Test
    void performPendingCorporateActions_whenASoldLotMergesTheNextSaleCarriesTheRestOfTheBuyChargesAndSummaryAnswers() {
        // GIVEN -- buy 100 RELIANCE priced by the seeded card, sell 50, merge 1:1 into RIL, sell 50
        chargeSeederService.seed("test");
        String email = "charges-merge@example.com";
        UserMail user = UserMail.from(email);
        portfolioService.addTransactionV2(user, v2Trade(TransactionType.BUY, "RELIANCE", 100.0, 1000.0, LocalDate.of(2025, 5, 1)));
        portfolioService.addTransactionV2(user, v2Trade(TransactionType.SELL, "RELIANCE", 50.0, 1100.0, LocalDate.of(2025, 5, 5)));
        AssetEntity beforeMerge = portfolioRepository.findByEmail(email).getFirst();
        double originalCharges = beforeMerge.getBrokerCharges();
        assertTrue(originalCharges > 0, "the seeded card should price the buy");
        double firstTaken = tradeOutcomeRepository.findByEmail(email).getFirst().getBuyBrokerCharges();
        CorporateActionEntity merger = conversionAction(CorporateActionType.MERGER, "RELIANCE");
        merger.setRecordDate(LocalDate.of(2025, 5, 8));
        merger.setExDate(LocalDate.of(2025, 5, 10));
        corporateActionRepository.save(merger);
        corporateActionLegRepository.save(instrumentLeg(merger.getId(), "RIL", "1:1", "100"));

        // WHEN -- the merger applies, then the target is sold
        corporateActionService.performPendingCorporateActions(email,
                new CorporateActionPerformDto("APRIL", 2025, BrokerName.ZERODHA), false);
        List<AssetEntity> afterMerge = portfolioRepository.findByEmail(email);
        assertEquals(1, afterMerge.size());
        AssetEntity target = afterMerge.getFirst();
        assertEquals("RIL", target.getStockCode());
        assertMoney(originalCharges - firstTaken, target.getBrokerCharges());
        assertThat(target.getBuyChargeBreakup()).isNotEmpty();
        portfolioService.addTransactionV2(user, v2Trade(TransactionType.SELL, "RIL", 50.0, 1200.0, LocalDate.of(2025, 5, 15)));

        // THEN -- ₹ firstTaken then the rest; the two take the whole original charge and the year's summary answers
        List<TradeOutcomeEntity> outcomes = tradeOutcomeRepository.findByEmail(email);
        assertEquals(2, outcomes.size());
        assertMoney(originalCharges, outcomes.stream().mapToDouble(TradeOutcomeEntity::getBuyBrokerCharges).sum());
        assertThat(outcomes).allSatisfy(row -> assertThat(row.getBuyChargeBreakup()).isNotEmpty());
        CapitalGainsSummary summary = capitalGainsSummaryService.summaryFor(email, "2025-2026", ownTrades(email));
        assertThat(summary.buckets()).isNotEmpty();
    }

    @Test
    void performPendingCorporateActions_whenALegTargetIsinDiffersFromTheRegistry_refusesThatActionAndRunsTheRest() {
        // GIVEN -- a merger whose target leg names INE000000001 while the registry holds another ISIN for RIL, and a bonus later
        CorporateActionEntity merger = conversionAction(CorporateActionType.MERGER, "RELIANCE");
        corporateActionRepository.save(merger);
        CorporateActionLegEntity leg = instrumentLeg(merger.getId(), "RIL", "1:1", "100");
        leg.setTargetIsin("INE000000001");
        corporateActionLegRepository.save(leg);
        CorporateActionEntity bonus = bonus(LocalDate.of(2024, 2, 17));
        bonus.setRatio("1:10");
        corporateActionRepository.save(bonus);
        saveV2RelianceBuy();
        CorporateActionPerformDto performDto = new CorporateActionPerformDto("JANUARY", 2024, BrokerName.UPSTOX);

        // WHEN
        CorporateActionPerformResult result = corporateActionService.performPendingCorporateActions("test@example.com",
                performDto, false);

        // THEN -- the merger is skipped naming both ISINs, the bonus still runs, and no RIL lot was opened
        CorporateActionPerformResult.PerformedAction mergerOutcome = result.actions().stream()
                .filter(action -> CorporateActionType.MERGER == action.type()).findFirst().orElseThrow();
        assertEquals(CorporateActionPerformOutcome.SKIPPED, mergerOutcome.outcome());
        assertThat(mergerOutcome.reason()).contains("INE000000001").contains(isinFor("RIL"));
        CorporateActionPerformResult.PerformedAction bonusOutcome = result.actions().stream()
                .filter(action -> CorporateActionType.BONUS == action.type()).findFirst().orElseThrow();
        assertEquals(CorporateActionPerformOutcome.PERFORMED, bonusOutcome.outcome());
        List<AssetEntity> stored = portfolioRepository.findByEmail("test@example.com");
        assertEquals(2, stored.size());
        assertTrue(stored.stream().noneMatch(lot -> "RIL".equals(lot.getStockCode())));
    }

    @Test
    void performPendingCorporateActions_whenRightsCreditPerformedTwice_createsOneNilCostEntitlement() {
        // Given: 100 parent shares earn 20 entitlements.
        CorporateActionEntity rights = conversionAction(CorporateActionType.RIGHTS_ENTITLEMENT, "RELIANCE");
        corporateActionRepository.save(rights);
        corporateActionLegRepository.save(instrumentLeg(rights.getId(), "RELIANCE_RE", "1:5", "0"));
        saveV2RelianceBuy();
        CorporateActionPerformDto perform = new CorporateActionPerformDto("JANUARY", 2024, BrokerName.UPSTOX);

        // When
        corporateActionService.performPendingCorporateActions("test@example.com", perform, false);
        corporateActionService.performPendingCorporateActions("test@example.com", perform, false);

        // Then
        List<AssetEntity> credits = portfolioRepository.findAll().stream()
                .filter(asset -> asset.getCorporateActionType() == CorporateActionType.RIGHTS_ENTITLEMENT).toList();
        assertEquals(1, credits.size());
        assertThat(credits.getFirst().getQuantity()).isCloseTo(20.0, within(1e-6));
        assertMoney(0, credits.getFirst().getPrice());
    }

    @Test
    void performPendingCorporateAction_whenLapseIsInFuture_skipsIt() {
        // Given
        CorporateActionEntity lapse = conversionAction(CorporateActionType.RIGHTS_ENTITLEMENT_LAPSE, "RELIANCE_RE");
        lapse.setExDate(LocalDate.of(2999, 1, 1));

        // When
        var result = corporateActionService.performPendingCorporateAction("test@example.com", lapse, BrokerName.UPSTOX);

        // Then
        assertEquals(CorporateActionPerformOutcome.SKIPPED, result.outcome());
    }

    private CorporateActionEntity conversionAction(CorporateActionType type, String stockCode) {
        CorporateActionEntity ca = new CorporateActionEntity();
        ca.setStockCode(stockCode);
        ca.setStockName(stockCode + " Ltd");
        ca.setType(type);
        ca.setAssetType(AssetType.EQUITY);
        ca.setRecordDate(LocalDate.of(2024, 1, 15));
        ca.setExDate(LocalDate.of(2024, 1, 20));
        ca.setPriority(1);
        return ca;
    }

    private CorporateActionLegEntity instrumentLeg(String actionId, String targetCode, String ratio, String costSharePercent) {
        CorporateActionLegEntity leg = new CorporateActionLegEntity();
        leg.setCorporateActionId(actionId);
        leg.setLegIndex(0);
        leg.setKind(CorporateActionLegKind.TO_INSTRUMENT);
        leg.setTargetStockCode(targetCode);
        leg.setTargetStockName(targetCode + " Ltd");
        leg.setRatio(ratio);
        leg.setCostSharePercent(new BigDecimal(costSharePercent));
        return leg;
    }

    private static AssetRequest v2Trade(TransactionType type, String code, double quantity, double price, LocalDate date) {
        AssetRequest request = new AssetRequest();
        request.setTransactionType(type);
        request.setStockCode(code);
        request.setStockName(code);
        request.setExchangeName("NSE");
        request.setBrokerName(BrokerName.ZERODHA);
        request.setAssetType(AssetType.EQUITY);
        request.setSegment(TradeSegment.DELIVERY);
        request.setQuantity(quantity);
        request.setPrice(price);
        request.setTransactionDate(date);
        return request;
    }

    private TransactionEntity saveV2RelianceBuy() {
        AssetEntity asset = new AssetEntity();
        asset.setEmail("test@example.com");
        asset.setAccountHolderId(ownHolderId("test@example.com"));
        asset.setStockCode("RELIANCE");
        asset.setStockName("Reliance Industries");
        asset.setBrokerName(BrokerName.UPSTOX);
        asset.setAssetType(AssetType.EQUITY);
        asset.setQuantity(100.0);
        asset.setPrice(2500.0);
        asset.setTransactionDate(LocalDate.of(2024, 1, 10));
        asset.setTransactionType(TransactionType.BUY);

        TransactionEntity transaction = new TransactionEntity();
        transaction.setEmail("test@example.com");
        transaction.setAccountHolderId(ownHolderId("test@example.com"));
        transaction.setStockCode("RELIANCE");
        transaction.setStockName("Reliance Industries");
        transaction.setBrokerName(BrokerName.UPSTOX);
        transaction.setAssetType(AssetType.EQUITY);
        transaction.setQuantity(100.0);
        transaction.setPrice(2500.0);
        transaction.setTransactionType(TransactionType.BUY);
        transaction.setTransactionDate(LocalDate.of(2024, 1, 10));
        transaction.setTradeFlow(TradeFlow.V2);
        TransactionEntity saved = saveTransaction(transaction);
        asset.getBuyTransactionIds().add(saved.getId());
        saveAsset(asset);
        return saved;
    }

    private void saveV2FundBuy() {
        AssetEntity asset = new AssetEntity();
        asset.setEmail("test@example.com");
        asset.setAccountHolderId(ownHolderId("test@example.com"));
        asset.setStockCode("RELIANCE");
        asset.setStockName("Reliance Fund");
        asset.setBrokerName(BrokerName.UPSTOX);
        asset.setAssetType(AssetType.MUTUAL_FUND);
        asset.setQuantity(100.0);
        asset.setPrice(10.0);
        asset.setTransactionDate(LocalDate.of(2024, 1, 10));
        asset.setTransactionType(TransactionType.BUY);
        TransactionEntity transaction = new TransactionEntity();
        transaction.setEmail("test@example.com");
        transaction.setAccountHolderId(ownHolderId("test@example.com"));
        transaction.setStockCode("RELIANCE");
        transaction.setStockName("Reliance Fund");
        transaction.setBrokerName(BrokerName.UPSTOX);
        transaction.setAssetType(AssetType.MUTUAL_FUND);
        transaction.setQuantity(100.0);
        transaction.setPrice(10.0);
        transaction.setTransactionType(TransactionType.BUY);
        transaction.setTransactionDate(LocalDate.of(2024, 1, 10));
        transaction.setTradeFlow(TradeFlow.V2);
        TransactionEntity saved = saveTransaction(transaction);
        asset.getBuyTransactionIds().add(saved.getId());
        saveAsset(asset);
    }

    // ========== VALID: processDemerger demergerStocks.size()!=1 ==========

    @Test
    void processDemerger_whenDemergerStocksSizeNotOne_throwsException() {
        // GIVEN
        DemergerDetail demergerDetail = new DemergerDetail();
        demergerDetail.setDemergerRatio("1:1:1");
        demergerDetail.setDemergerPriceRatio("1:1:1");
        demergerDetail.setMainStockCode("RELIANCE");
        demergerDetail.setMainStockName("Reliance Industries");
        DemergerDetail.DemergerStock stock1 = new DemergerDetail.DemergerStock();
        stock1.setStockCode("RELIANCE_RE");
        stock1.setStockName("Reliance Retail");
        DemergerDetail.DemergerStock stock2 = new DemergerDetail.DemergerStock();
        stock2.setStockCode("RELIANCE_EPL");
        stock2.setStockName("Reliance Energy");
        demergerDetail.setDemergerStocks(List.of(stock1, stock2));

        CorporateActionEntity ca = new CorporateActionEntity();
        ca.setStockCode("RELIANCE");
        ca.setStockName("Reliance Industries");
        ca.setType(CorporateActionType.DEMERGER);
        ca.setAssetType(AssetType.EQUITY);
        ca.setRecordDate(LocalDate.of(2024, 1, 15));
        ca.setExDate(LocalDate.of(2024, 1, 20));
        ca.setDemergerDetail(demergerDetail);
        ca.setPriority(1);
        corporateActionRepository.save(ca);

        AssetEntity asset = new AssetEntity();
        asset.setEmail("test@example.com");
        asset.setAccountHolderId(ownHolderId("test@example.com"));
        asset.setStockCode("RELIANCE");
        asset.setStockName("Reliance Industries");
        asset.setBrokerName(BrokerName.UPSTOX);
        asset.setAssetType(AssetType.EQUITY);
        asset.setQuantity(100.0);
        asset.setPrice(2500.0);
        asset.setTransactionDate(LocalDate.of(2024, 1, 10));
        asset.setTransactionType(TransactionType.BUY);
        saveAsset(asset);

        // WHEN / THEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> corporateActionService.performPendingCorporateAction("test@example.com", ca, BrokerName.UPSTOX));

        assertEquals("A demerger names exactly one demerged stock; this one names 2", exception.getMessage());
    }
}
