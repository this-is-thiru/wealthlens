package com.thiru.wealthlens.portfolio.charges.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.charges.dto.RateCardClash;
import com.thiru.wealthlens.portfolio.charges.dto.RateCardRefusal;
import com.thiru.wealthlens.portfolio.charges.dto.RateCardRefusal.Reason;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.portfolio.charges.dto.enums.SlabBandBasis;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeInstrumentDrift;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeScheduleDrift;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeSeedReport;
import com.thiru.wealthlens.portfolio.charges.engine.ChargeFormulaEvaluator;
import com.thiru.wealthlens.portfolio.charges.engine.ChargeInstrumentResolver;
import com.thiru.wealthlens.portfolio.charges.engine.ChargeScheduleResolver;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeCatalogueEntity;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeInstrumentEntity;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeRule;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeScheduleEntity;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeCatalogueRepository;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeInstrumentRepository;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeScheduleRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.shared.dto.enums.EntityStatus;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.testsupport.LogCapture;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.context.ApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * The rate cards this application ships with.
 *
 * <p>The highest-value test in the plan, because a rate-card typo is the most likely future defect
 * and the least visible in review — a wrong digit in a JSON file looks exactly like a right one.
 * These run against the real files on the classpath, so a bad card fails the build rather than a
 * quarter of transactions.
 *
 * <p>Seeded rates are placeholders (ADR-18). {@code verifiedOn} is deliberately null on every card
 * until a human compares it against the broker's published page, and the test asserts that state
 * rather than pretending otherwise — see {@code everyCardSaysWhereItsRatesCameFrom}.
 */
class ChargeSeederServiceTest {

    /** Every card but BSE's. */
    private static final List<String> CARDS_OF_NO_EXCHANGE = List.of(
            "ZERODHA_EQ_DELIVERY_2024_06",
            "ZERODHA_EQ_DELIVERY_2024_10",
            "ZERODHA_EQ_DELIVERY_2025_04",
            "ZERODHA_EQ_DELIVERY_2026_03",
            "ZERODHA_EQ_DELIVERY_2026_06",
            "ZERODHA_EQ_INTRADAY_2025_04",
            "ZERODHA_EQ_INTRADAY_2026_03",
            "ZERODHA_MF_2023_04",
            "ZERODHA_MF_2025_04",
            "ZERODHA_MAINTENANCE_2025_04",
            "UPSTOX_EQ_DELIVERY_2023_01",
            "UPSTOX_EQ_DELIVERY_2023_04",
            "UPSTOX_EQ_DELIVERY_2024_04",
            "UPSTOX_EQ_DELIVERY_2024_10",
            "UPSTOX_EQ_DELIVERY_2024_11",
            "UPSTOX_EQ_DELIVERY_2025_03",
            "UPSTOX_EQ_DELIVERY_2025_04",
            "UPSTOX_EQ_DELIVERY_2026_03",
            "FYERS_EQ_DELIVERY_2023_04",
            "FYERS_EQ_DELIVERY_2024_04",
            "FYERS_EQ_DELIVERY_2024_10",
            "FYERS_EQ_DELIVERY_2025_04",
            "FYERS_EQ_DELIVERY_2025_06",
            "FYERS_EQ_DELIVERY_2026_03",
            "UPSTOX_EQ_INTRADAY_2025_04",
            "UPSTOX_EQ_INTRADAY_2026_03",
            "FYERS_EQ_INTRADAY_2023_04",
            "FYERS_EQ_INTRADAY_2024_04",
            "FYERS_EQ_INTRADAY_2024_10",
            "FYERS_EQ_INTRADAY_2025_04",
            "FYERS_EQ_INTRADAY_2026_03",
            "UPSTOX_MF_2023_04",
            "UPSTOX_MF_2025_04",
            "FYERS_MF_2025_04",
            "UPSTOX_MAINTENANCE_2025_04",
            "FYERS_MAINTENANCE_2025_04",
            "ZERODHA_EQ_FUTURES_2025_04",
            "ZERODHA_EQ_FUTURES_2026_03",
            "ZERODHA_EQ_OPTIONS_2025_04",
            "ZERODHA_EQ_OPTIONS_2026_03",
            "UPSTOX_EQ_FUTURES_2025_04",
            "UPSTOX_EQ_FUTURES_2026_03",
            "UPSTOX_EQ_OPTIONS_2025_04",
            "UPSTOX_EQ_OPTIONS_2026_03",
            "FYERS_EQ_FUTURES_2025_04",
            "FYERS_EQ_FUTURES_2026_03",
            "FYERS_EQ_OPTIONS_2025_04",
            "FYERS_EQ_OPTIONS_2026_03",
            "STATUTORY_EQ_DELIVERY_2023_01",
            "STATUTORY_EQ_DELIVERY_2023_04",
            "STATUTORY_EQ_INTRADAY_2023_04",
            "STATUTORY_EQ_DELIVERY_2025_04",
            "STATUTORY_EQ_INTRADAY_2025_04",
            "STATUTORY_ETF_DELIVERY_2023_01",
            "STATUTORY_ETF_DELIVERY_2023_04",
            "STATUTORY_ETF_INTRADAY_2023_04",
            "STATUTORY_ETF_DELIVERY_2025_04",
            "STATUTORY_ETF_INTRADAY_2025_04",
            "STATUTORY_MF_2023_04",
            "STATUTORY_MF_2025_04",
            "STATUTORY_ACCOUNT_2025_04",
            "STATUTORY_EQ_FUTURES_2025_04",
            "STATUTORY_EQ_FUTURES_2026_03",
            "STATUTORY_EQ_OPTIONS_2025_04",
            "STATUTORY_EQ_OPTIONS_2026_03");

    /** One entry a file; a scheme that changed its load ships one file for each version (W-303c). */
    private static final List<String> SHIPPED_PROFILES = List.of(
            "HDFCLIQUID", "HDFCFOCUSED", "PARAGPARIKHFLEXICAP", "AXISSMALLCAP", "AXISNIFTYEVAUTO", "BANDHANARBITRAGE",
            "BANDHANNIFTYBANK", "BANKOFINDIASMALLCAP", "DSPHEALTHCARE", "DSPHEALTHCARE", "EDELWEISSNIFTY50",
            "EDELWEISSNIFTYSMALLCAP250",
            "ICICIPRUENERGY", "ICICIPRUFMCG", "ICICIPRUNIFTY50", "ICICIPRUNIFTY50", "ICICIPRUNIFTYBANK", "ICICIPRUNIFTYIT",
            "ICICIPRUNIFTYIT", "ICICIPRUNIFTYPHARMA",
            "ICICIPRUAGGRESSIVEHYBRIDFOF", "MIRAEGREATCONSUMER", "MIRAEGREATCONSUMER", "MOTILALNIFTYDEFENCE",
            "NAVINIFTYBANK", "NAVINIFTYBANK", "NAVINIFTYMIDCAP150", "NIPPONNIFTYMIDCAP150", "NIPPONNIFTYMIDCAP150", "QUANTHEALTHCARE", "QUANTSMALLCAP",
            "QUANTSMALLCAP", "QUANTELSS", "UTINIFTYPRIVATEBANK", "ZERODHAELSSLARGEMIDCAP250");

    private static final String AUDITOR = "ops@wealthlens.test";

    private ChargeCatalogueRepository chargeCatalogueRepository;
    private ChargeScheduleRepository chargeScheduleRepository;
    private ChargeScheduleResolver chargeScheduleResolver;
    private ChargeInstrumentRepository chargeInstrumentRepository;
    private ChargeInstrumentResolver chargeInstrumentResolver;
    private ChargeSeederService seeder;

    @BeforeEach
    void setUp() {
        chargeCatalogueRepository = mock(ChargeCatalogueRepository.class);
        chargeScheduleRepository = mock(ChargeScheduleRepository.class);
        chargeScheduleResolver = mock(ChargeScheduleResolver.class);
        chargeInstrumentRepository = mock(ChargeInstrumentRepository.class);
        chargeInstrumentResolver = mock(ChargeInstrumentResolver.class);

        // Nothing seeded yet, and the catalogue answers with whatever the seeder just wrote to it.
        when(chargeCatalogueRepository.findByCode(anyString())).thenReturn(Optional.empty());
        when(chargeScheduleRepository.findByScheduleCode(anyString())).thenReturn(Optional.empty());
        when(chargeInstrumentRepository.findByStockCodeAndStartDate(anyString(), any()))
                .thenReturn(Optional.empty());
        when(chargeCatalogueRepository.findByStatus(EntityStatus.ACTIVE))
                .thenAnswer(call -> seededCatalogue());

        seeder = seederWith(new GenericApplicationContext());
    }

    @Test
    void seed_parsesAndAcceptsEveryShippedCard() {
        // Given / When / Then — parsing and validation both happen inside seed()
        assertThatCode(() -> seeder.seed(AUDITOR)).doesNotThrowAnyException();
        assertThat(seededSchedules()).isNotEmpty();
    }

    @Test
    void seed_whenACardNamesAnExchange_shipsExactlyTheBseCards() {
        // Given — BSE's charge differs from NSE's, so its trades have cards of their own (W-208)
        seeder.seed(AUDITOR);

        // When / Then
        assertThat(seededSchedules()).filteredOn(schedule -> schedule.getExchange() != null)
                .allSatisfy(schedule -> assertThat(schedule.getExchange()).isEqualTo("BSE"))
                .extracting(ChargeScheduleEntity::getScheduleCode)
                .containsExactlyInAnyOrder(
                        "ZERODHA_BSE_EQ_DELIVERY_2024_06",
                        "ZERODHA_BSE_EQ_DELIVERY_2025_04",
                        "ZERODHA_BSE_EQ_DELIVERY_2026_06",
                        "ZERODHA_BSE_EQ_DELIVERY_2027_01",
                        "ZERODHA_BSE_EQ_INTRADAY_2025_04",
                        "ZERODHA_BSE_EQ_INTRADAY_2027_01",
                        "UPSTOX_BSE_EQ_DELIVERY_2023_01",
                        "UPSTOX_BSE_EQ_DELIVERY_2024_11",
                        "UPSTOX_BSE_EQ_DELIVERY_2025_03",
                        "UPSTOX_BSE_EQ_DELIVERY_2025_04",
                        "UPSTOX_BSE_EQ_DELIVERY_2027_01",
                        "UPSTOX_BSE_EQ_INTRADAY_2025_04",
                        "UPSTOX_BSE_EQ_INTRADAY_2027_01",
                        "FYERS_BSE_EQ_DELIVERY_2023_04",
                        "FYERS_BSE_EQ_DELIVERY_2024_10",
                        "FYERS_BSE_EQ_DELIVERY_2025_04",
                        "FYERS_BSE_EQ_DELIVERY_2025_06",
                        "FYERS_BSE_EQ_DELIVERY_2027_01",
                        "FYERS_BSE_EQ_INTRADAY_2023_04",
                        "FYERS_BSE_EQ_INTRADAY_2025_04",
                        "FYERS_BSE_EQ_INTRADAY_2027_01");
    }

    @Test
    void seed_shipsExactlyTheCardsThisApplicationClaimsTo() {
        // Given — every loop-based assertion below is vacuous on an empty list, so what actually
        // got seeded is pinned first
        seeder.seed(AUDITOR);

        // When / Then
        assertThat(seededSchedules()).filteredOn(schedule -> schedule.getExchange() == null)
                .extracting(ChargeScheduleEntity::getScheduleCode)
                .containsExactlyInAnyOrderElementsOf(CARDS_OF_NO_EXCHANGE);
        assertThat(seededCatalogue()).hasSize(13);
    }

    @Test
    void seed_writesTheCatalogueBeforeTheCardsThatDependOnIt() {
        // Given — the validator rejects any rule code absent from the catalogue, so seeding a card
        // first would fail against an empty one
        seeder.seed(AUDITOR);

        // Then
        assertThat(seededCatalogue()).isNotEmpty();
        assertThat(seededSchedules()).isNotEmpty();
    }

    @Test
    void everyRuleCodeIsInTheCatalogue() {
        // Given
        seeder.seed(AUDITOR);
        List<String> catalogue = seededCatalogue().stream().map(ChargeCatalogueEntity::getCode).toList();
        assertThat(seededSchedules()).isNotEmpty();

        // When / Then
        for (ChargeScheduleEntity schedule : seededSchedules()) {
            assertThat(schedule.getRules()).extracting(ChargeRule::getCode)
                    .as("codes in %s", schedule.getScheduleCode())
                    .isSubsetOf(catalogue);
        }
    }

    @Test
    void noTwoShippedCardsCoverTheSameScopeAtTheSameTime() {
        // Given — two cards a trade cannot choose between is a resolver error at trade time, and
        // this is where it should surface instead
        seeder.seed(AUDITOR);
        List<ChargeScheduleEntity> schedules = seededSchedules();
        assertThat(schedules).hasSizeGreaterThan(1);

        // When / Then
        for (int i = 0; i < schedules.size(); i++) {
            for (int j = i + 1; j < schedules.size(); j++) {
                ChargeScheduleEntity left = schedules.get(i);
                ChargeScheduleEntity right = schedules.get(j);
                assertThat(sameScope(left, right) && overlapInTime(left, right))
                        .as("%s and %s cover the same scope over the same dates",
                                left.getScheduleCode(), right.getScheduleCode())
                        .isFalse();
            }
        }
    }

    @Test
    void atMostOneShippedCardPerBrokerIsUnscoped() {
        // Given — an unscoped card matches every dimension of every trade, so it is the fallback
        // wherever no specific card exists. Two of them for one broker are indistinguishable.
        seeder.seed(AUDITOR);

        // When / Then
        assertThat(seededSchedules()).isNotEmpty();
        assertThat(seededSchedules().stream()
                .filter(schedule -> schedule.getAssetType() == null
                        && schedule.getSegment() == null
                        && schedule.getExchange() == null
                        && schedule.getPlanCode() == null)
                .map(ChargeScheduleEntity::getBrokerName)
                .toList())
                .doesNotHaveDuplicates();
    }

    @Test
    void theMaintenanceCardLeavesEveryTradeDimensionUnset() {
        // Given — an annual maintenance cycle names no scrip, no quantity and no asset type, so a
        // card declaring any of those dimensions is disqualified by the resolver and the cycle bills
        // nothing. The card has to be unscoped to be resolvable at all.
        seeder.seed(AUDITOR);

        // When
        ChargeScheduleEntity maintenance = seededSchedules().stream()
                .filter(schedule -> "ZERODHA_MAINTENANCE_2025_04".equals(schedule.getScheduleCode()))
                .findFirst()
                .orElseThrow();

        // Then
        assertThat(maintenance.getAssetType()).isNull();
        assertThat(maintenance.getSegment()).isNull();
        assertThat(maintenance.getExchange()).isNull();
        assertThat(maintenance.getPlanCode()).isNull();
    }

    @Test
    void theMaintenanceCardChargesOnlyOnAnAmcCycle() {
        // Given — it is the broker's unscoped card, so it is the fallback for every trade of that
        // broker in an asset type no specific card covers. A rule of its own reaching BUY or SELL
        // would price those trades as maintenance.
        seeder.seed(AUDITOR);

        // When
        ChargeScheduleEntity maintenance = seededSchedules().stream()
                .filter(schedule -> "ZERODHA_MAINTENANCE_2025_04".equals(schedule.getScheduleCode()))
                .findFirst()
                .orElseThrow();

        // Then
        assertThat(maintenance.getRules()).isNotEmpty().allSatisfy(rule ->
                assertThat(rule.getEvents()).as("events of %s", rule.getCode())
                        .containsExactly(ChargeEvent.AMC_CYCLE));
    }

    @Test
    void seed_handsEveryRowToTheStoreWithSomethingAuditingCanFill() {
        // Given — Spring Data's auditing populates an AuditMetadata; it does not create one. A card
        // Jackson built through @AllArgsConstructor carries null there, because Jackson 3's
        // constructor detector prefers the visible all-args constructor even over a no-arg one, so
        // the field initialiser never runs. Seeded cards were saved with no audit metadata at all
        // while every normally-built entity in this application records who wrote it.
        //
        // Who and when is Spring's job and is asserted against a real database in
        // ChargesIntegrationTest. What this pins is the precondition it needs.
        seeder.seed(AUDITOR);

        // When / Then
        assertThat(seededSchedules()).isNotEmpty().allSatisfy(schedule ->
                assertThat(schedule.getAuditMetadata())
                        .as("audit metadata of %s", schedule.getScheduleCode()).isNotNull());
        assertThat(seededProfiles()).isNotEmpty().allSatisfy(profile ->
                assertThat(profile.getAuditMetadata()).isNotNull());
        assertThat(seededCatalogue()).isNotEmpty().allSatisfy(entry ->
                assertThat(entry.getAuditMetadata()).isNotNull());
    }

    @Test
    void seed_reportsWhatItWrote() {
        // Given / When — "run it and see" is not an answer for something that writes the rate cards
        // every user is charged against
        ChargeSeedReport report = seeder.seed(AUDITOR);

        // Then
        assertThat(report.seededBy()).isEqualTo(AUDITOR);
        assertThat(report.catalogueCreated()).hasSize(13);
        assertThat(report.schedulesCreated()).hasSize(86);
        assertThat(report.instrumentsCreated()).containsExactlyInAnyOrderElementsOf(SHIPPED_PROFILES);
        assertThat(report.schedulesSkipped()).isEmpty();
        assertThat(report.wroteNothing()).isFalse();
    }

    @Test
    void seed_whenEverythingIsAlreadyOnFile_reportsThatItWroteNothing() {
        // Given — the second run of a deployment checklist, which must be boring
        when(chargeCatalogueRepository.findByCode(anyString())).thenAnswer(invocation -> {
            ChargeCatalogueEntity stored = new ChargeCatalogueEntity();
            stored.setCode(invocation.getArgument(0));
            return Optional.of(stored);
        });
        when(chargeScheduleRepository.findByScheduleCode(anyString()))
                .thenAnswer(call -> shipped(call.getArgument(0)));
        cardsOnFile(_ -> { });
        when(chargeInstrumentRepository.findByStockCodeAndStartDate(anyString(), any()))
                .thenReturn(Optional.of(new ChargeInstrumentEntity()));

        // When
        ChargeSeedReport report = seeder.seed(AUDITOR);

        // Then
        assertThat(report.wroteNothing()).isTrue();
        assertThat(report.schedulesSkipped()).hasSize(86);
        assertThat(report.drift()).isEmpty();
    }

    // ---------------------------------------------------------------- drift

    @Test
    void findDrift_whenTheDatabaseMatchesTheShippedFiles_reportsNothing() {
        // Given — the ordinary state. Every shipped card is on file exactly as shipped.
        cardsOnFile(_ -> { });

        // When / Then
        assertThat(seeder.findDrift()).isEmpty();
    }

    @Test
    void findDrift_whenACardOnFileDiffersFromTheShippedFile_namesTheCardAndTheFields() {
        // Given — the failure this exists for. The seeder is idempotent by scheduleCode, so a card
        // already on file is skipped however far it has drifted from the file that ships beside it:
        // silently, for ever, with the repository and the database disagreeing about what every
        // user is charged. Skipping is right — an operator's correction must survive a restart —
        // but doing it without saying so is not.
        cardsOnFile(card -> {
            if ("ZERODHA_EQ_DELIVERY_2025_04".equals(card.getScheduleCode())) {
                card.getRules().stream()
                        .filter(rule -> "DP".equals(rule.getCode()))
                        .forEach(rule -> rule.setFlatAmount(99.0));
                card.setVerifiedOn(null);
            }
        });

        // When
        List<ChargeScheduleDrift> drift = seeder.findDrift();

        // Then
        assertThat(drift).singleElement().satisfies(d -> {
            assertThat(d.scheduleCode()).isEqualTo("ZERODHA_EQ_DELIVERY_2025_04");
            assertThat(d.differingFields()).contains("rules", "verifiedOn");
        });
    }

    @Test
    void findDrift_whenAShippedCardIsNotOnFileAtAll_reportsItAsAbsent() {
        // Given — a card that a deployment has not applied yet, which is a different problem from a
        // card that was applied and then changed, and needs a different fix
        when(chargeScheduleRepository.findAll()).thenReturn(List.of());

        // When
        List<ChargeScheduleDrift> drift = seeder.findDrift();

        // Then
        assertThat(drift).isNotEmpty().allSatisfy(d ->
                assertThat(d.differingFields()).containsExactly("absent from the database"));
    }

    @Test
    void findDrift_ignoresTheFieldsTheDatabaseOwns() {
        // Given — a card read back from the database carries audit metadata that no shipped file has:
        // who wrote it and when. Comparing those would report every single card as drifted, and a
        // report that is never empty is one nobody reads.
        //
        // The id is not enough to prove this. It is @JsonIgnore'd on the entity, so it never reaches
        // the comparison whatever this method does — which is exactly what mutation testing said
        // when deleting the exclusion left every test green.
        cardsOnFile(card -> {
            card.setId("database-generated-id");
            stampAuditMetadata(card);
        });

        // When / Then
        assertThat(seeder.findDrift()).isEmpty();
    }

    @Test
    void applyShipped_whenTheStoredCardDrifted_rewritesItFromTheFileAndKeepsItsIdentity() {
        // Given — the stored card's source moved; its id and author are the database's
        ChargeScheduleEntity stored = shipped("ZERODHA_EQ_DELIVERY_2025_04").orElseThrow();
        stored.setSourceUrl("https://someone-edited-this.test");
        stored.setId("database-generated-id");
        stampAuditMetadata(stored);
        when(chargeScheduleRepository.findByScheduleCode("ZERODHA_EQ_DELIVERY_2025_04")).thenReturn(Optional.of(stored));
        when(chargeScheduleRepository.findAll()).thenReturn(List.of(stored));
        ChargeSeederService applier = seederWith(mock(ChargeScheduleValidator.class));

        // When
        ChargeScheduleDrift applied = applier.applyShipped("ZERODHA_EQ_DELIVERY_2025_04");

        // Then — the one field changed, the file's value stored, the identity kept, the cache cleared
        assertThat(applied.differingFields()).containsExactly("sourceUrl");
        assertThat(applied.differences()).singleElement().satisfies(difference -> {
            assertThat(difference.stored().asString()).isEqualTo("https://someone-edited-this.test");
            assertThat(difference.shipped().asString()).isEqualTo("https://zerodha.com/charges");
        });
        assertThat(applied.fileName()).isEqualTo("zerodha-equity-delivery-2025-04-01.json");
        assertThat(stored.getSourceUrl()).isEqualTo("https://zerodha.com/charges");
        assertThat(stored.getId()).isEqualTo("database-generated-id");
        assertThat(stored.getAuditMetadata().getCreatedBy()).isEqualTo("seeder");
        verify(chargeScheduleRepository).save(stored);
        verify(chargeScheduleResolver).evictAll();
    }

    @Test
    void applyShipped_whenTheStoredCardMatches_changesNothing() {
        // Given
        ChargeScheduleEntity stored = shipped("ZERODHA_EQ_DELIVERY_2025_04").orElseThrow();
        when(chargeScheduleRepository.findByScheduleCode("ZERODHA_EQ_DELIVERY_2025_04")).thenReturn(Optional.of(stored));

        // When
        ChargeScheduleDrift applied = seeder.applyShipped("ZERODHA_EQ_DELIVERY_2025_04");

        // Then
        assertThat(applied.differingFields()).isEmpty();
        verify(chargeScheduleRepository, never()).save(any());
        verify(chargeScheduleResolver, never()).evictAll();
    }

    @Test
    void applyShipped_whenNoShippedFileHasTheCode_isRefusedByName() {
        // When / Then
        assertThatThrownBy(() -> seeder.applyShipped("NOT_SHIPPED"))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("No shipped rate card has the code NOT_SHIPPED");
    }

    @Test
    void applyShipped_whenTheCardIsNotOnFile_pointsAtTheSeed() {
        // When / Then — setUp stores nothing
        assertThatThrownBy(() -> seeder.applyShipped("ZERODHA_EQ_DELIVERY_2025_04"))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Rate card ZERODHA_EQ_DELIVERY_2025_04 is not on file; POST /api/v1/admin/charges/seed writes it");
    }

    @Test
    void applyShipped_whenTheShippedCardIsInvalid_failsNamingTheFileAndWritesNothing() {
        // Given
        ChargeScheduleEntity stored = shipped("ZERODHA_EQ_DELIVERY_2025_04").orElseThrow();
        stored.setSourceUrl("https://someone-edited-this.test");
        when(chargeScheduleRepository.findByScheduleCode("ZERODHA_EQ_DELIVERY_2025_04")).thenReturn(Optional.of(stored));
        ChargeScheduleValidator validator = mock(ChargeScheduleValidator.class);
        Mockito.doThrow(new BadRequestException("rule DP declares no amount")).when(validator).validate(any(ChargeScheduleEntity.class));

        // When / Then
        assertThatThrownBy(() -> seederWith(validator).applyShipped("ZERODHA_EQ_DELIVERY_2025_04"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Shipped charge rate card zerodha-equity-delivery-2025-04-01.json is invalid: rule DP declares no amount");
        verify(chargeScheduleRepository, never()).save(any());
    }

    @Test
    void applyShipped_whenTheResultWouldOverlapAStoredCard_isRefusedAndWritesNothing() {
        // Given — the stored 2026-03 card ends 2026-04-30 and its stored successor starts 2026-05-01; the file's end,
        // 2026-06-18, would overlap the successor
        ChargeScheduleEntity stored = shipped("ZERODHA_EQ_DELIVERY_2026_03").orElseThrow();
        stored.setEndDate(LocalDate.of(2026, 4, 30));
        ChargeScheduleEntity successor = shipped("ZERODHA_EQ_DELIVERY_2026_06").orElseThrow();
        successor.setStartDate(LocalDate.of(2026, 5, 1));
        when(chargeScheduleRepository.findByScheduleCode("ZERODHA_EQ_DELIVERY_2026_03")).thenReturn(Optional.of(stored));
        when(chargeScheduleRepository.findAll()).thenReturn(List.of(stored, successor));

        // When / Then
        assertThatThrownBy(() -> seederWith(mock(ChargeScheduleValidator.class)).applyShipped("ZERODHA_EQ_DELIVERY_2026_03"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("ZERODHA_EQ_DELIVERY_2026_03 and ZERODHA_EQ_DELIVERY_2026_06");
        assertThat(stored.getEndDate()).isEqualTo(LocalDate.of(2026, 4, 30));
        verify(chargeScheduleRepository, never()).save(any());
    }

    @Test
    void applyShipped_whenAnOverlapIsAlreadyStored_stillAppliesAChangeThatAddsNone() {
        // Given — two stored cards already overlap; a source correction to one of them adds no overlap
        ChargeScheduleEntity stored = shipped("ZERODHA_EQ_DELIVERY_2026_03").orElseThrow();
        stored.setSourceUrl("https://someone-edited-this.test");
        ChargeScheduleEntity successor = shipped("ZERODHA_EQ_DELIVERY_2026_06").orElseThrow();
        successor.setStartDate(LocalDate.of(2026, 5, 1));
        when(chargeScheduleRepository.findByScheduleCode("ZERODHA_EQ_DELIVERY_2026_03")).thenReturn(Optional.of(stored));
        when(chargeScheduleRepository.findAll()).thenReturn(List.of(stored, successor));

        // When
        ChargeScheduleDrift applied = seederWith(mock(ChargeScheduleValidator.class)).applyShipped("ZERODHA_EQ_DELIVERY_2026_03");

        // Then
        assertThat(applied.differingFields()).containsExactly("sourceUrl");
        verify(chargeScheduleRepository).save(stored);
    }

    @Test
    void applyShipped_whenTheFileLeavesOutAStoredField_failsRatherThanSavingHalfApplied() throws IOException {
        // Given — a file stating only its code and source; the stored card carries a plan the file is silent on
        Resource partial = new ByteArrayResource(
                "{ \"scheduleCode\": \"PARTIAL\", \"sourceUrl\": \"https://new.test\" }".getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return "partial-card.json";
            }
        };
        ApplicationContext files = mock(ApplicationContext.class);
        when(files.getResources(anyString())).thenReturn(new Resource[] {partial});
        ChargeScheduleEntity stored = new ChargeScheduleEntity();
        stored.setScheduleCode("PARTIAL");
        stored.setSourceUrl("https://old.test");
        stored.setPlanCode("PLUS");
        when(chargeScheduleRepository.findByScheduleCode("PARTIAL")).thenReturn(Optional.of(stored));
        when(chargeScheduleRepository.findAll()).thenReturn(List.of(stored));
        ChargeSeederService applier = new ChargeSeederService(chargeCatalogueRepository, chargeScheduleRepository,
                chargeInstrumentRepository, mock(ChargeScheduleValidator.class), chargeScheduleResolver,
                chargeInstrumentResolver, files);

        // When / Then
        assertThatThrownBy(() -> applier.applyShipped("PARTIAL"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Shipped charge rate card partial-card.json leaves out [planCode], so applying it would keep"
                        + " the stored values; state them in the file");
        verify(chargeScheduleRepository, never()).save(any());
    }

    @Test
    void seed_whenACardOnFileHasDrifted_warnsRatherThanOverwriting() {
        // Given — the operator's edit must survive, and must not survive quietly
        when(chargeScheduleRepository.findByScheduleCode(anyString())).thenAnswer(call -> {
            Optional<ChargeScheduleEntity> onFile = shipped(call.getArgument(0));
            onFile.ifPresent(card -> card.setSourceUrl("https://someone-edited-this.test"));
            return onFile;
        });

        try (LogCapture logs = LogCapture.on(ChargeSeederService.class)) {
            // When
            seeder.seed(AUDITOR);

            // Then
            verify(chargeScheduleRepository, never()).save(any());
            assertThat(logs.warnings()).anySatisfy(message ->
                    assertThat(message).contains("differs from the shipped file"));
        }
    }

    /**
     * What a stored card carries and no seed file does: who wrote it and when.
     *
     * <p>A card parsed from a file has none — the field is null on anything Jackson built — which is
     * precisely why comparing it would report every card in the database as drifted.
     */
    private static void stampAuditMetadata(ChargeScheduleEntity card) {
        card.getAuditMetadata().setCreatedBy("seeder");
        card.getAuditMetadata().setCreatedAt(LocalDateTime.of(2025, 4, 1, 9, 0));
        card.getAuditMetadata().setUpdatedAt(LocalDateTime.of(2026, 9, 8, 17, 30));
    }

    /** The shipped file, parsed fresh, standing in for a database that seeded it earlier. */
    private Optional<ChargeScheduleEntity> shipped(String scheduleCode) {
        return shippedCards().stream().filter(card -> card.getScheduleCode().equals(scheduleCode)).findFirst();
    }

    private List<ChargeScheduleEntity> shippedCards() {
        try {
            return Arrays.stream(new PathMatchingResourcePatternResolver()
                            .getResources("classpath*:data/charges/*.json"))
                    .filter(resource -> !"charge-catalogue.json".equals(resource.getFilename()))
                    .map(resource -> seeder.read(resource, ChargeScheduleEntity::new))
                    .toList();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Every shipped card on file, each edited as a database's own might have been since. */
    private void cardsOnFile(Consumer<ChargeScheduleEntity> edit) {
        List<ChargeScheduleEntity> cards = shippedCards();
        cards.forEach(edit);
        when(chargeScheduleRepository.findAll()).thenReturn(cards);
    }

    /** Every shipped scheme profile on file, each edited as a database's own might have been since. */
    private void profilesOnFile(Consumer<ChargeInstrumentEntity> edit) {
        List<ChargeInstrumentEntity> profiles = shippedProfiles();
        profiles.forEach(edit);
        when(chargeInstrumentRepository.findAll()).thenReturn(profiles);
    }

    /** The shipped scheme profile, parsed fresh, standing in for a database that seeded it earlier. */
    private Optional<ChargeInstrumentEntity> shippedProfile(String stockCode, LocalDate startDate) {
        return shippedProfiles().stream()
                .filter(profile -> profile.getStockCode().equals(stockCode) && profile.getStartDate().equals(startDate)).findFirst();
    }

    private List<ChargeInstrumentEntity> shippedProfiles() {
        try {
            return Arrays.stream(new PathMatchingResourcePatternResolver()
                            .getResources("classpath*:data/charges/instruments/*.json"))
                    .map(resource -> seeder.read(resource, ChargeInstrumentEntity::new))
                    .toList();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    // -------------------------------------------------- instrument profile drift

    @Test
    void findInstrumentDrift_whenTheDatabaseMatchesTheShippedFiles_reportsNothing() {
        // Given — every shipped profile is on file exactly as shipped
        profilesOnFile(_ -> { });

        // When / Then
        assertThat(seeder.findInstrumentDrift()).isEmpty();
    }

    @Test
    void findInstrumentDrift_whenAProfileOnFileDiffersFromTheShippedFile_namesItAndTheFields() {
        // Given — the seeder is idempotent by scrip and start date, so a profile already on file is skipped however
        // far it has drifted from the file that ships beside it: silently, with the repository and the database
        // disagreeing about what a fund's redemptions cost
        profilesOnFile(profile -> {
            if ("HDFCLIQUID".equals(profile.getStockCode())) {
                profile.setSourceUrl("https://someone-edited-this.test");
            }
        });

        // When
        List<ChargeInstrumentDrift> drift = seeder.findInstrumentDrift();

        // Then
        assertThat(drift).singleElement().satisfies(d -> {
            assertThat(d.stockCode()).isEqualTo("HDFCLIQUID");
            assertThat(d.startDate()).isEqualTo(LocalDate.of(2025, 4, 1));
            assertThat(d.differingFields()).contains("sourceUrl");
        });
    }

    @Test
    void findInstrumentDrift_whenAShippedProfileIsNotOnFileAtAll_reportsItAsAbsent() {
        // Given — a profile a deployment has not applied yet, a different problem from one that was applied and then
        // changed, needing a different fix
        when(chargeInstrumentRepository.findAll()).thenReturn(List.of());

        // When
        List<ChargeInstrumentDrift> drift = seeder.findInstrumentDrift();

        // Then
        assertThat(drift).hasSize(SHIPPED_PROFILES.size()).allSatisfy(d ->
                assertThat(d.differingFields()).containsExactly("absent from the database"));
    }

    @Test
    void applyShippedInstrument_whenTheStoredProfileDrifted_rewritesItFromTheFileAndKeepsItsIdentity() {
        // Given — the stored profile's source moved; its id and author are the database's
        ChargeInstrumentEntity stored = shippedProfile("HDFCLIQUID", LocalDate.of(2025, 4, 1)).orElseThrow();
        String shippedSource = stored.getSourceUrl();
        stored.setSourceUrl("https://someone-edited-this.test");
        stored.setId("database-generated-id");
        stored.getAuditMetadata().setCreatedBy("seeder");
        when(chargeInstrumentRepository.findByStockCodeAndStartDate("HDFCLIQUID", LocalDate.of(2025, 4, 1)))
                .thenReturn(Optional.of(stored));
        ChargeSeederService applier = seederWith(mock(ChargeScheduleValidator.class));

        // When
        ChargeInstrumentDrift applied = applier.applyShippedInstrument("HDFCLIQUID", LocalDate.of(2025, 4, 1));

        // Then — the one field changed, the file's value stored, the identity kept, the cache cleared
        assertThat(applied.differingFields()).containsExactly("sourceUrl");
        assertThat(applied.fileName()).isEqualTo("hdfc-liquid-fund-2025-04-01.json");
        assertThat(stored.getSourceUrl()).isEqualTo(shippedSource);
        assertThat(stored.getId()).isEqualTo("database-generated-id");
        assertThat(stored.getAuditMetadata().getCreatedBy()).isEqualTo("seeder");
        verify(chargeInstrumentRepository).save(stored);
        verify(chargeInstrumentResolver).evictAll();

        // And a second run changes nothing
        assertThat(applier.applyShippedInstrument("HDFCLIQUID", LocalDate.of(2025, 4, 1)).differingFields()).isEmpty();
    }

    @Test
    void applyShippedInstrument_whenTheStoredProfileMatches_changesNothing() {
        // Given
        ChargeInstrumentEntity stored = shippedProfile("HDFCLIQUID", LocalDate.of(2025, 4, 1)).orElseThrow();
        when(chargeInstrumentRepository.findByStockCodeAndStartDate("HDFCLIQUID", LocalDate.of(2025, 4, 1)))
                .thenReturn(Optional.of(stored));

        // When
        ChargeInstrumentDrift applied = seeder.applyShippedInstrument("HDFCLIQUID", LocalDate.of(2025, 4, 1));

        // Then
        assertThat(applied.differingFields()).isEmpty();
        verify(chargeInstrumentRepository, never()).save(any());
        verify(chargeInstrumentResolver, never()).evictAll();
    }

    @Test
    void applyShippedInstrument_whenNoShippedFileMatches_isRefusedByName() {
        // When / Then
        assertThatThrownBy(() -> seeder.applyShippedInstrument("NOT_SHIPPED", LocalDate.of(2025, 4, 1)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("No shipped instrument profile has NOT_SHIPPED from 2025-04-01");
    }

    @Test
    void applyShippedInstrument_whenTheProfileIsNotOnFile_pointsAtTheSeed() {
        // When / Then — setUp stores nothing
        assertThatThrownBy(() -> seeder.applyShippedInstrument("HDFCLIQUID", LocalDate.of(2025, 4, 1)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Instrument profile HDFCLIQUID from 2025-04-01 is not on file;"
                        + " POST /api/v1/admin/charges/seed writes it");
    }

    // ---------------------------------------------------------- instrument profiles

    @Test
    void seed_shipsTheInstrumentProfilesTheMutualFundCardRequires() {
        // Given — ZERODHA_MF_2025_04 declares requiresInstrumentProfile, and until a profile is on
        // file every redemption it prices is recorded as NO_INSTRUMENT_PROFILE (AC-6)
        seeder.seed(AUDITOR);

        // When / Then
        assertThat(seededProfiles()).extracting(ChargeInstrumentEntity::getStockCode)
                .containsExactlyInAnyOrderElementsOf(SHIPPED_PROFILES);
    }

    @Test
    void everyShippedProfileCarriesAnExitLoadThatIsPricedPerLot() {
        // Given — exit load is per FIFO lot, not per redemption. A rule that forgets perLot is
        // evaluated once over the whole disposal, which charges lots that no longer attract a load
        // and can be wrong by the entire charge rather than by a rounding error.
        seeder.seed(AUDITOR);
        assertThat(seededProfiles()).isNotEmpty();

        // When / Then
        for (ChargeInstrumentEntity profile : seededProfiles()) {
            ChargeRule exitLoad = profile.getRules().stream()
                    .filter(rule -> "EXIT_LOAD".equals(rule.getCode()))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError(profile.getStockCode() + " carries no exit load"));

            assertThat(exitLoad.isPerLot()).as("%s prices its exit load per lot", profile.getStockCode())
                    .isTrue();
            assertThat(exitLoad.getEvents()).as("events of %s", profile.getStockCode())
                    .containsExactly(ChargeEvent.SELL);
            assertThat(exitLoad.isActive()).isTrue();
        }
    }

    /** W-303b: both profiles shipped with invented loads, marked PLACEHOLDER and never checked. */
    @Test
    void everyShippedProfileSaysWhereItsLoadCameFromAndWhenItWasChecked() {
        // When
        seeder.seed(AUDITOR);

        // Then
        assertThat(seededProfiles()).isNotEmpty().allSatisfy(profile -> {
            assertThat(profile.getSourceUrl()).startsWith("https://");
            assertThat(profile.getVerifiedOn()).isNotNull();
            assertThat(profile.getStatus()).isEqualTo(EntityStatus.ACTIVE);
            assertThat(profile.getRules()).allSatisfy(rule -> assertThat(rule.getNotes()).doesNotContain("PLACEHOLDER"));
        });
    }

    @Test
    void everyShippedProfileDependsOnTheHoldingPeriod() {
        // Given — an exit load that reads no holding period is levied on every redemption forever,
        // which is the one thing this charge must not do (AC-6)
        seeder.seed(AUDITOR);
        assertThat(seededProfiles()).isNotEmpty();

        // When / Then — either a predicate over #holdingDays, or bands over it
        for (ChargeInstrumentEntity profile : seededProfiles()) {
            ChargeRule exitLoad = profile.getRules().stream()
                    .filter(rule -> "EXIT_LOAD".equals(rule.getCode()))
                    .findFirst().orElseThrow();

            boolean readsHoldingPeriod =
                    (exitLoad.getEligibility() != null && exitLoad.getEligibility().contains("holdingDays"))
                            || Set.of(SlabBandBasis.HOLDING_DAYS, SlabBandBasis.HOLDING_MONTHS)
                                    .contains(exitLoad.effectiveSlabBandBasis());

            assertThat(readsHoldingPeriod)
                    .as("%s's exit load depends on how long the lot was held", profile.getStockCode())
                    .isTrue();
        }
    }

    @Test
    void everyProfileRuleCodeIsInTheCatalogue() {
        // Given — the same rejection the cards get. A profile is validated before it is persisted,
        // so an exit load misspelled in a seed file stops startup rather than pricing redemptions.
        seeder.seed(AUDITOR);
        List<String> catalogue = seededCatalogue().stream().map(ChargeCatalogueEntity::getCode).toList();
        assertThat(seededProfiles()).isNotEmpty();

        // When / Then
        for (ChargeInstrumentEntity profile : seededProfiles()) {
            assertThat(profile.getRules()).extracting(ChargeRule::getCode)
                    .as("codes in %s", profile.getStockCode())
                    .isSubsetOf(catalogue);
        }
    }

    @Test
    void noTwoShippedProfilesCoverTheSameSchemeAtTheSameTime() {
        // Given — two profiles in force for one scheme are indistinguishable, and the instrument
        // resolver refuses both by name at redemption time. This is where that should surface.
        seeder.seed(AUDITOR);
        List<ChargeInstrumentEntity> profiles = seededProfiles();

        // When / Then — by code and by ISIN, either of which finds a profile; a scheme's next version starts after the last one ends
        for (int i = 0; i < profiles.size(); i++) {
            for (int j = i + 1; j < profiles.size(); j++) {
                ChargeInstrumentEntity one = profiles.get(i);
                ChargeInstrumentEntity other = profiles.get(j);
                assertThat(one.getStockCode().equals(other.getStockCode()))
                        .as("%s and %s share code and ISIN, or neither", one.getStockCode(), other.getStockCode())
                        .isEqualTo(one.getIsin().equals(other.getIsin()));
                if (one.getStockCode().equals(other.getStockCode())) {
                    assertThat(endsBefore(one, other) || endsBefore(other, one))
                            .as("two profiles for %s at one time", one.getStockCode())
                            .isTrue();
                }
            }
        }
    }

    private static boolean endsBefore(ChargeInstrumentEntity one, ChargeInstrumentEntity other) {
        return one.getEndDate() != null && one.getEndDate().isBefore(other.getStartDate());
    }

    @Test
    void everyCardSaysWhereItsRatesCameFromAndWhenTheyWereChecked() {
        // Given — the inverse of what this asserted until AC-2 was closed on 2026-09-08. Every rate
        // was compared against the broker's published page that day, so sourceUrl says where to look
        // and verifiedOn says when someone last did. A card that loses either drops back into
        // findUnverified(), which is the worklist and must not fill up silently.
        seeder.seed(AUDITOR);
        assertThat(seededSchedules()).isNotEmpty();

        // When / Then — every card: a broker's against its charges page, a statutory card against the
        // law it cites (W-163c, D-384; sources/2026-10-28-statutory-charge-rates.md)
        for (ChargeScheduleEntity schedule : seededSchedules()) {
            assertThat(schedule.getSourceUrl())
                    .as("sourceUrl of %s", schedule.getScheduleCode())
                    .isNotBlank().startsWith("https://");
            assertThat(schedule.getVerifiedOn())
                    .as("%s must say when its rates were last checked", schedule.getScheduleCode())
                    .isNotNull();
        }
    }

    @Test
    void everyStatutoryRuleCitesTheLawItComesFrom() {
        // Given — a statutory rate is the law's, so each rule names its provision and the row of the
        // sources record that read it (W-163c, D-384)
        seeder.seed(AUDITOR);

        // When / Then
        List<ChargeRule> statutoryRules = seededSchedules().stream()
                .filter(schedule -> schedule.getBrokerName() == null)
                .flatMap(schedule -> schedule.getRules().stream())
                .toList();
        assertThat(statutoryRules).hasSize(61).allSatisfy(rule -> assertThat(rule.getNotes())
                .as("notes of %s", rule.getCode())
                .contains("Law: ")
                .contains("sources/2026-10-28-statutory-charge-rates.md row "));
    }

    @Test
    void noBrokerCardCarriesACodeAStatutoryCardDeclares() {
        // Given — the engine refuses a code on both cards (D-381 D2a); this keeps the shipped data
        // from reaching that refusal
        seeder.seed(AUDITOR);
        Set<String> statutoryCodes = seededSchedules().stream()
                .filter(schedule -> schedule.getBrokerName() == null)
                .flatMap(schedule -> schedule.getRules().stream())
                .map(ChargeRule::getCode)
                .collect(Collectors.toSet());

        // When / Then
        assertThat(statutoryCodes).containsExactlyInAnyOrder("STT", "STAMP_DUTY", "SEBI_FEE", "GST");
        for (ChargeScheduleEntity schedule : brokerCards(seededSchedules())) {
            assertThat(schedule.getRules()).extracting(ChargeRule::getCode)
                    .as("codes on %s", schedule.getScheduleCode())
                    .doesNotContainAnyElementsOf(statutoryCodes);
        }
    }

    @Test
    void noShippedRuleStillCallsItselfAPlaceholder() {
        // Given — the notes were the other half of ADR-18's promise. A rule marked PLACEHOLDER on a
        // card carrying a verifiedOn date is one of the two lying, and the note is the thing a human
        // reads when deciding whether to trust a figure.
        seeder.seed(AUDITOR);

        // When / Then
        for (ChargeScheduleEntity schedule : seededSchedules()) {
            assertThat(schedule.getRules()).allSatisfy(rule ->
                    assertThat(rule.getNotes()).as("%s / %s", schedule.getScheduleCode(), rule.getCode())
                            .doesNotContain("PLACEHOLDER"));
        }
    }

    @Test
    void everyBrokersCardsFormOneUnbrokenTimeline() {
        // Given — three generations of the Zerodha delivery card now cover three windows. A gap
        // between them resolves to NO_SCHEDULE and prices trades in it at nothing, which is the
        // failure this arrangement exists to avoid; an overlap is refused by the resolver instead.
        seeder.seed(AUDITOR);

        Map<String, List<ChargeScheduleEntity>> byScope = seededSchedules().stream()
                .collect(Collectors.groupingBy(schedule -> schedule.getBrokerName() + "/"
                        + schedule.getAssetType() + "/" + schedule.getSegment() + "/" + schedule.getExchange()
                        + "/" + schedule.getInstrumentKind()));

        // When / Then
        for (List<ChargeScheduleEntity> generations : byScope.values()) {
            List<ChargeScheduleEntity> ordered = generations.stream()
                    .sorted(Comparator.comparing(ChargeScheduleEntity::getStartDate))
                    .toList();

            for (int i = 0; i < ordered.size() - 1; i++) {
                ChargeScheduleEntity earlier = ordered.get(i);
                ChargeScheduleEntity later = ordered.get(i + 1);

                assertThat(earlier.getEndDate())
                        .as("%s is superseded by %s and must close its window",
                                earlier.getScheduleCode(), later.getScheduleCode())
                        .isNotNull();
                assertThat(earlier.getEndDate().plusDays(1))
                        .as("%s ends the day before %s begins, with no day priced by neither",
                                earlier.getScheduleCode(), later.getScheduleCode())
                        .isEqualTo(later.getStartDate());
            }
            assertThat(ordered.getLast().getEndDate())
                    .as("the current card for %s must stay open-ended", ordered.getLast().getScheduleCode())
                    .isNull();
        }
    }

    @Test
    void everyCardDeclaresItsRulesActive() {
        // Given — active defaults to false on the entity, so a rule that forgets the field is
        // silently inert and its charge simply never appears
        seeder.seed(AUDITOR);
        assertThat(seededSchedules()).isNotEmpty();

        for (ChargeScheduleEntity schedule : seededSchedules()) {
            assertThat(schedule.getRules()).isNotEmpty();
            assertThat(schedule.getRules()).allSatisfy(rule ->
                    assertThat(rule.isActive()).as("%s in %s", rule.getCode(), schedule.getScheduleCode())
                            .isTrue());
        }
    }

    @Test
    void seed_whenACardIsAlreadyOnFile_doesNotWriteItAgain() {
        // Given — the seeder runs on every startup
        when(chargeCatalogueRepository.findByCode(anyString())).thenAnswer(invocation -> {
            ChargeCatalogueEntity stored = new ChargeCatalogueEntity();
            stored.setCode(invocation.getArgument(0));
            return Optional.of(stored);
        });
        when(chargeScheduleRepository.findByScheduleCode(anyString()))
                .thenReturn(Optional.of(new ChargeScheduleEntity()));
        when(chargeInstrumentRepository.findByStockCodeAndStartDate(anyString(), any()))
                .thenReturn(Optional.of(new ChargeInstrumentEntity()));

        // When
        seeder.seed(AUDITOR);

        // Then
        verify(chargeScheduleRepository, never()).save(any());
        verify(chargeCatalogueRepository, never()).save(any());
        verify(chargeInstrumentRepository, never()).save(any());
    }

    @Test
    void seed_whenACardIsInvalid_failsFastRatherThanStartingWithIt() {
        // Given — an empty catalogue makes every rule code unknown, which is what a genuinely
        // malformed card looks like to the validator (AC-9)
        when(chargeCatalogueRepository.findByStatus(EntityStatus.ACTIVE)).thenReturn(List.of());

        // When / Then — the application must not come up quietly pricing trades from a bad card
        assertThatThrownBy(() -> seeder.seed(AUDITOR))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("charge");
    }

    @Test
    void seed_whenOnlyTheRateCardIsInvalid_stillFailsAndNamesTheCard() {
        // Given — the test above cannot tell which of the two validations fired: an empty catalogue
        // invalidates the cards and the profiles at once, so either check alone satisfies it.
        // Mutation testing proved that by deleting each call in turn with every test still green.
        // Here only the card is rejected, so nothing but the card's own validation can save it.
        ChargeScheduleValidator validator = mock(ChargeScheduleValidator.class);
        Mockito.doThrow(new BadRequestException("bad card"))
                .when(validator).validate(any(ChargeScheduleEntity.class));

        // When / Then — and it names the file rather than the rule, because that is what gets opened
        assertThatThrownBy(() -> seederWith(validator).seed(AUDITOR))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("rate card")
                .hasMessageContaining(".json");
    }

    @Test
    void seed_whenOnlyAnInstrumentProfileIsInvalid_stillFailsAndNamesTheProfile() {
        // Given — the other half. A scheme profile carries exit load, which no rate card can
        // express, so a profile accepted unchecked is a charge nothing else in the application
        // would have caught.
        ChargeScheduleValidator validator = mock(ChargeScheduleValidator.class);
        Mockito.doThrow(new BadRequestException("bad profile"))
                .when(validator).validate(any(ChargeInstrumentEntity.class));

        // When / Then
        assertThatThrownBy(() -> seederWith(validator).seed(AUDITOR))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("instrument profile")
                .hasMessageContaining(".json");
    }

    @Test
    void seed_evictsTheResolverCache() {
        // Given — the resolver may already have answered for a scope during startup
        seeder.seed(AUDITOR);

        // Then — both resolvers cache misses as well as hits, so a profile seeded after one has
        // answered is invisible until eviction
        verify(chargeScheduleResolver).evictAll();
        verify(chargeInstrumentResolver).evictAll();
    }

    @Test
    void everyShippedCatalogueEntryIsActive() {
        // Given — the validator loads the catalogue with findByStatus(ACTIVE). An entry that omits
        // its status is invisible to that query, so every card naming its code is rejected — one
        // missing field in one file breaking every rate card in the application.
        seeder.seed(AUDITOR);

        // When / Then
        assertThat(seededCatalogue()).isNotEmpty().allSatisfy(entry ->
                assertThat(entry.getStatus()).as("status of %s", entry.getCode())
                        .isEqualTo(EntityStatus.ACTIVE));
    }

    @Test
    void seed_whenTheClasspathCannotBeListed_failsFast() {
        // Given — starting with no rate cards at all would price every trade at zero
        ApplicationContext broken = mock(ApplicationContext.class);
        when(broken.getResource(anyString()))
                .thenReturn(new PathMatchingResourcePatternResolver()
                        .getResource("classpath:data/charges/charge-catalogue.json"));
        assertThatThrownBy(() -> {
            when(broken.getResources(anyString())).thenThrow(new IOException("classpath unreadable"));
            seederWith(broken).seed(AUDITOR);
        }).isInstanceOf(IllegalStateException.class).hasMessageContaining("rate cards");
    }

    @Test
    void read_whenAFileIsNotTheShapeItShouldBe_failsNamingTheFile() {
        // Given — a hand-edited seed file with a stray comma or a wrong type
        Resource malformed = new ByteArrayResource("{ \"scheduleCode\": ".getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return "broken-card.json";
            }
        };

        // When / Then
        assertThatThrownBy(() -> seeder.read(malformed, ChargeScheduleEntity::new))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("broken-card.json");
    }

    @Test
    void read_whenAFileCarriesAPropertyTheCardDoesNot_failsNamingTheFileAndTheProperty() {
        // Given — a field misspelt; ignoring it would seed the card with the flag left at its default
        Resource misspelt = new ByteArrayResource(
                "{ \"scheduleCode\": \"TYPOD\", \"requiresInstrumentProfiles\": true }"
                        .getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return "misspelt-card.json";
            }
        };

        // When / Then
        assertThatThrownBy(() -> seeder.read(misspelt, ChargeScheduleEntity::new))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("misspelt-card.json")
                .hasMessageContaining("requiresInstrumentProfiles");
    }

    private ChargeSeederService seederWith(ChargeScheduleValidator validator) {
        return new ChargeSeederService(chargeCatalogueRepository, chargeScheduleRepository,
                chargeInstrumentRepository, validator, chargeScheduleResolver, chargeInstrumentResolver,
                new GenericApplicationContext());
    }

    private ChargeSeederService seederWith(ApplicationContext resolver) {
        return new ChargeSeederService(chargeCatalogueRepository, chargeScheduleRepository,
                chargeInstrumentRepository,
                new ChargeScheduleValidator(chargeCatalogueRepository, new ChargeFormulaEvaluator()),
                chargeScheduleResolver, chargeInstrumentResolver, resolver);
    }

    // ---------------------------------------------------------------- helpers

    private List<ChargeCatalogueEntity> seededCatalogue() {
        ArgumentCaptor<ChargeCatalogueEntity> captor = ArgumentCaptor.forClass(ChargeCatalogueEntity.class);
        verify(chargeCatalogueRepository, Mockito.atLeast(0)).save(captor.capture());
        return new ArrayList<>(captor.getAllValues());
    }

    private List<ChargeInstrumentEntity> seededProfiles() {
        ArgumentCaptor<ChargeInstrumentEntity> captor = ArgumentCaptor.forClass(ChargeInstrumentEntity.class);
        verify(chargeInstrumentRepository, Mockito.atLeast(0)).save(captor.capture());
        return new ArrayList<>(captor.getAllValues());
    }

    private List<ChargeScheduleEntity> seededSchedules() {
        ArgumentCaptor<ChargeScheduleEntity> captor = ArgumentCaptor.forClass(ChargeScheduleEntity.class);
        verify(chargeScheduleRepository, Mockito.atLeast(0)).save(captor.capture());
        return new ArrayList<>(captor.getAllValues());
    }

    private static List<ChargeScheduleEntity> brokerCards(List<ChargeScheduleEntity> schedules) {
        return schedules.stream().filter(schedule -> schedule.getBrokerName() != null).toList();
    }

    private static boolean sameScope(ChargeScheduleEntity left, ChargeScheduleEntity right) {
        return left.getBrokerName() == right.getBrokerName()
                && Objects.equals(left.getAssetType(), right.getAssetType())
                && Objects.equals(left.getSegment(), right.getSegment())
                && Objects.equals(left.getExchange(), right.getExchange())
                && Objects.equals(left.getPlanCode(), right.getPlanCode())
                && left.getInstrumentKind() == right.getInstrumentKind();
    }

    private static boolean overlapInTime(ChargeScheduleEntity left, ChargeScheduleEntity right) {
        boolean leftEndsBefore = left.getEndDate() != null && left.getEndDate().isBefore(right.getStartDate());
        boolean rightEndsBefore = right.getEndDate() != null && right.getEndDate().isBefore(left.getStartDate());
        return !leftEndsBefore && !rightEndsBefore;
    }

    // ========================================
    // A charge code is a stored key with one shape
    // ========================================

    /**
     * {@code amount_by_code} is keyed by charge code, so a code is a stored key, matched exactly —
     * and every stored code has one shape, {@code [A-Z][A-Z0-9_]*} (MongoDB's field-name limit is where it began). Such a code passes
     * the catalogue check, prices correctly, and then fails when the row is saved: the charge is
     * computed and lost. Rejected at the gate every code enters through instead.
     */
    @Test
    void seed_whenACatalogueCodeContainsADot_refusesIt() {
        // Given / When / Then
        assertThatThrownBy(() -> ChargeCodes.validate("MTF.INTEREST"))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Charge code MTF.INTEREST must match [A-Z][A-Z0-9_]* — upper case, digits and underscores only: every stored code has this one shape");
    }

    @Test
    void seed_whenACatalogueCodeStartsWithADollar_refusesIt() {
        assertThatThrownBy(() -> ChargeCodes.validate("$STT"))
                .isInstanceOf(BadRequestException.class);
    }

    /**
     * The catalogue's unique index is case-sensitive, so {@code BROKERAGE} and {@code brokerage} would be two
     * catalogue rows for one charge. Rules name codes exactly, so the second is unreachable — and a
     * charge nobody can name is worse than one that was refused.
     */
    @Test
    void seed_whenACatalogueCodeIsNotUppercase_refusesIt() {
        assertThatThrownBy(() -> ChargeCodes.validate("brokerage"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("upper case");
    }

    @Test
    void seed_acceptsTheShapeEveryShippedCodeUses() {
        // The twelve shipped codes, and the shape a new one must follow.
        for (String code : List.of("BROKERAGE", "STT", "EXCHANGE_TXN", "SEBI_FEE", "IPFT",
                "STAMP_DUTY", "DP", "GST", "AMC", "ACCOUNT_OPENING", "EXIT_LOAD", "MF_TXN_FEE")) {
            ChargeCodes.validate(code);
        }
    }

    @Test
    void seed_whenACatalogueCodeIsBlank_refusesIt() {
        assertThatThrownBy(() -> ChargeCodes.validate("  "))
                .isInstanceOf(BadRequestException.class);
    }

    // ========================================
    // Overlapping validity windows
    // ========================================

    /**
     * {@code ChargeScheduleResolver} matches {@code start_date <= d <= end_date}, inclusive at both ends, so
     * a card ending on the day its successor starts makes both candidates for that day. The
     * validator checks one card in isolation and cannot see it; publishing supersedes and cannot
     * produce it. Seeding several files can, and the result is a day priced by whichever card the
     * resolver's tie-break happens to prefer.
     */
    @Test
    void seed_whenTwoShippedCardsShareAScopeAndOverlap_refusesThem() {
        // Given — same scope, and the first ends on the day the second begins
        ChargeScheduleEntity first = card("A", LocalDate.of(2025, 4, 1), LocalDate.of(2026, 3, 1));
        ChargeScheduleEntity second = card("B", LocalDate.of(2026, 3, 1), null);

        // When / Then
        assertThatThrownBy(() -> ChargeScheduleWindows.requireNoOverlap(List.of(first, second)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("A")
                .hasMessageContaining("B");
    }

    /** The shape the shipped generations actually use: one ends the day before the next begins. */
    @Test
    void seed_whenGenerationsAbutWithoutOverlapping_acceptsThem() {
        ChargeScheduleWindows.requireNoOverlap(List.of(
                card("A", LocalDate.of(2025, 4, 1), LocalDate.of(2026, 2, 28)),
                card("B", LocalDate.of(2026, 3, 1), null)));
    }

    /** Two open-ended cards for one scope is the same fault, reached a different way. */
    @Test
    void seed_whenTwoCardsForOneScopeAreBothOpenEnded_refusesThem() {
        assertThatThrownBy(() -> ChargeScheduleWindows.requireNoOverlap(List.of(
                card("A", LocalDate.of(2025, 4, 1), null),
                card("B", LocalDate.of(2026, 3, 1), null))))
                .isInstanceOf(BadRequestException.class);
    }

    /** Different scopes may overlap freely — that is how delivery and intraday coexist. */
    @Test
    void seed_whenOverlappingCardsHaveDifferentScopes_acceptsThem() {
        ChargeScheduleEntity delivery = card("A", LocalDate.of(2025, 4, 1), null);
        ChargeScheduleEntity intraday = card("B", LocalDate.of(2025, 4, 1), null);
        intraday.setSegment(TradeSegment.INTRADAY);

        ChargeScheduleWindows.requireNoOverlap(List.of(delivery, intraday));
    }

    private static ChargeScheduleEntity card(String code, LocalDate from, LocalDate to) {
        ChargeScheduleEntity schedule = new ChargeScheduleEntity();
        schedule.setScheduleCode(code);
        schedule.setBrokerName(BrokerName.ZERODHA);
        schedule.setAssetType(AssetType.EQUITY);
        schedule.setSegment(TradeSegment.DELIVERY);
        schedule.setStartDate(from);
        schedule.setEndDate(to);
        return schedule;
    }

    // ========================================
    // The guards are wired in, not merely present
    // ========================================

    /**
     * Mutation testing found both of these unasserted: {@code ChargeCodes} and
     * {@code ChargeScheduleWindows} were exercised directly, so deleting the seeder's call to either
     * left every test green and the validation silently gone. These assert the wiring rather than the
     * rule.
     */
    @Test
    void seed_appliesTheCodeShapeGuardToTheCatalogueItReads() {
        // Given — a catalogue whose code does not have the stored shape
        ApplicationContext badCatalogue = mock(ApplicationContext.class);
        when(badCatalogue.getResource(anyString()))
                .thenReturn(new PathMatchingResourcePatternResolver()
                        .getResource("classpath:charges/badseed/bad-code-catalogue.json"));

        // When / Then
        assertThatThrownBy(() -> seederWith(badCatalogue).seed(AUDITOR))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("MTF.INTEREST");
    }

    @Test
    void seed_appliesTheOverlapGuardToTheCardsItReads() throws Exception {
        // Given — the real catalogue, and two cards of one scope whose windows touch
        ApplicationContext overlapping = mock(ApplicationContext.class);
        when(overlapping.getResource(anyString()))
                .thenReturn(new PathMatchingResourcePatternResolver()
                        .getResource("classpath:data/charges/charge-catalogue.json"));
        when(overlapping.getResources(contains("instruments"))).thenReturn(new Resource[0]);
        when(overlapping.getResources(argThat(pattern -> pattern != null && !pattern.contains("instruments"))))
                .thenReturn(new Resource[]{
                        new PathMatchingResourcePatternResolver()
                                .getResource("classpath:data/charges/zerodha-equity-delivery-2025-04-01.json"),
                        new PathMatchingResourcePatternResolver()
                                .getResource("classpath:data/charges/zerodha-equity-delivery-2025-04-01.json")});

        // When / Then — the same card twice is the simplest possible overlap
        assertThatThrownBy(() -> seederWith(overlapping).seed(AUDITOR))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("overlapping validity windows");
    }

    @Test
    @DisplayName("a code already on file is never rewritten")
    void seed_whenACodeIsAlreadyOnFile_neverRewritesIt() {
        // Given -- a catalogue entry that has priced something must not be clobbered by a re-seed
        when(chargeScheduleRepository.findByScheduleCode(anyString()))
                .thenAnswer(call -> shipped(call.getArgument(0)));
        when(chargeInstrumentRepository.findByStockCodeAndStartDate(anyString(), any()))
                .thenReturn(Optional.of(new ChargeInstrumentEntity()));
        when(chargeCatalogueRepository.findByCode(anyString())).thenAnswer(invocation -> {
            ChargeCatalogueEntity stored = new ChargeCatalogueEntity();
            stored.setCode(invocation.getArgument(0));
            return Optional.of(stored);
        });

        // When
        seeder.seed(AUDITOR);

        // Then
        verify(chargeCatalogueRepository, never()).save(any(ChargeCatalogueEntity.class));
    }

    @Test
    void applyShipped_whenItIsRefused_givesTheReasonAsACode() {
        // When / Then — setUp stores nothing
        LocalDate april = LocalDate.of(2025, 4, 1);
        assertThat(RefusalFacts.of(() -> seeder.applyShipped("NOPE"))).isEqualTo(refusal(Reason.NOT_SHIPPED, "NOPE"));
        assertThat(RefusalFacts.of(() -> seeder.applyShipped("ZERODHA_EQ_DELIVERY_2025_04"))).isEqualTo(refusal(Reason.NOT_ON_FILE, "ZERODHA_EQ_DELIVERY_2025_04"));
        assertThat(RefusalFacts.of(() -> seeder.applyShippedInstrument("NOPE", april))).isEqualTo(refusal(Reason.NOT_SHIPPED, "NOPE"));
        assertThat(RefusalFacts.of(() -> seeder.applyShippedInstrument("HDFCLIQUID", april))).isEqualTo(refusal(Reason.NOT_ON_FILE, "HDFCLIQUID"));
    }

    @Test
    void applyShipped_whenTwoCardsWouldOverlap_namesThePair() {
        // Given — the shipped card would run past the day its stored successor starts
        ChargeScheduleEntity stored = shipped("ZERODHA_EQ_DELIVERY_2026_03").orElseThrow();
        stored.setEndDate(LocalDate.of(2026, 4, 30));
        ChargeScheduleEntity successor = shipped("ZERODHA_EQ_DELIVERY_2026_06").orElseThrow();
        successor.setStartDate(LocalDate.of(2026, 5, 1));
        when(chargeScheduleRepository.findByScheduleCode("ZERODHA_EQ_DELIVERY_2026_03")).thenReturn(Optional.of(stored));
        when(chargeScheduleRepository.findAll()).thenReturn(List.of(stored, successor));

        // When / Then
        assertThat(RefusalFacts.of(() -> seederWith(mock(ChargeScheduleValidator.class)).applyShipped("ZERODHA_EQ_DELIVERY_2026_03")))
                .isEqualTo(new RateCardRefusal(Reason.DAYS_OVERLAP, Optional.of("ZERODHA_EQ_DELIVERY_2026_03"), List.of(),
                        List.of(new RateCardClash("ZERODHA_EQ_DELIVERY_2026_03", "ZERODHA_EQ_DELIVERY_2026_06"))));
        assertThat(RefusalFacts.of(() -> ChargeScheduleWindows.requireNoOverlap(List.of(card("A", LocalDate.of(2025, 4, 1), null),
                card("B", LocalDate.of(2026, 3, 1), null))))).isEqualTo(
                        new RateCardRefusal(Reason.DAYS_OVERLAP, Optional.empty(), List.of(), List.of(new RateCardClash("A", "B"))));
    }

    private static RateCardRefusal refusal(Reason reason, String code) {
        return new RateCardRefusal(reason, Optional.of(code), List.of(), List.of());
    }
}
