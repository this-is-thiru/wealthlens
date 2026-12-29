package com.thiru.wealthlens.portfolio.charges.service;

import com.thiru.wealthlens.portfolio.charges.dto.RateCardClash;
import com.thiru.wealthlens.portfolio.charges.dto.RateCardRefusal;
import com.thiru.wealthlens.portfolio.charges.dto.RateCardRefusal.Reason;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeSchedulePreview;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeScheduleResponse;
import com.thiru.wealthlens.portfolio.charges.engine.ChargeScheduleResolver;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeScheduleEntity;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeScheduleRepository;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.dto.enums.EntityStatus;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Publishing and withdrawing rate cards.
 *
 * <h2>Publishing supersedes; it does not collide</h2>
 * A new card for a scope that already has an open one closes the incumbent at the day before the new
 * card starts, in the same transaction. The superseded implementation instead set an end date a
 * century out and then rejected any overlap, so publishing meant remembering to close the old card
 * first or watching the write throw (D6) — the kind of trap that ends with someone editing the
 * database by hand.
 *
 * <h2>Closing is not deactivating</h2>
 * Superseding sets {@code endDate} and never touches {@code status}. A transaction backdated into
 * the closed window must still find the card that was in force then, which is the normal case when a
 * past quarter is uploaded long after the rates changed, not an edge case (ADR-12).
 *
 * <p>Every write evicts the resolver's cache. It holds misses as well as hits, so without eviction a
 * newly published card stays invisible to the next trade priced.
 */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class ChargeScheduleService {

    /**
     * How long a rate verification stays good for.
     *
     * <p>A {@code verifiedOn} date that never expires makes verification a one-off. Rates move
     * without asking: NSE revised the cash transaction charge in March 2026 and Zerodha cut its
     * depository fee that June, both inside the window of cards that had already been checked and
     * signed off. Ageing the date is what returns a card to the worklist before somebody discovers
     * the drift through a customer's contract note.
     *
     * <p>A constant rather than a property: no caller needs it to differ by environment.
     */
    private static final int VERIFICATION_MAX_AGE_DAYS = 90;

    private final ChargeScheduleRepository chargeScheduleRepository;
    private final ChargeScheduleValidator chargeScheduleValidator;
    private final ChargeScheduleResolver chargeScheduleResolver;
    private final Clock clock;

    /**
     * Validates, closes any incumbent covering the same scope, and saves.
     *
     * @throws BadRequestException if the card is invalid, its code is already on file (a correction ships in its
     *                             file and goes through {@code ChargeSeederService.applyShipped}, W-221), or it
     *                             would start before the card it replaces
     */
    public ChargeScheduleEntity publish(ChargeScheduleEntity schedule) {
        requirePublishable(schedule);

        if (schedule.getStatus() == null) {
            // Status says whether a record is legitimate, not whether it is current. Leaving it
            // unset would be ambiguous to every later reader.
            schedule.setStatus(EntityStatus.ACTIVE);
        }

        supersedeIncumbent(schedule);

        ChargeScheduleEntity saved = chargeScheduleRepository.save(schedule);
        chargeScheduleResolver.evictAll();
        log.info("Published charge schedule {} for {} from {}",
                saved.getScheduleCode(), saved.getBrokerName(), saved.getStartDate());
        return saved;
    }

    /**
     * The card {@link #publish} would close and on which day (W-759); nothing is written.
     *
     * @throws BadRequestException where publishing would be refused
     */
    @Transactional(readOnly = true)
    public ChargeSchedulePreview preview(ChargeScheduleEntity schedule) {
        requirePublishable(schedule);
        Optional<ChargeScheduleEntity> incumbent = incumbentOf(schedule);
        return new ChargeSchedulePreview(incumbent.map(ChargeScheduleResponse::from), incumbent.map(_ -> lastDayBefore(schedule)));
    }

    private void requirePublishable(ChargeScheduleEntity schedule) {
        chargeScheduleValidator.validate(schedule);
        String code = schedule.getScheduleCode();
        if (chargeScheduleRepository.findByScheduleCode(code).isPresent()) {
            throw RateCardRefusal.of(Reason.ALREADY_ON_FILE, code, "Rate card " + code + " is already on file; a correction ships in its file"
                    + " and is applied by PUT /api/v1/admin/charges/charge-schedules/" + code + "/shipped");
        }
    }

    public ChargeScheduleEntity findByCode(String scheduleCode) {
        return chargeScheduleRepository.findByScheduleCode(scheduleCode)
                .orElseThrow(() -> RateCardRefusal.of(Reason.NOT_ON_FILE, scheduleCode, "No charge schedule with code " + scheduleCode));
    }

    /** Withdraws a card without replacing it. The window closes; the record stays usable for past dates. */
    public ChargeScheduleEntity close(String scheduleCode, LocalDate endDate) {
        ChargeScheduleEntity schedule = findByCode(scheduleCode);

        if (endDate.isBefore(schedule.getStartDate())) {
            throw RateCardRefusal.of(Reason.ENDS_BEFORE_IT_STARTS, scheduleCode, "Cannot close charge schedule " + scheduleCode + " on " + endDate
                    + ": that end date precedes its start date of " + schedule.getStartDate());
        }

        schedule.setEndDate(endDate);
        ChargeScheduleEntity saved = chargeScheduleRepository.save(schedule);
        chargeScheduleResolver.evictAll();
        return saved;
    }

    public List<ChargeScheduleEntity> findByBroker(BrokerName brokerName) {
        return chargeScheduleRepository.findByBrokerNameOrderByStartDateDescScheduleCodeAsc(brokerName);
    }

    /**
     * The worklist: cards whose rates no human has checked against the broker's published page, and cards nobody has
     * checked <em>recently</em>.
     *
     * <p>The second half is what keeps this from emptying permanently. Verification is a standing
     * obligation, not an event — see AC-2 in {@code docs/modules/charges.md} §10.
     */
    public List<ChargeScheduleEntity> findUnverified() {
        return chargeScheduleRepository.findByVerifiedOnIsNullOrVerifiedOnBefore(
                LocalDate.now(clock).minusDays(VERIFICATION_MAX_AGE_DAYS));
    }

    private void supersedeIncumbent(ChargeScheduleEntity schedule) {
        incumbentOf(schedule).ifPresent(incumbent -> {
            incumbent.setEndDate(lastDayBefore(schedule));
            chargeScheduleRepository.save(incumbent);
            log.info("Superseded charge schedule {}: closed on {} by {}",
                    incumbent.getScheduleCode(), incumbent.getEndDate(), schedule.getScheduleCode());
        });
    }

    /**
     * The open card of the same scope, which a new one closes.
     *
     * @throws BadRequestException if it starts no earlier than the new card, so closing it would end it before it began
     */
    private Optional<ChargeScheduleEntity> incumbentOf(ChargeScheduleEntity schedule) {
        Optional<ChargeScheduleEntity> found = chargeScheduleRepository.findOpenScheduleForScope(
                schedule.getBrokerName(),
                name(schedule.getAssetType()),
                name(schedule.getSegment()),
                schedule.getExchange(),
                schedule.getPlanCode(),
                name(schedule.getInstrumentKind()));
        found.filter(incumbent -> lastDayBefore(schedule).isBefore(incumbent.getStartDate())).ifPresent(incumbent -> {
            throw RateCardRefusal.ofClashes(Reason.STARTS_BEFORE_THE_OPEN_CARD, Optional.of(schedule.getScheduleCode()),
                    List.of(new RateCardClash(schedule.getScheduleCode(), incumbent.getScheduleCode())),
                    "Charge schedule " + schedule.getScheduleCode() + " starts on "
                    + schedule.getStartDate() + ", which is not after the open schedule "
                    + incumbent.getScheduleCode() + " starting on " + incumbent.getStartDate()
                    + ". Publishing it would end that card before it began.");
        });
        return found;
    }

    private static LocalDate lastDayBefore(ChargeScheduleEntity schedule) {
        return schedule.getStartDate().minusDays(1);
    }

    /** Scope dimensions are stored as strings, and an unset one must stay null to mean "any". */
    private static String name(Enum<?> value) {
        return value == null ? null : value.name();
    }
}
