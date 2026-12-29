package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertBreakdown;
import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeComputation;
import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeContext;
import com.thiru.wealthlens.portfolio.charges.dto.context.LotSlice;
import com.thiru.wealthlens.portfolio.charges.dto.enums.AmcChargeFrequency;
import com.thiru.wealthlens.portfolio.charges.dto.enums.AmountBasis;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeBasis;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeCategory;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeSide;
import com.thiru.wealthlens.portfolio.charges.dto.enums.DedupeScope;
import com.thiru.wealthlens.portfolio.charges.dto.enums.FundCategory;
import com.thiru.wealthlens.portfolio.charges.dto.enums.PlanType;
import com.thiru.wealthlens.portfolio.charges.dto.enums.RoundingPolicy;
import com.thiru.wealthlens.portfolio.charges.dto.enums.SlabBandBasis;
import com.thiru.wealthlens.portfolio.charges.dto.request.ChargeAccountChanges;
import com.thiru.wealthlens.portfolio.charges.dto.request.ChargeAccountRequest;
import com.thiru.wealthlens.portfolio.charges.dto.request.ChargeScheduleRequest;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeAccountEntity;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeInstrumentEntity;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeRule;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeScheduleEntity;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeSlab;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.charges.entity.model.ChargeSummaryReport;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeAccountRepository;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeInstrumentRepository;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeScheduleRepository;
import com.thiru.wealthlens.portfolio.charges.repository.UserChargeRepository;
import com.thiru.wealthlens.portfolio.charges.service.AmcChargeService;
import com.thiru.wealthlens.portfolio.charges.service.ChargeSeederService;
import com.thiru.wealthlens.portfolio.charges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentEntity;
import com.thiru.wealthlens.portfolio.instrument.repository.InstrumentRepository;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.shared.dto.enums.EntityStatus;
import java.net.URI;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The charges engine against a real PostgreSQL and a real HTTP stack.
 *
 * <p>Two things can only be shown here. Deduplication is one: whether a depository charge is levied
 * once or twice for two sells of the same scrip on the same day is decided by an indexed query, and
 * a unit test that stubs that query proves only that the stub agrees with itself. Authorisation is
 * the other: the security chain ends in {@code anyRequest().permitAll()}, so whether a rate-card
 * endpoint is protected is a property of the filter chain, not of any class.
 *
 * <p>Every test writes the rate card it depends on. Seeding is an explicit operation rather than a
 * startup side effect (ADR-27), and {@code @BeforeEach} runs it for the catalogue's sake and then
 * clears the shipped cards and profiles — so a test leaning on shipped data would pass alone and
 * fail in company.
 */
class ChargesIntegrationTest extends AbstractIntegrationTest {

    /** A fixed "now" for the summary's last-updated stamp, which {@code merge} takes from its caller (W-382d). */
    private static final LocalDateTime UPDATED_AT = LocalDateTime.of(2026, 4, 1, 10, 0);

    private static final String EMAIL = "charges-it@example.com";
    private static final String OTHER_EMAIL = "someone-else@example.com";
    private static final String HOLDER = "self";
    private static final String OTHER_HOLDER = "spouse";
    private static final LocalDate TRADE_DATE = LocalDate.of(2025, 6, 2);

    @Autowired
    private UserChargeService userChargeService;

    @Autowired
    private AmcChargeService amcChargeService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private UserChargeRepository userChargeRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private ChargeScheduleRepository scheduleRepository;

    private static final String SHIPPED_DELIVERY_2025_04 =
            "/api/v1/admin/charges/charge-schedules/ZERODHA_EQ_DELIVERY_2025_04/shipped";

    @Autowired
    private ChargeAccountRepository chargeAccountRepository;

    @Autowired
    private ChargeInstrumentRepository instrumentRepository;

    @Autowired
    private InstrumentRepository instruments;

    @Autowired
    private ChargeSeederService chargeSeederService;

    @Autowired
    private ObjectMapper mvcMapper;

    @BeforeEach
    void seedOneKnownRateCard() {
        // The catalogue has to exist before anything can be published: the validator rejects a rule
        // whose code it does not carry. Nothing seeds at startup any more (ADR-27), so this asks for
        // it explicitly rather than depending on which test happened to run first.
        chargeSeederService.seed("integration-test");

        // Then the shipped cards and profiles go, because this class asserts over the ones it
        // writes and shipped data in the same collections would make those assertions depend on
        // ordering. charge_catalogue survives — it is reference data, and every card needs it.
        chargeScheduleRepository.deleteAll();
        chargeInstrumentRepository.deleteAll();
        scheduleRepository.save(equityCard("IT_EQ_2025", LocalDate.of(2025, 1, 1), null, 0.0));

        // Every shipped scope has a statutory card (D-382), and a trade without one is a gap. This
        // class's own cards still carry their statutory lines, so its statutory card prices nothing:
        // unscoped, it is found for every trade and the AMC cycle, and adds nothing. A card is chosen
        // only for an event one of its active rules declares (W-304), so its one rule declares every
        // event this class prices and is never eligible. A test that publishes a scoped statutory
        // card outranks it.
        ChargeRule neverEligible = flatRule("STAMP_DUTY", ChargeCategory.STATUTORY, 0.0, 10);
        neverEligible.setEvents(Set.of(ChargeEvent.BUY, ChargeEvent.SELL, ChargeEvent.AMC_CYCLE));
        neverEligible.setEligibility("false");
        ChargeScheduleEntity noStatutoryCharges = new ChargeScheduleEntity();
        noStatutoryCharges.setScheduleCode("IT_STATUTORY_NONE");
        noStatutoryCharges.setStartDate(LocalDate.of(2025, 1, 1));
        noStatutoryCharges.setStatus(EntityStatus.ACTIVE);
        noStatutoryCharges.setRules(new ArrayList<>(List.of(neverEligible)));
        scheduleRepository.save(noStatutoryCharges);
    }

    // ------------------------------------------------------------ Tier H — persistence

    @Test
    void computeAndRecord_writesOneRowCarryingEveryLineAndItsBreakdown() {
        // When
        ChargeComputation computation = userChargeService.computeAndRecord(sell("txn-1", "INFY", HOLDER, TRADE_DATE));

        // Then
        assertThat(computation.resolution()).isEqualTo(ChargeResolution.RESOLVED);

        UserChargeEntity stored = userChargeRepository.findByEmailAndTransactionId(EMAIL, "txn-1").orElseThrow();
        assertBreakdown(Map.of("BROKERAGE", 0.00, "STT", 100.00, "DP", 13.50, "GST", 2.43),
                stored.getAmountByCode());
        assertThat(stored.getLines()).extracting(line -> line.getCode())
                .containsExactly("BROKERAGE", "STT", "DP", "GST");
        assertMoney(115.93, stored.getTotalCharges());
    }

    @Test
    void computeAndRecord_recordsWhichRateCardPricedTheTrade() {
        // Given / When — provenance is what lets a corrected card find every row it touched
        userChargeService.computeAndRecord(sell("txn-1", "INFY", HOLDER, TRADE_DATE));

        // Then
        UserChargeEntity stored = userChargeRepository.findByEmailAndTransactionId(EMAIL, "txn-1").orElseThrow();
        assertThat(stored.getScheduleCode()).isEqualTo("IT_EQ_2025");
        assertThat(stored.getScheduleId()).isNotBlank();
        // findByScheduleId was removed as dead code; provenance is the stored scheduleId itself.
        assertThat(stored.getScheduleId()).isNotBlank();
    }

    @Test
    void aStatutoryCard_publishedWithNoBroker_pricesBesideTheBrokersCardAndIsRecorded() {
        // Given — a card naming no broker is the statutory card (D-380, D-381). SEBI_FEE ₹1.00 flat,
        // a code the broker's card does not carry, published through the endpoint like any card
        ChargeScheduleEntity statutory = new ChargeScheduleEntity();
        statutory.setScheduleCode("IT_STATUTORY_EQ_2025");
        statutory.setAssetType(AssetType.EQUITY);
        statutory.setSegment(TradeSegment.DELIVERY);
        statutory.setStartDate(LocalDate.of(2025, 1, 1));
        statutory.setStatus(EntityStatus.ACTIVE);
        statutory.setRules(new ArrayList<>(List.of(flatRule("SEBI_FEE", ChargeCategory.REGULATORY, 1.00, 40))));
        assertThat(post("/api/v1/admin/charges/charge-schedules", adminToken(), publishing(statutory)).getStatusCode().value())
                .isEqualTo(HttpStatus.OK.value());

        // When
        ChargeComputation computation = userChargeService.computeAndRecord(sell("txn-1", "INFY", HOLDER, TRADE_DATE));

        // Then — the broker's card still prices (₹115.93, as above) and the statutory ₹1.00 joins it.
        // SEBI_FEE is not in the broker card's GST base (BROKERAGE, DP), so GST stays ₹2.43.
        assertThat(computation.scheduleCode()).isEqualTo("IT_EQ_2025");
        assertMoney(1.00, computation.amountOf("SEBI_FEE"));
        assertMoney(2.43, computation.amountOf("GST"));
        assertMoney(116.93, computation.total());
        UserChargeEntity stored = userChargeRepository.findByEmailAndTransactionId(EMAIL, "txn-1").orElseThrow();
        assertThat(stored.getStatutoryScheduleCode()).isEqualTo("IT_STATUTORY_EQ_2025");
        assertThat(stored.getStatutoryScheduleId()).isNotBlank();
    }

    @Test
    void depositoryCharge_acrossTwoSellsOfTheSameScripOnTheSameDay_isLeviedOnce() {
        // Given / When — the real dedupe path: two separate transactions, one after the other
        userChargeService.computeAndRecord(sell("txn-1", "INFY", HOLDER, TRADE_DATE));
        ChargeComputation second = userChargeService.computeAndRecord(sell("txn-2", "INFY", HOLDER, TRADE_DATE));

        // Then — AC-4. The second sell pays no depository charge, and no GST on one either
        assertMoney(0.00, second.amountOf("DP"));
        assertMoney(0.00, second.amountOf("GST"));
        assertMoney(100.00, second.total());
    }

    @Test
    void depositoryCharge_forADifferentScripOnTheSameDay_isLeviedAgain() {
        // Given
        userChargeService.computeAndRecord(sell("txn-1", "INFY", HOLDER, TRADE_DATE));

        // When
        ChargeComputation other = userChargeService.computeAndRecord(sell("txn-2", "TCS", HOLDER, TRADE_DATE));

        // Then — the charge is per scrip, so a different scrip is a different debit
        assertMoney(13.50, other.amountOf("DP"));
    }

    @Test
    void depositoryCharge_forTheSameScripOnTheNextDay_isLeviedAgain() {
        // Given
        userChargeService.computeAndRecord(sell("txn-1", "INFY", HOLDER, TRADE_DATE));

        // When
        ChargeComputation nextDay = userChargeService.computeAndRecord(
                sell("txn-2", "INFY", HOLDER, TRADE_DATE.plusDays(1)));

        // Then
        assertMoney(13.50, nextDay.amountOf("DP"));
    }

    @Test
    void depositoryCharge_forTwoAccountHoldersOnTheSameScripAndDay_isLeviedTwice() {
        // Given — D10. A depository charge is levied per demat account, so two holders selling the
        // same scrip on the same day incur two debits. Keying without the holder undercharges.
        userChargeService.computeAndRecord(sell("txn-1", "INFY", HOLDER, TRADE_DATE));

        // When
        ChargeComputation spouse = userChargeService.computeAndRecord(
                sell("txn-2", "INFY", OTHER_HOLDER, TRADE_DATE));

        // Then
        assertMoney(13.50, spouse.amountOf("DP"));
    }

    @Test
    void deleteByEmail_removesThatUsersChargesAndNobodyElses() {
        // Given
        userChargeService.computeAndRecord(sell("txn-1", "INFY", HOLDER, TRADE_DATE));
        userChargeService.computeAndRecord(sellFor(OTHER_EMAIL, "txn-2", "INFY", HOLDER, TRADE_DATE));

        // When
        userChargeService.deleteByEmail(EMAIL);

        // Then
        assertThat(userChargeService.findHistory(EMAIL)).isEmpty();
        assertThat(userChargeService.findHistory(OTHER_EMAIL)).hasSize(1);
    }

    @Test
    void chargeSummary_rollsUpSeveralTradesIntoOneBreakdown() {
        // Given — three trades across two scrips on one day
        userChargeService.computeAndRecord(sell("txn-1", "INFY", HOLDER, TRADE_DATE));
        userChargeService.computeAndRecord(sell("txn-2", "INFY", HOLDER, TRADE_DATE));
        userChargeService.computeAndRecord(sell("txn-3", "TCS", HOLDER, TRADE_DATE));

        // When — the Chunk 7 aggregation shape over the rows the engine actually wrote
        ChargeSummaryReport summary = new ChargeSummaryReport();
        userChargeService.findHistory(EMAIL).forEach(charge -> summary.merge(charge.getAmountByCode(), UPDATED_AT));

        // Then — one depository charge per scrip, three lots of securities transaction tax
        assertBreakdown(Map.of("BROKERAGE", 0.00, "STT", 300.00, "DP", 27.00, "GST", 4.86),
                summary.getAmountByCode());
        assertMoney(331.86, summary.getTotalCharges());
    }

    @Test
    void amcCycle_billsARegisteredAccountAndRecordsIt() {
        // Given — no AMC card ships, so the test writes one
        scheduleRepository.save(amcCard());
        chargeAccountRepository.save(account());

        // When
        List<ChargeAccountEntity> billed = amcChargeService.runCycle(
                AmcChargeFrequency.ANNUALLY, LocalDate.of(2025, 12, 31));

        // Then
        assertThat(billed).hasSize(1);
        UserChargeEntity charge = userChargeService.findHistory(EMAIL).stream()
                .filter(row -> row.getEvent() == ChargeEvent.AMC_CYCLE)
                .findFirst().orElseThrow();
        assertBreakdown(Map.of("AMC", 300.00, "GST", 54.00), charge.getAmountByCode());
    }

    @Test
    void runCycle_whenTwoRunsOverlap_billsTheAccountOnce() throws Exception {
        // Given — W-308: one due account, and a first run that has billed it but not yet committed
        scheduleRepository.save(amcCard());
        chargeAccountRepository.save(account());
        LocalDate through = LocalDate.of(2025, 12, 31);
        CountDownLatch firstHasBilled = new CountDownLatch(1);
        CountDownLatch secondHasStarted = new CountDownLatch(1);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        CompletableFuture<Integer> first = CompletableFuture.supplyAsync(() -> transaction.execute(_ -> {
            int billed = amcChargeService.runCycle(AmcChargeFrequency.ANNUALLY, through).size();
            userChargeRepository.flush();
            firstHasBilled.countDown();
            try {
                secondHasStarted.await(10, TimeUnit.SECONDS);
                Thread.sleep(1500);
            } catch (InterruptedException interrupted) {
                throw new IllegalStateException(interrupted);
            }
            return billed;
        }));

        // When — a second run starts before the first commits
        assertThat(firstHasBilled.await(20, TimeUnit.SECONDS)).isTrue();
        CompletableFuture<Integer> second = CompletableFuture.supplyAsync(() -> {
            secondHasStarted.countDown();
            return amcChargeService.runCycle(AmcChargeFrequency.ANNUALLY, through).size();
        });

        // Then — the second finds nothing left to bill, rather than failing
        assertThat(first.get(30, TimeUnit.SECONDS)).isEqualTo(1);
        assertThat(second.get(30, TimeUnit.SECONDS)).isZero();
        assertThat(userChargeRepository.count()).isEqualTo(1);
        assertThat(chargeAccountRepository.findByEmail(EMAIL).getFirst().getBillingEvents()).hasSize(1);
    }

    @Test
    void imposeEndpoint_whenTheAccountIsQuarterly_billsAQuarterOfTheYearsCharge() {
        // Given — W-209: only the shipped cards, whose maintenance charge is Rs 300 a year
        scheduleRepository.deleteAll();
        post("/api/v1/admin/charges/seed", adminToken(), null);
        ChargeAccountEntity quarterly = account();
        quarterly.setAmcFrequency(AmcChargeFrequency.QUARTERLY);
        chargeAccountRepository.save(quarterly);

        // When
        ResponseEntity<String> response = post(
                "/api/v1/admin/charges/amc/impose?frequency=QUARTERLY&billedThrough=2025-12-31", adminToken(), null);

        // Then — 300 / 4, and 18 % of it
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(HttpStatus.OK.value());
        UserChargeEntity charge = userChargeService.findHistory(EMAIL).getFirst();
        assertBreakdown(Map.of("AMC", 75.00, "GST", 13.50), charge.getAmountByCode());
    }

    @Test
    void applyShippedEndpoint_whenTheStoredMaintenanceCardIsFlat_replacesItsRuleOnce() {
        // Given — a database seeded before W-209, whose card charges a flat Rs 300 a cycle
        scheduleRepository.deleteAll();
        post("/api/v1/admin/charges/seed", adminToken(), null);
        ChargeScheduleEntity stored = scheduleRepository.findByScheduleCode("ZERODHA_MAINTENANCE_2025_04").orElseThrow();
        ChargeRule flat = flatRule("AMC", ChargeCategory.SUBSCRIPTION, 300.00, 10);
        flat.setEvents(Set.of(ChargeEvent.AMC_CYCLE));
        stored.setRules(new ArrayList<>(List.of(flat)));
        scheduleRepository.save(stored);
        String shipped = "/api/v1/admin/charges/charge-schedules/ZERODHA_MAINTENANCE_2025_04/shipped";

        // When
        ResponseEntity<String> first = exchange(shipped, HttpMethod.PUT, adminToken(), null);
        ResponseEntity<String> second = exchange(shipped, HttpMethod.PUT, adminToken(), null);

        // Then
        assertThat(first.getBody()).contains("\"differingFields\":[\"rules\"]");
        assertThat(second.getBody()).contains("\"differingFields\":[]");
        ChargeRule applied = scheduleRepository.findByScheduleCode("ZERODHA_MAINTENANCE_2025_04").orElseThrow().getRules().getFirst();
        assertThat(applied.getBasis()).isEqualTo(ChargeBasis.FORMULA);
        assertThat(applied.getFlatAmount()).isNull();
    }

    @Test
    void amcCycle_runTwiceForTheSamePeriod_billsOnce() {
        // Given
        scheduleRepository.save(amcCard());
        chargeAccountRepository.save(account());
        LocalDate through = LocalDate.of(2025, 12, 31);

        // When
        amcChargeService.runCycle(AmcChargeFrequency.ANNUALLY, through);
        List<ChargeAccountEntity> secondRun = amcChargeService.runCycle(AmcChargeFrequency.ANNUALLY, through);

        // Then — a duplicate charge is indistinguishable from a legitimate one once written
        assertThat(secondRun).isEmpty();
        assertThat(userChargeService.findHistory(EMAIL)).hasSize(1);
    }

    @Test
    void exitLoad_isChargedOnTheLotsInsideTheWindowAndOnNoOthers() {
        // Given — AC-6, over a real document rather than an object in memory. The load lives on the
        // scheme's profile, is banded by holding period and is priced per FIFO lot; all three of
        // those are fields that a mapping can drop silently, and each drop changes the amount.
        scheduleRepository.save(mutualFundCard());
        instrumentRepository.save(gradedExitLoadProfile());

        // When — ₹1,00,000 redeemed from two lots: 600 units held sixteen months, 400 held three
        ChargeComputation computation = userChargeService.computeAndRecord(redemption(
                List.of(new LotSlice(600, LocalDate.of(2024, 2, 1), 100, null, null),
                        new LotSlice(400, LocalDate.of(2025, 3, 1), 100, null, null))));

        // Then — 1% of the younger lot's ₹40,000 and nothing on the older one. Averaging the load
        // over the whole redemption would charge ₹1,000; ignoring perLot, the same. Banding by
        // turnover rather than by holding period would charge nothing at all.
        assertMoney(400.00, computation.amountOf("EXIT_LOAD"));

        UserChargeEntity stored = userChargeRepository.findByEmailAndTransactionId(EMAIL, "txn-mf").orElseThrow();
        assertThat(stored.getInstrumentId()).isNotBlank();
        assertBreakdown(Map.of("EXIT_LOAD", 400.00, "STT", 1.00), stored.getAmountByCode());
    }

    @Test
    void exitLoad_whenEveryLotIsOutsideTheWindow_isNotCharged() {
        // Given — the *only* in AC-6. A redemption of units held past the load period is free, and
        // has to read as free rather than as a scheme whose profile failed to load.
        scheduleRepository.save(mutualFundCard());
        instrumentRepository.save(gradedExitLoadProfile());

        // When
        ChargeComputation computation = userChargeService.computeAndRecord(redemption(
                List.of(new LotSlice(1000, LocalDate.of(2023, 1, 1), 100, null, null))));

        // Then — priced, resolved, and zero, which is a different fact from NO_INSTRUMENT_PROFILE
        assertThat(computation.resolution()).isEqualTo(ChargeResolution.RESOLVED);
        assertMoney(0.00, computation.amountOf("EXIT_LOAD"));
        assertMoney(1.00, computation.total());
    }

    // ------------------------------------------------------------------ Tier I — API

    @Test
    void simulateEndpoint_withFifoLots_chargesExitLoadOnTheLotsInsideTheWindow() {
        // Given — AC-6 over HTTP, which is the only way a human can see it. The scheme's exit load
        // is priced per lot, so the request has to be able to say which lots the redemption drew on.
        scheduleRepository.save(mutualFundCard());
        instrumentRepository.save(gradedExitLoadProfile());
        long before = userChargeRepository.count();

        // When — ₹1,00,000 redeemed from 600 units held sixteen months and 400 held three
        ResponseEntity<String> response = post("/api/v1/me/charges/simulate", token(EMAIL), Map.of(
                "brokerName", "ZERODHA", "assetType", "MUTUAL_FUND", "event", "SELL",
                "stockCode", "PARAGPARIKHFLEXICAP", "price", 100, "quantity", 1000,
                "transactionDate", "2025-06-02",
                "lots", List.of(
                        Map.of("quantity", 600, "acquisitionDate", "2024-02-01", "price", 100),
                        Map.of("quantity", 400, "acquisitionDate", "2025-03-01", "price", 100))));

        // Then — 1% of the younger lot's ₹40,000 and nothing on the older one. Before lots were
        // accepted here this endpoint answered ₹0 however the profile was written.
        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.OK.value());
        assertThat(response.getBody()).contains("\"EXIT_LOAD\"").contains("400.0");
        assertThat(userChargeRepository.count()).isEqualTo(before);
    }

    @Test
    void simulateEndpoint_whenTheLotsDoNotAddUpToTheTrade_isRejected() {
        // Given — a redemption of 1,000 units with 900 accounted for. Priced as sent, the shortfall
        // costs nothing and the caller gets a smaller number rather than an error.
        scheduleRepository.save(mutualFundCard());
        instrumentRepository.save(gradedExitLoadProfile());

        // When
        ResponseEntity<String> response = post("/api/v1/me/charges/simulate", token(EMAIL), Map.of(
                "brokerName", "ZERODHA", "assetType", "MUTUAL_FUND", "event", "SELL",
                "stockCode", "PARAGPARIKHFLEXICAP", "price", 100, "quantity", 1000,
                "transactionDate", "2025-06-02",
                "lots", List.of(
                        Map.of("quantity", 500, "acquisitionDate", "2024-02-01", "price", 100),
                        Map.of("quantity", 400, "acquisitionDate", "2025-03-01", "price", 100))));

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(response.getBody()).contains("900").contains("1000");
    }

    @Test
    void seedEndpoint_appliesTheShippedDataAndSaysWhoAskedForIt() {
        // Given — nothing seeds at startup any more, so this is the only way cards arrive
        long before = scheduleRepository.count();

        // When
        ResponseEntity<String> response = post("/api/v1/admin/charges/seed", adminToken(), null);

        // Then — every document it wrote names the caller, which auditing never did: the
        // annotations live inside AuditMetadata, an embedded document, and the callbacks fire for
        // an aggregate root
        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.OK.value());
        assertThat(response.getBody()).contains("\"seededBy\":\"" + EMAIL + "\"");
        assertThat(scheduleRepository.count()).isGreaterThan(before);

        ChargeScheduleEntity seeded =
                scheduleRepository.findByScheduleCode("ZERODHA_EQ_DELIVERY_2025_04").orElseThrow();
        assertThat(seeded.getAuditMetadata().getCreatedBy()).isEqualTo(EMAIL);
        assertThat(seeded.getAuditMetadata().getCreatedAt()).isNotNull();
    }

    @Test
    void seedEndpoint_runTwice_writesNothingTheSecondTime() {
        // Given — safe to put on a deployment checklist rather than something to be careful about
        post("/api/v1/admin/charges/seed", adminToken(), null);

        // When
        ResponseEntity<String> second = post("/api/v1/admin/charges/seed", adminToken(), null);

        // Then
        assertThat(second.getStatusCode().value()).isEqualTo(HttpStatus.OK.value());
        assertThat(second.getBody()).contains("\"schedulesCreated\":[]");
    }

    @Test
    void seedEndpoint_isRefusedToAnOrdinaryUser() {
        // Given — it writes the rate cards every user is charged against
        ResponseEntity<String> response = post("/api/v1/admin/charges/seed", token(EMAIL), null);

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.FORBIDDEN.value());
    }

    @Test
    void driftEndpoint_reportsShippedCardsThatTheDatabaseDoesNotMatch() {
        // Given — @BeforeEach clears charge_schedules, so every shipped card is absent. That is the
        // state a deployment is in before anybody has seeded it, and it must be reported rather
        // than mistaken for agreement.
        ResponseEntity<String> response = get("/api/v1/admin/charges/charge-schedules/drift", adminToken());

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.OK.value());
        assertThat(response.getBody())
                .contains("ZERODHA_EQ_DELIVERY_2025_04")
                .contains("absent from the database");
    }

    @Test
    void driftEndpoint_isRefusedToAnOrdinaryUser() {
        // Given — it discloses every broker's full pricing
        ResponseEntity<String> response = get("/api/v1/admin/charges/charge-schedules/drift", token(EMAIL));

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.FORBIDDEN.value());
    }

    @Test
    void applyShippedEndpoint_whenAStoredCardDrifted_rewritesItFromItsFileAndAnswersTheField() {
        // Given — a seeded database whose card's source was changed since
        post("/api/v1/admin/charges/seed", adminToken(), null);
        ChargeScheduleEntity stored = scheduleRepository.findByScheduleCode("ZERODHA_EQ_DELIVERY_2025_04").orElseThrow();
        stored.setSourceUrl("https://someone-edited-this.test");
        scheduleRepository.save(stored);

        // When
        ResponseEntity<String> response = exchange(SHIPPED_DELIVERY_2025_04, HttpMethod.PUT, adminToken(), null);

        // Then — the field named, the file's value stored, the seed's author kept, no drift left
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(HttpStatus.OK.value());
        assertThat(response.getBody()).contains("\"differingFields\":[\"sourceUrl\"]");
        ChargeScheduleEntity applied = scheduleRepository.findByScheduleCode("ZERODHA_EQ_DELIVERY_2025_04").orElseThrow();
        assertThat(applied.getSourceUrl()).isEqualTo("https://zerodha.com/charges");
        assertThat(applied.getAuditMetadata().getCreatedBy()).isEqualTo(EMAIL);
        assertThat(get("/api/v1/admin/charges/charge-schedules/drift", adminToken()).getBody()).isEqualTo("[]");
    }

    @Test
    void applyShippedEndpoint_runTwice_changesNothingTheSecondTime() {
        // Given
        post("/api/v1/admin/charges/seed", adminToken(), null);
        ChargeScheduleEntity stored = scheduleRepository.findByScheduleCode("ZERODHA_EQ_DELIVERY_2025_04").orElseThrow();
        stored.setSourceUrl("https://someone-edited-this.test");
        scheduleRepository.save(stored);
        exchange(SHIPPED_DELIVERY_2025_04, HttpMethod.PUT, adminToken(), null);

        // When
        ResponseEntity<String> second = exchange(SHIPPED_DELIVERY_2025_04, HttpMethod.PUT, adminToken(), null);

        // Then
        assertThat(second.getStatusCode().value()).isEqualTo(HttpStatus.OK.value());
        assertThat(second.getBody()).contains("\"differingFields\":[]");
    }

    @Test
    void applyShippedEndpoint_whenNoShippedFileHasTheCode_answers400NamingIt() {
        // When
        ResponseEntity<String> response = exchange("/api/v1/admin/charges/charge-schedules/NOT_SHIPPED/shipped", HttpMethod.PUT, adminToken(), null);

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(response.getBody()).contains("No shipped rate card has the code NOT_SHIPPED");
    }

    @Test
    void applyShippedEndpoint_whenTheResultWouldOverlapAStoredCard_answers400AndWritesNothing() {
        // Given — stored, the 2026-03 card ends 2026-04-30 and its successor starts 2026-05-01; the file's end,
        // 2026-06-18, would overlap the successor
        post("/api/v1/admin/charges/seed", adminToken(), null);
        ChargeScheduleEntity drifted = scheduleRepository.findByScheduleCode("ZERODHA_EQ_DELIVERY_2026_03").orElseThrow();
        drifted.setEndDate(LocalDate.of(2026, 4, 30));
        scheduleRepository.save(drifted);
        ChargeScheduleEntity successor = scheduleRepository.findByScheduleCode("ZERODHA_EQ_DELIVERY_2026_06").orElseThrow();
        successor.setStartDate(LocalDate.of(2026, 5, 1));
        scheduleRepository.save(successor);

        // When
        ResponseEntity<String> response = exchange("/api/v1/admin/charges/charge-schedules/ZERODHA_EQ_DELIVERY_2026_03/shipped", HttpMethod.PUT, adminToken(), null);

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(response.getBody()).contains("ZERODHA_EQ_DELIVERY_2026_03 and ZERODHA_EQ_DELIVERY_2026_06");
        assertThat(scheduleRepository.findByScheduleCode("ZERODHA_EQ_DELIVERY_2026_03").orElseThrow().getEndDate())
                .isEqualTo(LocalDate.of(2026, 4, 30));
    }

    @Test
    void applyShippedEndpoint_isRefusedToAnOrdinaryUser() {
        // When
        ResponseEntity<String> response = exchange(SHIPPED_DELIVERY_2025_04, HttpMethod.PUT, token(EMAIL), null);

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.FORBIDDEN.value());
    }

    @Test
    void publishEndpoint_whenTheCodeIsAlreadyOnFile_answers400NamingTheShippedRoute() {
        // Given — this answered 500 before W-221
        post("/api/v1/admin/charges/charge-schedules", adminToken(), publishing(equityCard("IT_EQ_TWICE", LocalDate.of(2026, 1, 1), null, 5.0)));

        // When
        ResponseEntity<String> second = post("/api/v1/admin/charges/charge-schedules", adminToken(),
                publishing(equityCard("IT_EQ_TWICE", LocalDate.of(2026, 1, 1), null, 7.0)));

        // Then
        assertThat(second.getStatusCode().value()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(second.getBody()).contains("/api/v1/admin/charges/charge-schedules/IT_EQ_TWICE/shipped");
    }

    @Test
    void simulateEndpoint_returnsTheBreakdownAndPersistsNothing() {
        // Given
        long before = userChargeRepository.count();

        // When
        ResponseEntity<String> response = post("/api/v1/me/charges/simulate", token(EMAIL), Map.of(
                "brokerName", "ZERODHA", "assetType", "EQUITY", "segment", "DELIVERY",
                "event", "SELL", "stockCode", "INFY", "price", 1000, "quantity", 100,
                "transactionDate", "2025-06-02"));

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.OK.value());
        assertThat(response.getBody()).contains("\"STT\"").contains("115.93");
        assertThat(userChargeRepository.count()).isEqualTo(before);
    }

    @Test
    void simulateBrokersEndpoint_whenTheSaleCrossesARoundingBoundary_repricesAtTheCoveringPrice() {
        // Given — 500 units at 1,000. At 1,002.0319 the sale STT rounds to 501, not the 500 at purchase.
        Map<String, Object> trade = Map.of("assetType", "EQUITY", "segment", "DELIVERY", "event", "BUY",
                "price", 1000, "quantity", 500, "transactionDate", "2025-06-02");

        // When
        ResponseEntity<String> response = post("/api/v1/me/charges/simulate/brokers", token(EMAIL),
                Map.of("brokerNames", List.of("ZERODHA"), "trade", trade));

        // Then — 500 + 501 + 13.50 + 2.43 = 1,016.93. Divide by 500 and round up to four places.
        JsonNode quote = mvcMapper.readTree(response.getBody()).get(0);
        assertMoney(515.93, quote.get("sellingCharges").asDouble());
        assertThat(quote.get("breakEvenPrice").asDouble()).isCloseTo(1_002.0339, within(0.00001));
    }

    @Test
    void rateCards_whenOnlyOneBrokerIsCovered_showsBothCardsIndependently() {
        // Given
        String route = "/api/v1/me/charges/simulate/rate-cards";
        Map<String, Object> trade = new HashMap<>(Map.of("assetType", "EQUITY", "segment", "DELIVERY", "event", "BUY",
                "price", 1000, "quantity", 100, "transactionDate", "2025-06-02", "brokerName", "ZERODHA"));

        // When
        JsonNode both = mvcMapper.readTree(post(route, token(EMAIL), trade).getBody());
        trade.put("brokerName", "UPSTOX");
        JsonNode statutoryOnly = mvcMapper.readTree(post(route, token(EMAIL), trade).getBody());

        // Then
        assertThat(both.get("broker").get("scheduleCode").asString()).isEqualTo("IT_EQ_2025");
        assertThat(both.get("statutory").get("scheduleCode").asString()).isEqualTo("IT_STATUTORY_NONE");
        assertThat(statutoryOnly.path("broker").isObject()).isFalse();
        assertThat(statutoryOnly.get("statutory")).isEqualTo(both.get("statutory"));
    }

    @Test
    void accounts_whenAQuarterWasBilled_estimatesTheNextQuarterWithoutChargingIt() {
        // Given — as in the quarterly billing test, the shipped card charges 300 / 4 plus 18 percent GST
        scheduleRepository.deleteAll();
        post("/api/v1/admin/charges/seed", adminToken(), null);
        ChargeAccountEntity quarterly = account();
        quarterly.setAmcFrequency(AmcChargeFrequency.QUARTERLY);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate quarterStart = today.with(IsoFields.DAY_OF_QUARTER, 1);
        quarterly.setLastBilledThrough(quarterStart.minusDays(1));
        chargeAccountRepository.save(quarterly);
        long before = userChargeRepository.count();

        // When
        JsonNode estimate = mvcMapper.readTree(get("/api/v1/me/charges/charge-accounts", token(EMAIL)).getBody()).get(0).get("nextFee");

        // Then
        assertThat(estimate.get("billedThrough").asString()).isEqualTo(quarterStart.plusMonths(3).minusDays(1).toString());
        assertMoney(88.50, estimate.get("amount").asDouble());
        assertThat(userChargeRepository.count()).isEqualTo(before);
        assertThat(chargeAccountRepository.findByEmail(EMAIL).getFirst().getLastBilledThrough()).isEqualTo(quarterStart.minusDays(1));
    }

    @Test
    void simulateBrokersEndpoint_whenOneBrokerHasNoCard_givesTheOtherItsBreakEvenPrice() {
        // Given — W-771: 100 shares at 1,000, no stock named. Buying costs STT 100; selling STT 100, DP 13.50 and its GST 2.43
        long before = userChargeRepository.count();

        // When
        ResponseEntity<String> response = post("/api/v1/me/charges/simulate/brokers", token(EMAIL), Map.of(
                "brokerNames", List.of("ZERODHA", "UPSTOX"), "trade", Map.of("assetType", "EQUITY", "segment", "DELIVERY",
                        "event", "BUY", "price", 1000, "quantity", 100, "transactionDate", "2025-06-02")));

        // Then — 215.93 over 100 shares is 2.1593 a share
        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.OK.value());
        JsonNode compared = mvcMapper.readTree(response.getBody());
        assertThat(compared).hasSize(2);
        assertMoney(100.00, compared.get(0).get("charges").get("totalCharges").asDouble());
        assertMoney(115.93, compared.get(0).get("sellingCharges").asDouble());
        assertThat(compared.get(0).get("breakEvenPrice").asDouble()).isCloseTo(1_002.1593, within(0.00001));
        assertThat(compared.get(1).get("brokerName").asString()).isEqualTo("UPSTOX");
        assertThat(compared.get(1).path("breakEvenPrice").isNumber()).isFalse();
        assertThat(userChargeRepository.count()).isEqualTo(before);
    }

    @Test
    void userCharges_whenNarrowedByKind_matchesTheRegisterBeforePagingAndAddingTurnover() {
        // Given — an older trust trade and a newer company's share of the same value
        InstrumentEntity trust = InstrumentEntity.of("TRUST");
        trust.is(InstrumentKind.INVIT);
        instruments.save(trust);
        InstrumentEntity other = InstrumentEntity.of("OTHER");
        other.is(InstrumentKind.COMPANY_SHARE);
        instruments.save(other);
        userChargeService.computeAndRecord(sell("txn-1", "TRUST", HOLDER, TRADE_DATE.minusDays(1)));
        userChargeService.computeAndRecord(sell("txn-2", "OTHER", HOLDER, TRADE_DATE));
        String history = "/api/v1/me/charges/user-charges";
        String filter = "?instrumentKind=INVIT";

        // When
        JsonNode page = mvcMapper.readTree(get(history + filter + "&size=1", token(EMAIL)).getBody());
        JsonNode totals = mvcMapper.readTree(get(history + "/totals" + filter, token(EMAIL)).getBody());

        // Then
        assertThat(page.get("content").get(0).get("instrumentKind").asString()).isEqualTo("INVIT");
        assertThat(page.get("page").get("totalElements").asInt()).isOne();
        assertThat(totals.get("charges").asInt()).isOne();
        assertMoney(100_000, totals.get("turnover").asDouble());
    }

    @Test
    void userCharges_whenTheStockIsNamedAndAChargeWasTyped_showsBothAndWhatWasTraded() {
        // Given — two sales of ₹1,00,000 each: INFY is named and its charge was typed, TCS has neither
        InstrumentEntity infosys = InstrumentEntity.of("INFY");
        infosys.is(InstrumentKind.COMPANY_SHARE);
        infosys.setName("Infosys Limited");
        InstrumentEntity tcs = InstrumentEntity.of("TCS");
        tcs.is(InstrumentKind.COMPANY_SHARE);
        instruments.saveAll(List.of(infosys, tcs));
        userChargeService.computeAndRecord(sell("txn-1", "INFY", HOLDER, TRADE_DATE));
        userChargeService.computeAndRecord(sell("txn-2", "TCS", HOLDER, TRADE_DATE.minusDays(1)));
        saveTransaction(transaction("txn-1", 120.00));

        // When
        JsonNode rows = mvcMapper.readTree(get("/api/v1/me/charges/user-charges", token(EMAIL)).getBody()).get("content");
        JsonNode typed = mvcMapper.readTree(get("/api/v1/me/charges/user-charges/transaction/txn-1", token(EMAIL)).getBody());
        JsonNode notTyped = mvcMapper.readTree(get("/api/v1/me/charges/user-charges/transaction/txn-2", token(EMAIL)).getBody());
        JsonNode totals = mvcMapper.readTree(get("/api/v1/me/charges/user-charges/totals", token(EMAIL)).getBody());

        // Then
        assertThat(rows.get(0).get("stockName").asString()).isEqualTo("Infosys Limited");
        assertThat(rows.get(1).path("stockName").isString()).isFalse();
        assertMoney(120.00, typed.get("enteredCharges").asDouble());
        assertThat(notTyped.path("enteredCharges").isNumber()).isFalse();
        assertMoney(2_00_000.00, totals.get("turnover").asDouble());
        assertMoney(0, totals.get("turnoverWithoutFigure").asDouble());
    }

    @Test
    void publishEndpoint_overAnOpenCard_closesTheIncumbent() {
        // Given — AC-8. The superseded implementation threw unless the incumbent was closed by hand.
        ChargeScheduleEntity successor = equityCard("IT_EQ_2026", LocalDate.of(2026, 1, 1), null, 5.0);

        // When
        ResponseEntity<String> response = post("/api/v1/admin/charges/charge-schedules", adminToken(), publishing(successor));

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.OK.value());
        ChargeScheduleEntity incumbent = scheduleRepository.findByScheduleCode("IT_EQ_2025").orElseThrow();
        assertThat(incumbent.getEndDate()).isEqualTo(LocalDate.of(2025, 12, 31));

        // Superseding closes the window and deliberately leaves the status alone. Status says
        // whether a card is legitimate, not whether it is current — a card marked SUPERSEDED would
        // be excluded from resolution, and the trades inside its own window would then price at
        // nothing. The following test is the other half of that claim.
        assertThat(incumbent.getStatus()).isEqualTo(EntityStatus.ACTIVE);
    }

    @Test
    void aSupersededCard_stillPricesTradesInsideItsOwnWindow() {
        // Given — uploading a past quarter long after the rates changed is the normal case
        post("/api/v1/admin/charges/charge-schedules", adminToken(), publishing(equityCard("IT_EQ_2026", LocalDate.of(2026, 1, 1), null, 5.0)));

        // When
        ChargeComputation old = userChargeService.computeAndRecord(sell("txn-old", "INFY", HOLDER, TRADE_DATE));
        ChargeComputation recent = userChargeService.computeAndRecord(
                sell("txn-new", "INFY", HOLDER, LocalDate.of(2026, 6, 2)));

        // Then — the 2025 trade keeps the 2025 brokerage of nil; the 2026 trade pays the new one
        assertThat(old.scheduleCode()).isEqualTo("IT_EQ_2025");
        assertMoney(0.00, old.amountOf("BROKERAGE"));
        assertThat(recent.scheduleCode()).isEqualTo("IT_EQ_2026");
        assertMoney(5.00, recent.amountOf("BROKERAGE"));
    }

    @Test
    void publishEndpoint_whenTheBodyOmitsAuditMetadata_stampsTheCaller() {
        // Given — a request names no author, and the server must still record who published the card: Spring Data's
        // auditing fills an object, it does not create one (W-205)
        ChargeScheduleEntity card = equityCard("IT_EQ_AUDIT_2026", LocalDate.of(2026, 1, 1), null, 0.0);

        // When
        ResponseEntity<String> response = post("/api/v1/admin/charges/charge-schedules", adminToken(), publishing(card));

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.OK.value());
        ChargeScheduleEntity stored = scheduleRepository.findByScheduleCode("IT_EQ_AUDIT_2026").orElseThrow();
        assertThat(stored.getAuditMetadata().getCreatedBy()).isEqualTo(EMAIL);
        assertThat(stored.getAuditMetadata().getCreatedAt()).isNotNull();
    }

    @Test
    void publishEndpoint_whenTheCardIsInvalid_answers400WithAReadableMessage() {
        // Given — AC-9. A rule naming a code the catalogue does not carry
        ChargeScheduleEntity card = equityCard("IT_EQ_BAD", LocalDate.of(2027, 1, 1), null, 0.0);
        card.getRules().add(flatRule("NOT_A_REAL_CODE", ChargeCategory.EXCHANGE, 1.00, 90));

        // When
        ResponseEntity<String> response = post("/api/v1/admin/charges/charge-schedules", adminToken(), publishing(card));

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(response.getBody()).contains("NOT_A_REAL_CODE").contains("catalogue");
    }

    @Test
    void historyEndpoint_returnsOnlyTheChargesOfTheUserInThePath() {
        // Given
        userChargeService.computeAndRecord(sell("txn-1", "INFY", HOLDER, TRADE_DATE));
        userChargeService.computeAndRecord(sellFor(OTHER_EMAIL, "txn-2", "TCS", HOLDER, TRADE_DATE));

        // When
        ResponseEntity<String> response = get("/api/v1/me/charges/user-charges", token(EMAIL));

        // Then
        assertThat(response.getBody()).contains("txn-1").doesNotContain("txn-2");
    }

    @Test
    void historyEndpoint_narrowsToTheRequestedDateRange() {
        // Given
        userChargeService.computeAndRecord(sell("txn-june", "INFY", HOLDER, TRADE_DATE));
        userChargeService.computeAndRecord(sell("txn-july", "TCS", HOLDER, LocalDate.of(2025, 7, 10)));

        // When
        ResponseEntity<String> response = get(
                "/api/v1/me/charges/user-charges?from=2025-06-01&to=2025-06-30", token(EMAIL));

        // Then
        assertThat(response.getBody()).contains("txn-june").doesNotContain("txn-july");
    }

    @Test
    void historyEndpoint_whenOnlyOneBoundIsGiven_answers400() {
        // When
        ResponseEntity<String> response = get(
                "/api/v1/me/charges/user-charges?from=2025-06-01", token(EMAIL));

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(response.getBody()).contains("both");
    }

    @Test
    void contractNoteEndpoint_returnsTheLinesInTheOrderTheyWereApplied() {
        // Given
        userChargeService.computeAndRecord(sell("txn-1", "INFY", HOLDER, TRADE_DATE));

        // When
        ResponseEntity<String> response = get(
                "/api/v1/me/charges/user-charges/transaction/txn-1", token(EMAIL));

        // Then — a contract note reads in the order it was applied, tax last
        String body = response.getBody();
        assertThat(body.indexOf("BROKERAGE")).isLessThan(body.indexOf("STT"));
        assertThat(body.indexOf("STT")).isLessThan(body.indexOf("DP"));
        assertThat(body.indexOf("DP")).isLessThan(body.indexOf("GST"));
    }

    @Test
    void gapsEndpoint_surfacesATradeWithNoRateCardForItsPeriod() {
        // Given — a trade from before any card starts. A warning in a log scrolls away; this does not.
        userChargeService.computeAndRecord(sell("txn-old", "INFY", HOLDER, LocalDate.of(2019, 4, 1)));

        // When
        ResponseEntity<String> response = get("/api/v1/me/charges/user-charges/gaps", token(EMAIL));

        // Then
        assertThat(response.getBody()).contains("txn-old").contains("NO_SCHEDULE");
    }

    @Test
    void catalogueEndpoint_listsTheSeededCharges() {
        // When
        ResponseEntity<String> response = get("/api/v1/me/charges/charge-catalogue", token(EMAIL));

        // Then — seeded at startup and preserved between tests, so this is the shipped registry
        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.OK.value());
        assertThat(response.getBody()).contains("BROKERAGE").contains("STT").contains("GST");
    }

    @Test
    void chargeEndpoints_rejectAnUnauthenticatedRequest() {
        // Given / When — the security chain ends in permitAll, so this is the test that catches a
        // prefix nobody added to AuthConfig
        // Then
        assertThat(get("/api/v1/me/charges/user-charges", null).getStatusCode().value())
                .isIn(HttpStatus.UNAUTHORIZED.value(), HttpStatus.FORBIDDEN.value());
        assertThat(get("/charge-schedules?broker=ZERODHA", null).getStatusCode().value())
                .isIn(HttpStatus.UNAUTHORIZED.value(), HttpStatus.FORBIDDEN.value());
        assertThat(get("/api/v1/me/charges/charge-catalogue", null).getStatusCode().value())
                .isIn(HttpStatus.UNAUTHORIZED.value(), HttpStatus.FORBIDDEN.value());
    }

    @Test
    void publishingARateCard_rejectsAnOrdinaryUsersToken() {
        // Given — a card decides what every user is charged
        ChargeScheduleEntity card = equityCard("IT_EQ_2027", LocalDate.of(2027, 1, 1), null, 0.0);

        // When
        ResponseEntity<String> response = post("/api/v1/admin/charges/charge-schedules", token(EMAIL), publishing(card));

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.FORBIDDEN.value());
        assertThat(scheduleRepository.findByScheduleCode("IT_EQ_2027")).isEmpty();
    }

    @Test
    void imposingAmcCharges_rejectsAnOrdinaryUsersToken() {
        // Given — one call bills every account of a frequency
        scheduleRepository.save(amcCard());
        chargeAccountRepository.save(account());

        // When
        ResponseEntity<String> response = post(
                "/api/v1/admin/charges/amc/impose?frequency=ANNUALLY&billedThrough=2025-12-31", token(EMAIL), null);

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.FORBIDDEN.value());
        assertThat(userChargeRepository.count()).isZero();
    }

    @Test
    void registeringAChargeAccount_storesItAgainstTheCaller() {
        // Given — the token owns the email (D-855 C4a); the request carries none
        ChargeAccountRequest account = new ChargeAccountRequest(holderId(EMAIL, HOLDER), BrokerName.ZERODHA, "1208160000000001", null, LocalDate.of(2024, 1, 1),
                AmcChargeFrequency.ANNUALLY, EntityStatus.ACTIVE);

        // When
        ResponseEntity<String> response = post("/api/v1/me/charges/charge-accounts", token(EMAIL), account);

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.OK.value());
        assertThat(chargeAccountRepository.findByEmail(EMAIL)).hasSize(1);
        assertThat(chargeAccountRepository.findByEmail(EMAIL).getFirst().getLastBilledThrough()).isNull();
    }

    @Test
    void register_whenTheAccountIsOnFile_answers400AndItIsChangedByItsOwnRoute() {
        // Given — W-772: adding it again replaced its holder and plan unasked
        ChargeAccountRequest account = new ChargeAccountRequest(holderId(EMAIL, HOLDER), BrokerName.ZERODHA, "IN30001112345678", null,
                LocalDate.of(2024, 1, 1), AmcChargeFrequency.ANNUALLY, EntityStatus.ACTIVE);
        String id = mvcMapper.readTree(post("/api/v1/me/charges/charge-accounts", token(EMAIL), account).getBody()).get("id").asString();
        ChargeAccountChanges changes = new ChargeAccountChanges(holderId(EMAIL, OTHER_HOLDER), "PLAN_A", null, AmcChargeFrequency.QUARTERLY,
                EntityStatus.INACTIVE);

        // When
        ResponseEntity<String> again = post("/api/v1/me/charges/charge-accounts", token(EMAIL), account);
        ResponseEntity<String> byAnother = exchange("/api/v1/me/charges/charge-accounts/" + id, HttpMethod.PUT, token(OTHER_EMAIL), changes);
        ResponseEntity<String> changed = exchange("/api/v1/me/charges/charge-accounts/" + id, HttpMethod.PUT, token(EMAIL), changes);

        // Then
        assertThat(again.getStatusCode().value()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(again.getBody()).contains("already registered");
        assertThat(byAnother.getStatusCode().value()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(changed.getStatusCode().value()).isEqualTo(HttpStatus.OK.value());
        ChargeAccountEntity stored = chargeAccountRepository.findByEmail(EMAIL).getFirst();
        assertThat(stored.getDematAccountId()).isEqualTo("IN30001112345678");
        assertThat(stored.getPlanCode()).isEqualTo("PLAN_A");
        assertThat(stored.getAccountHolderId()).isEqualTo(holderId(EMAIL, OTHER_HOLDER));
        assertThat(stored.getStatus()).isEqualTo(EntityStatus.INACTIVE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"DEMAT-1", "120816000000001", "12081600000000011", "IN3000111234567", "in30001112345678"})
    void register_whenTheNumberIsNotADematAccounts_answers400NamingIt(String number) {
        // Given — W-772: CDSL numbers are 16 digits, NSDL's IN and 14
        ChargeAccountRequest account = new ChargeAccountRequest(null, BrokerName.ZERODHA, number, null, null, AmcChargeFrequency.ANNUALLY, null);

        // When
        ResponseEntity<String> response = post("/api/v1/me/charges/charge-accounts", token(EMAIL), account);

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(response.getBody()).contains("dematAccountId").contains("16 digits");
        assertThat(chargeAccountRepository.findByEmail(EMAIL)).isEmpty();
    }

    @Test
    void register_whenTheBodyNamesABilledThroughDate_answers400AndStoresNothing() {
        // Given — W-206: the AMC run owns an account's billing state; a user who set it would skip every cycle up to it
        String body = "{\"accountHolderId\":\"" + holderId(EMAIL, HOLDER) + "\",\"brokerName\":\"ZERODHA\",\"dematAccountId\":\"1208160000000001\",\"openedOn\":\"2024-01-01\",\"amcFrequency\":\"ANNUALLY\",\"status\":\"ACTIVE\",\"lastBilledThrough\":\"2099-12-31\"}";

        // When
        ResponseEntity<String> response = post("/api/v1/me/charges/charge-accounts", token(EMAIL), body);

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(response.getBody()).contains("lastBilledThrough");
        assertThat(chargeAccountRepository.findByEmail(EMAIL)).isEmpty();
    }

    @Test
    void register_whenTheBodyNamesAnotherUser_answers400AndStoresNothing() {
        // Given — the token owns the email (D-855 C4a), so a body naming one is a caller's mistake, said out loud
        String body = "{\"accountHolderId\":\"" + holderId(EMAIL, HOLDER) + "\",\"brokerName\":\"ZERODHA\",\"dematAccountId\":\"1208160000000001\",\"openedOn\":\"2024-01-01\",\"amcFrequency\":\"ANNUALLY\",\"status\":\"ACTIVE\",\"email\":\"" + OTHER_EMAIL + "\"}";

        // When
        ResponseEntity<String> response = post("/api/v1/me/charges/charge-accounts", token(EMAIL), body);

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(chargeAccountRepository.findByEmail(EMAIL)).isEmpty();
        assertThat(chargeAccountRepository.findByEmail(OTHER_EMAIL)).isEmpty();
    }

    @Test
    void publishEndpoint_whenTheBodyNamesAuditMetadata_answers400AndStoresNothing() {
        // Given — the server records who published a card (W-205); a body claiming an author is refused, not ignored
        ObjectNode body = (ObjectNode) mvcMapper.readTree(mvcMapper.writeValueAsString(
                publishing(equityCard("IT_EQ_SPOOF_2026", LocalDate.of(2026, 1, 1), null, 0.0))));
        body.putObject("auditMetadata").put("createdBy", "spoof");

        // When
        ResponseEntity<String> response = post("/api/v1/admin/charges/charge-schedules", adminToken(), body.toString());

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(response.getBody()).contains("auditMetadata");
        assertThat(scheduleRepository.findByScheduleCode("IT_EQ_SPOOF_2026")).isEmpty();
    }

    // ------------------------------------------------------- Phase B — reconciliation

    /**
     * The report the phase exists to produce, over real documents in two collections. The join is
     * {@code UserChargeEntity.transactionId} to {@code TransactionEntity.id}, and a unit test that
     * stubs both repositories proves only that the stubs agree.
     */
    @Test
    void reconciliationEndpoint_reportsTheDifferenceBetweenComputedAndEntered() {
        // Given — the engine priced the trade, and the user had typed a figure of their own
        ChargeComputation computation = userChargeService.computeAndRecord(sell("txn-1", "INFY", HOLDER, TRADE_DATE));
        saveTransaction(transaction("txn-1", computation.total() - 5.00));

        // When
        ResponseEntity<String> response = get("/api/v1/me/charges/user-charges/reconciliation", token(EMAIL));

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.OK.value());
        assertThat(response.getBody())
                .contains("txn-1")
                .contains("\"delta\":5.0")
                .contains("\"comparable\":true")
                .contains("\"comparableCount\":1");
    }

    /**
     * A trade from before any card starts computes zero for a stated reason. Subtracting the entered
     * figure from that zero would report the engine as undercharging by the whole amount.
     */
    @Test
    void reconciliationEndpoint_leavesATradeItCouldNotPriceOutOfTheTotals() {
        // Given
        userChargeService.computeAndRecord(sell("txn-old", "INFY", HOLDER, LocalDate.of(2019, 4, 1)));
        saveTransaction(transaction("txn-old", 120.00));

        // When
        ResponseEntity<String> response = get("/api/v1/me/charges/user-charges/reconciliation", token(EMAIL));

        // Then
        assertThat(response.getBody())
                .contains("txn-old")
                .contains("NO_SCHEDULE")
                .contains("\"comparable\":false")
                .contains("\"comparableCount\":0")
                .contains("\"totalDelta\":0.0")
                .contains("\"unresolvedCount\":1");
    }

    @Test
    void reconciliationEndpoint_countsTradesTheEngineNeverSaw() {
        // Given — one priced, one that shadow recording never reached
        userChargeService.computeAndRecord(sell("txn-1", "INFY", HOLDER, TRADE_DATE));
        saveTransaction(transaction("txn-1", 100.00));
        saveTransaction(transaction("txn-unseen", 80.00));

        // When
        ResponseEntity<String> response = get("/api/v1/me/charges/user-charges/reconciliation", token(EMAIL));

        // Then
        assertThat(response.getBody()).contains("\"transactionsWithoutComputation\":1");
    }

    @Test
    void reconciliationRowsEndpoint_whenAPageOfOneKindIsAsked_answersItBesideTheWholeTotals() {
        // Given — one trade entered 5 rupees below the engine's figure, and one from before any card
        ChargeComputation computation = userChargeService.computeAndRecord(sell("txn-1", "INFY", HOLDER, TRADE_DATE));
        saveTransaction(transaction("txn-1", computation.total() - 5.00));
        userChargeService.computeAndRecord(sell("txn-old", "INFY", HOLDER, LocalDate.of(2019, 4, 1)));
        saveTransaction(transaction("txn-old", 120.00));

        // When
        ResponseEntity<String> rows = get("/api/v1/me/charges/user-charges/reconciliation/rows?only=DIFFERENT&size=1", token(EMAIL));
        ResponseEntity<String> totals = get("/api/v1/me/charges/user-charges/reconciliation/totals", token(EMAIL));
        ResponseEntity<String> gaps = get("/api/v1/me/charges/user-charges?gapsOnly=true", token(EMAIL));

        // Then
        assertThat(rows.getBody()).contains("txn-1").doesNotContain("txn-old").contains("\"totalElements\":1");
        assertThat(totals.getBody()).contains("\"totalDelta\":5.0").contains("\"comparableCount\":1").contains("\"unresolvedCount\":1")
                .doesNotContain("rows");
        assertThat(gaps.getBody()).contains("txn-old").doesNotContain("txn-1").contains("\"totalElements\":1");
    }

    /** W-872, W-874: an admin reads one person's comparison as that person does, a trade with no charge entered apart from the rest. */
    @Test
    void reconciliationAdminEndpoints_whenOnePersonIsNamed_answerWhatThatPersonReads() {
        // Given — one trade entered 5 rupees below the engine's figure, and one stored with no charge, as a broker's file leaves it
        haveAccounts(EMAIL);
        registerIsins("INFY");
        new JdbcTemplate(postgresDataSource).update("UPDATE portfolio.instruments SET name = 'Infosys Ltd' WHERE stock_code = 'INFY'");
        ChargeComputation computation = userChargeService.computeAndRecord(sell("txn-1", "INFY", HOLDER, TRADE_DATE));
        saveTransaction(transaction("txn-1", computation.total() - 5.00));
        userChargeService.computeAndRecord(sell("txn-imported", "INFY", HOLDER, TRADE_DATE.plusDays(1)));
        saveTransaction(transaction("txn-imported", 0));
        String mine = "/api/v1/me/charges/user-charges/reconciliation";
        String theirs = "/api/v1/admin/charges/user-charges/users/" + EMAIL + "/reconciliation";

        // When
        String totals = get(theirs + "/totals", adminToken()).getBody();
        String rows = get(theirs + "/rows", adminToken()).getBody();
        String different = get(theirs + "/rows?only=DIFFERENT&size=1", adminToken()).getBody();

        // Then
        assertThat(totals).isEqualTo(get(mine + "/totals", token(EMAIL)).getBody())
                .contains("\"totalDelta\":5.0").contains("\"comparableCount\":1").contains("\"notEnteredCount\":1").doesNotContain("rows");
        assertThat(rows).isEqualTo(get(mine + "/rows", token(EMAIL)).getBody()).contains("\"totalElements\":2").contains("\"stockName\":\"Infosys Ltd\"");
        assertThat(different).contains("txn-1").doesNotContain("txn-imported").contains("\"totalElements\":1");
    }

    @Test
    void reconciliationEndpoint_refusesAnUnauthenticatedRequest() {
        // When
        ResponseEntity<String> response = get("/api/v1/me/charges/user-charges/reconciliation", null);

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.UNAUTHORIZED.value());
    }

    // ------------------------------------------------------------------- harness

    private String token(String email) {
        return generateToken(email);
    }

    private String adminToken() {
        return generateToken(EMAIL, "SUPER_USER");
    }

    private ResponseEntity<String> get(String path, String token) {
        return exchange(path, HttpMethod.GET, token, null);
    }

    private ResponseEntity<String> post(String path, String token, Object body) {
        return exchange(path, HttpMethod.POST, token, body);
    }

    private ResponseEntity<String> exchange(String path, HttpMethod method, String token, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            headers.setBearerAuth(token);
        }

        return exchange(
                URI.create(serverUrl + path),
                method, new HttpEntity<>(body, headers), String.class);
    }

    // ------------------------------------------------------------------ fixtures

    private ChargeContext sell(String transactionId, String stockCode, String holder, LocalDate date) {
        return sellFor(EMAIL, transactionId, stockCode, holder, date);
    }

    private ChargeContext sellFor(String email, String transactionId, String stockCode,
                                         String holder, LocalDate date) {
        Map<AmountBasis, Double> baseAmounts = new EnumMap<>(AmountBasis.class);
        baseAmounts.put(AmountBasis.TURNOVER, 1_00_000.00);

        return new ChargeContext(email, transactionId, "ord-" + transactionId, stockCode, holderId(email, holder),
                BrokerName.ZERODHA, AssetType.EQUITY, TradeSegment.DELIVERY, "NSE", null,
                ChargeEvent.SELL, date, null, 100, 1000, 1, baseAmounts, List.of(), new HashMap<>());
    }

    /**
     * A cut-down equity card: brokerage, securities transaction tax, the depository charge and the
     * tax over the taxable two of them. Enough to exercise every basis that matters here without
     * the arithmetic needing a calculator to check.
     */
    private static ChargeScheduleEntity equityCard(String code, LocalDate from, LocalDate to, double brokerage) {
        ChargeScheduleEntity schedule = new ChargeScheduleEntity();
        schedule.setScheduleCode(code);
        schedule.setBrokerName(BrokerName.ZERODHA);
        schedule.setAssetType(AssetType.EQUITY);
        schedule.setSegment(TradeSegment.DELIVERY);
        schedule.setStartDate(from);
        schedule.setEndDate(to);
        schedule.setStatus(EntityStatus.ACTIVE);
        schedule.setSourceUrl("https://example.test/charges");

        ChargeRule brokerageRule = flatRule("BROKERAGE", ChargeCategory.BROKERAGE, brokerage, 10);

        ChargeRule stt = new ChargeRule();
        stt.setCode("STT");
        stt.setDisplayName("Securities Transaction Tax");
        stt.setCategory(ChargeCategory.STATUTORY);
        stt.setBasis(ChargeBasis.TURNOVER);
        stt.setAmountBasis(AmountBasis.TURNOVER);
        stt.setSide(ChargeSide.BOTH);
        stt.setEvents(Set.of(ChargeEvent.BUY, ChargeEvent.SELL));
        stt.setRate(0.1);
        stt.setRounding(RoundingPolicy.HALF_UP_0);
        stt.setTaxable(false);
        stt.setActive(true);
        stt.setOrder(20);

        ChargeRule dp = new ChargeRule();
        dp.setCode("DP");
        dp.setDisplayName("Depository participant charges");
        dp.setCategory(ChargeCategory.DEPOSITORY);
        dp.setBasis(ChargeBasis.SCOPED_FLAT);
        dp.setSide(ChargeSide.SELL);
        dp.setEvents(Set.of(ChargeEvent.SELL));
        dp.setFlatAmount(13.5);
        dp.setDedupeScope(DedupeScope.PER_SCRIP_PER_DAY);
        dp.setRounding(RoundingPolicy.HALF_UP_2);
        dp.setTaxable(true);
        dp.setActive(true);
        dp.setOrder(70);

        ChargeRule gst = new ChargeRule();
        gst.setCode("GST");
        gst.setDisplayName("Goods and Services Tax");
        gst.setCategory(ChargeCategory.TAX);
        gst.setBasis(ChargeBasis.DERIVED);
        gst.setSide(ChargeSide.BOTH);
        gst.setEvents(Set.of(ChargeEvent.BUY, ChargeEvent.SELL));
        gst.setRate(18.0);
        gst.setBaseCodes(List.of("BROKERAGE", "DP"));
        gst.setRounding(RoundingPolicy.HALF_UP_2);
        gst.setTaxable(false);
        gst.setActive(true);
        gst.setOrder(100);

        schedule.setRules(new ArrayList<>(List.of(brokerageRule, stt, dp, gst)));
        return schedule;
    }

    /** The shipped mutual fund card's shape: it expects a profile, and taxes equity-oriented ones. */
    private static ChargeScheduleEntity mutualFundCard() {
        ChargeScheduleEntity schedule = new ChargeScheduleEntity();
        schedule.setScheduleCode("IT_MF_2025");
        schedule.setBrokerName(BrokerName.ZERODHA);
        schedule.setAssetType(AssetType.MUTUAL_FUND);
        schedule.setStartDate(LocalDate.of(2025, 1, 1));
        schedule.setStatus(EntityStatus.ACTIVE);
        schedule.setSourceUrl("https://example.test/charges");
        schedule.setRequiresInstrumentProfile(true);

        ChargeRule stt = new ChargeRule();
        stt.setCode("STT");
        stt.setDisplayName("Securities Transaction Tax");
        stt.setCategory(ChargeCategory.STATUTORY);
        stt.setBasis(ChargeBasis.TURNOVER);
        stt.setAmountBasis(AmountBasis.TURNOVER);
        stt.setSide(ChargeSide.SELL);
        stt.setEvents(Set.of(ChargeEvent.SELL));
        stt.setEligibility("#equityOriented == true");
        stt.setRate(0.001);
        stt.setRounding(RoundingPolicy.HALF_UP_0);
        stt.setTaxable(false);
        stt.setActive(true);
        stt.setOrder(20);

        schedule.setRules(new ArrayList<>(List.of(stt)));
        return schedule;
    }

    /** An exit load tapering to nil after a year, which is the shipped flexi-cap profile's shape. */
    private static ChargeInstrumentEntity gradedExitLoadProfile() {
        ChargeInstrumentEntity profile = new ChargeInstrumentEntity();
        profile.setStockCode("PARAGPARIKHFLEXICAP");
        profile.setAssetType(AssetType.MUTUAL_FUND);
        profile.setFundCategory(FundCategory.EQUITY);
        profile.setEquityOriented(true);
        profile.setPlanType(PlanType.DIRECT);
        profile.setStartDate(LocalDate.of(2025, 1, 1));
        profile.setStatus(EntityStatus.ACTIVE);
        profile.setSourceUrl("https://example.test/scheme");

        ChargeRule exitLoad = new ChargeRule();
        exitLoad.setCode("EXIT_LOAD");
        exitLoad.setDisplayName("Exit load");
        exitLoad.setCategory(ChargeCategory.FUND);
        exitLoad.setBasis(ChargeBasis.SLAB);
        exitLoad.setSlabBandBasis(SlabBandBasis.HOLDING_DAYS);
        exitLoad.setAmountBasis(AmountBasis.TURNOVER);
        exitLoad.setSide(ChargeSide.SELL);
        exitLoad.setEvents(Set.of(ChargeEvent.SELL));
        exitLoad.setPerLot(true);
        exitLoad.setSlabs(List.of(new ChargeSlab(0.0, 365.0, 1.0, null),
                new ChargeSlab(365.0, null, 0.0, null)));
        exitLoad.setRounding(RoundingPolicy.HALF_UP_2);
        exitLoad.setTaxable(false);
        exitLoad.setActive(true);
        exitLoad.setOrder(15);

        profile.setRules(new ArrayList<>(List.of(exitLoad)));
        return profile;
    }

    private ChargeContext redemption(List<LotSlice> lots) {
        Map<AmountBasis, Double> baseAmounts = new EnumMap<>(AmountBasis.class);
        baseAmounts.put(AmountBasis.TURNOVER, 1_00_000.00);

        return new ChargeContext(EMAIL, "txn-mf", "ord-mf", "PARAGPARIKHFLEXICAP", holderId(EMAIL, HOLDER),
                BrokerName.ZERODHA, AssetType.MUTUAL_FUND, null, null, null,
                ChargeEvent.SELL, TRADE_DATE, null, 1000, 100, 1, baseAmounts, lots, new HashMap<>());
    }

    private static ChargeScheduleEntity amcCard() {
        ChargeScheduleEntity schedule = new ChargeScheduleEntity();
        schedule.setScheduleCode("IT_AMC_2025");
        schedule.setBrokerName(BrokerName.ZERODHA);
        schedule.setStartDate(LocalDate.of(2025, 1, 1));
        schedule.setStatus(EntityStatus.ACTIVE);
        schedule.setSourceUrl("https://example.test/charges");

        ChargeRule amc = flatRule("AMC", ChargeCategory.SUBSCRIPTION, 300.00, 10);
        amc.setEvents(Set.of(ChargeEvent.AMC_CYCLE));

        ChargeRule gst = new ChargeRule();
        gst.setCode("GST");
        gst.setDisplayName("Goods and Services Tax");
        gst.setCategory(ChargeCategory.TAX);
        gst.setBasis(ChargeBasis.DERIVED);
        gst.setSide(ChargeSide.BOTH);
        gst.setEvents(Set.of(ChargeEvent.AMC_CYCLE));
        gst.setRate(18.0);
        gst.setBaseCodes(List.of("AMC"));
        gst.setRounding(RoundingPolicy.HALF_UP_2);
        gst.setTaxable(false);
        gst.setActive(true);
        gst.setOrder(100);

        schedule.setRules(new ArrayList<>(List.of(amc, gst)));
        return schedule;
    }

    private static ChargeRule flatRule(String code, ChargeCategory category, double amount, int order) {
        ChargeRule rule = new ChargeRule();
        rule.setCode(code);
        rule.setDisplayName(code);
        rule.setCategory(category);
        rule.setBasis(ChargeBasis.FLAT);
        rule.setSide(ChargeSide.BOTH);
        rule.setEvents(Set.of(ChargeEvent.BUY, ChargeEvent.SELL));
        rule.setFlatAmount(amount);
        rule.setRounding(RoundingPolicy.HALF_UP_2);
        rule.setTaxable(true);
        rule.setActive(true);
        rule.setOrder(order);
        return rule;
    }

    private TransactionEntity transaction(String id, double enteredCharges) {
        TransactionEntity transaction = new TransactionEntity();
        transaction.setId(id);
        transaction.setEmail(EMAIL);
        transaction.setStockCode("INFY");
        transaction.setBrokerName(BrokerName.ZERODHA);
        transaction.setAccountHolderId(holderId(EMAIL, HOLDER));
        transaction.setTransactionDate(TRADE_DATE);
        transaction.setBrokerCharges(enteredCharges);
        return transaction;
    }

    private TransactionEntity trade(String id, TransactionType type, double quantity,
                                           double price, LocalDate date, double enteredCharges) {
        TransactionEntity transaction = new TransactionEntity();
        transaction.setId(id);
        transaction.setEmail(EMAIL);
        transaction.setStockCode("INFY");
        transaction.setExchangeName("NSE");
        transaction.setBrokerName(BrokerName.ZERODHA);
        transaction.setAccountHolderId(holderId(EMAIL, HOLDER));
        transaction.setAssetType(AssetType.EQUITY);
        transaction.setTransactionType(type);
        transaction.setQuantity(quantity);
        transaction.setPrice(price);
        transaction.setTransactionDate(date);
        transaction.setBrokerCharges(enteredCharges);
        return transaction;
    }

    private ChargeAccountEntity account() {
        ChargeAccountEntity account = new ChargeAccountEntity();
        account.setEmail(EMAIL);
        account.setAccountHolderId(holderId(EMAIL, HOLDER));
        account.setBrokerName(BrokerName.ZERODHA);
        account.setDematAccountId("1208160000000001");
        account.setOpenedOn(LocalDate.of(2024, 1, 1));
        account.setAmcFrequency(AmcChargeFrequency.ANNUALLY);
        account.setStatus(EntityStatus.ACTIVE);
        return account;
    }

    /** What an admin sends to publish {@code card}. */
    private static ChargeScheduleRequest publishing(ChargeScheduleEntity card) {
        return new ChargeScheduleRequest(card.getScheduleCode(), card.getBrokerName(), card.getAssetType(), card.getSegment(),
                card.getExchange(), card.getPlanCode(), card.getInstrumentKind(), card.getStartDate(), card.getEndDate(), card.getStatus(),
                card.isRequiresInstrumentProfile(), card.getRules(), card.getSourceUrl(), card.getVerifiedOn());
    }
}
