package com.thiru.wealthlens.portfolio.charges.config;

import com.thiru.wealthlens.portfolio.charges.repository.ChargeScheduleRepository;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Component;

/**
 * Reports at startup whether the charges engine can actually price anything.
 *
 * <h2>Why this exists</h2>
 *
 * <p>It guards the one deployment mistake in this module that is silent by construction. Seeding is
 * a deliberate act since ADR-27, so a fresh database holds no rate cards until somebody calls
 * {@code POST /api/v1/admin/charges/seed}. Every trade priced before that resolves {@code NO_SCHEDULE}:
 * nothing throws, nothing fails a health check, the charge is simply zero, and the only trace is a gaps
 * report nobody is reading on day one.
 *
 * <p>So the condition is announced where somebody will see it.
 */
@Log4j2
@Component
@RequiredArgsConstructor
public class ChargeReadinessAuditor {

    private final ChargeScheduleRepository chargeScheduleRepository;

    @PostConstruct
    public void audit() {
        long cards = chargeScheduleRepository.count();
        if (cards > 0) {
            log.info("Charges engine ready: {} rate card(s) on file", cards);
            return;
        }

        log.warn("NO RATE CARDS are on file. Every trade will resolve NO_SCHEDULE and be charged nothing, and a buy keeps"
                + " the charges entered with it. Run POST /api/v1/admin/charges/seed (SUPER_USER) to apply the shipped rate"
                + " cards, then GET /api/v1/admin/charges/charge-schedules/drift to confirm.");
    }
}
