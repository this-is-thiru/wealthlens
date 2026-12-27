package com.thiru.wealthlens.portfolio.charges.controller;

import com.thiru.wealthlens.portfolio.charges.dto.request.ChargeScheduleRequest;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeInstrumentDrift;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeScheduleDrift;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeSchedulePreview;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeScheduleResponse;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeSeedReport;
import com.thiru.wealthlens.portfolio.charges.service.ChargeScheduleService;
import com.thiru.wealthlens.portfolio.charges.service.ChargeSeederService;
import com.thiru.wealthlens.shared.web.AdminApi;
import jakarta.validation.Valid;
import java.security.Principal;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Publishing, closing, seeding and checking the rate cards: an admin's, since a card decides what every user is charged (split from {@code ChargeScheduleController}, D-855 C6a). */
@RequiredArgsConstructor
@AdminApi
@RestController
public class ChargeSchedulePublishingController {

    private final ChargeScheduleService chargeScheduleService;
    private final ChargeSeederService chargeSeederService;

    /**
     * Publishes a card, superseding the incumbent for the same scope in the same transaction.
     *
     * <p>Restricted to a super user, as the tax-planning policy endpoints are. A rate card decides
     * what every user of the application is charged, and being authenticated is not the same as
     * being entitled to reprice other people's trades.
     */
    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping("/charge-schedules")
    public ChargeScheduleResponse publish(@Valid @RequestBody ChargeScheduleRequest schedule) {
        return ChargeScheduleResponse.from(chargeScheduleService.publish(schedule.asSchedule()));
    }

    /** The card a publish would close and on which day, or its refusal; nothing is written (W-759). */
    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping("/charge-schedules/preview")
    public ChargeSchedulePreview preview(@Valid @RequestBody ChargeScheduleRequest schedule) {
        return chargeScheduleService.preview(schedule.asSchedule());
    }

    /**
     * Applies a corrected shipped card to the stored card of its code, which the seed never overwrites (W-221).
     * Answers the fields it changed — none when they already match.
     */
    @PreAuthorize("hasRole('SUPER_USER')")
    @PutMapping("/charge-schedules/{scheduleCode}/shipped")
    public ChargeScheduleDrift applyShipped(@PathVariable String scheduleCode) {
        return chargeSeederService.applyShipped(scheduleCode);
    }

    /** Withdraws a card without replacing it. Past dates still resolve against it. */
    @PreAuthorize("hasRole('SUPER_USER')")
    @PatchMapping("/charge-schedules/{scheduleCode}/close")
    public ChargeScheduleResponse close(@PathVariable String scheduleCode,
                                      @RequestParam @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate endDate) {
        return ChargeScheduleResponse.from(chargeScheduleService.close(scheduleCode, endDate));
    }

    /**
     * Applies the shipped catalogue, rate cards and scheme profiles to this database.
     *
     * <p>Deliberately an operation rather than a startup side effect. Seeding writes the rate cards
     * every user is charged against, and doing that automatically on boot meant it happened in
     * production without anyone asking, without anyone knowing when, and — because there is no
     * security context during startup — without a single seeded document able to say who wrote it.
     * Now it is a call somebody makes, and every document it writes carries their name (ADR-27).
     *
     * <p>Idempotent. A second run writes nothing and says so, so it is safe to make part of a
     * deployment checklist rather than something to be careful about.
     *
     * @param principal the caller, recorded on every document this run writes
     */
    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping("/seed")
    public ChargeSeedReport seed(Principal principal) {
        return chargeSeederService.seed(principal.getName());
    }

    /**
     * Where the shipped rate cards and the database disagree.
     *
     * <p>Seeding is idempotent by {@code scheduleCode}, so a card already on file is never
     * overwritten by the file that ships beside it. Without this endpoint that divergence is
     * invisible: the repository says one thing, production charges another, and nothing reports it.
     *
     * <p>It does not say which side is right. A rate corrected in production through {@code POST
     * /charge-schedules} shows here, and so does a card edited in the repository that no deployment
     * has applied — opposite problems needing opposite fixes, which is why it takes a human.
     *
     * <p>Restricted to a super user: it discloses the full pricing of every broker.
     */
    @PreAuthorize("hasRole('SUPER_USER')")
    @GetMapping("/charge-schedules/drift")
    public List<ChargeScheduleDrift> drift() {
        return chargeSeederService.findDrift();
    }

    /**
     * Applies a corrected shipped scheme profile to the stored profile of its scrip and day, which the seed never
     * overwrites (W-221a). Answers the fields it changed — none when they already match.
     */
    @PreAuthorize("hasRole('SUPER_USER')")
    @PutMapping("/instrument-profiles/{stockCode}/shipped")
    public ChargeInstrumentDrift applyShippedInstrument(@PathVariable String stockCode,
            @RequestParam @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate startDate) {
        return chargeSeederService.applyShippedInstrument(stockCode, startDate);
    }

    /**
     * Where the shipped scheme profiles and the database disagree (W-221a).
     *
     * <p>Seeding is idempotent by scrip and start date, so a profile already on file is never overwritten by the file
     * that ships beside it. Without this endpoint that divergence is invisible: the repository says one thing, the
     * database charges another, and nothing reports it.
     *
     * <p>Restricted to a super user: it discloses the full pricing of every scheme.
     */
    @PreAuthorize("hasRole('SUPER_USER')")
    @GetMapping("/instrument-profiles/drift")
    public List<ChargeInstrumentDrift> instrumentDrift() {
        return chargeSeederService.findInstrumentDrift();
    }
}
