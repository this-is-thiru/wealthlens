package com.thiru.wealthlens.integration.platform;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.identity.privacy.Grievance;
import com.thiru.wealthlens.identity.privacy.GrievanceRepository;
import com.thiru.wealthlens.integration.AbstractChargeAuditIntegrationTest;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeScheduleEntity;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeInstrumentRepository;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeScheduleRepository;
import com.thiru.wealthlens.portfolio.event.dto.enums.StagedCorporateActionStatus;
import com.thiru.wealthlens.portfolio.event.entity.StagedCorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.StagedCorporateActionRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.tax.planning.jobs.JobFailure;
import com.thiru.wealthlens.tax.planning.jobs.JobFailureRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

/** What waits for an admin, counted in one call (W-808); each expected number is the number of rows the test left waiting. */
class AdminOverviewIntegrationTest extends AbstractChargeAuditIntegrationTest {

    private static final String ROUTE = "/api/v1/admin/overview";
    private static final LocalDateTime DAY = LocalDateTime.of(2026, 12, 1, 9, 0);

    @Autowired
    private GrievanceRepository grievances;

    @Autowired
    private JobFailureRepository failures;

    @Autowired
    private StagedCorporateActionRepository stagedActions;

    @Autowired
    private ChargeScheduleRepository chargeSchedules;

    @Autowired
    private ChargeInstrumentRepository chargeInstruments;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void overview_whenThingsWait_countsEachKindAndLeavesOutWhatIsSettled() {
        // Given — 2 grievances, 3 staged rows, 4 failures and 5 instruments wait; one of each settled kind does not
        grievance(null);
        grievance(null);
        grievance(DAY);
        for (int row = 0; row < 3; row++) {
            staged("waiting-" + row, StagedCorporateActionStatus.PENDING_REVIEW);
        }
        staged("rejected", StagedCorporateActionStatus.REJECTED);
        for (int number = 0; number < 4; number++) {
            failure("draft " + number);
        }
        for (int stock = 0; stock < 5; stock++) {
            putOnFile("WAITING" + stock, AssetType.EQUITY);
        }
        putOnFile("CONFIRMED", AssetType.EQUITY);
        jdbc.update("UPDATE portfolio.instruments SET name = 'Confirmed Ltd', confirmed_at = now() WHERE stock_code = 'CONFIRMED'");

        // When
        Map<String, Long> waiting = overview();

        // Then
        assertThat(waiting).containsEntry("UNANSWERED_GRIEVANCES", 2L).containsEntry("STAGED_CORPORATE_ACTIONS", 3L)
                .containsEntry("JOB_FAILURES", 4L).containsEntry("UNCONFIRMED_INSTRUMENTS", 5L)
                .containsEntry("DIFFERING_CHARGE_SCHEDULES", 0L).containsEntry("DIFFERING_INSTRUMENT_PROFILES", 0L)
                .containsKey("UNVERIFIED_CHARGE_SCHEDULES").hasSize(7);
    }

    @Test
    void overview_whenShippedRatesAreMissing_countsCardsAndFundProfilesApart() {
        // Given — every shipped file is on file, less two cards and one fund's profile
        chargeSchedules.deleteAll(chargeSchedules.findAll().subList(0, 2));
        chargeInstruments.delete(chargeInstruments.findAll().getFirst());

        // When
        Map<String, Long> waiting = overview();

        // Then
        assertThat(waiting).containsEntry("DIFFERING_CHARGE_SCHEDULES", 2L).containsEntry("DIFFERING_INSTRUMENT_PROFILES", 1L);
    }

    @Test
    void overview_whenCardsWereNeverChecked_countsThoseAlone() {
        // Given — every card checked today, less three
        List<ChargeScheduleEntity> cards = chargeSchedules.findAll();
        cards.forEach(card -> card.setVerifiedOn(LocalDate.now()));
        cards.subList(0, 3).forEach(card -> card.setVerifiedOn(null));
        chargeSchedules.saveAll(cards);

        // When / Then
        assertThat(overview()).containsEntry("UNVERIFIED_CHARGE_SCHEDULES", 3L);
    }

    @Test
    void overview_whenAUserAsks_isForbidden() {
        // When / Then
        assertThat(get(ROUTE).getStatusCode().value()).isEqualTo(403);
    }

    private Map<String, Long> overview() {
        ResponseEntity<String> answer = call(HttpMethod.GET, ROUTE, admin(), null);
        assertThat(answer.getStatusCode().value()).as(answer.getBody()).isEqualTo(200);
        Map<String, Long> waiting = new LinkedHashMap<>();
        json(answer).get("waiting").forEach(part -> waiting.put(part.get("name").asString(), part.get("count").asLong()));
        return waiting;
    }

    private void grievance(LocalDateTime answeredAt) {
        Grievance grievance = new Grievance();
        grievance.setEmail(EMAIL);
        grievance.setText("Who can see my PAN?");
        grievance.setReceivedAt(DAY);
        grievance.setRespondBy(DAY.plusDays(30));
        grievance.setAnsweredAt(answeredAt);
        grievances.save(grievance);
    }

    private void staged(String purpose, StagedCorporateActionStatus status) {
        StagedCorporateActionEntity row = new StagedCorporateActionEntity();
        row.setSourceExchange("NSE");
        row.setExchangeCode("ACME");
        row.setRawPurpose(purpose);
        row.setExDate(DAY.toLocalDate());
        row.setStatus(status);
        stagedActions.save(row);
    }

    private void failure(String subject) {
        JobFailure failure = new JobFailure();
        failure.setJob("staleness-sweep");
        failure.setSubject(subject);
        failure.setReason("No rules for its year");
        failure.setFailedAt(DAY);
        failures.save(failure);
    }
}
