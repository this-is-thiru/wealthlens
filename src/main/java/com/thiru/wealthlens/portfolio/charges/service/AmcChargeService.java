package com.thiru.wealthlens.portfolio.charges.service;

import com.thiru.wealthlens.identity.privacy.HeldAccounts;
import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeComputation;
import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeContext;
import com.thiru.wealthlens.portfolio.charges.dto.enums.AmcChargeFrequency;
import com.thiru.wealthlens.portfolio.charges.dto.enums.AmountBasis;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.portfolio.charges.dto.response.MaintenanceEstimate;
import com.thiru.wealthlens.portfolio.charges.engine.ChargeEngine;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeAccountEntity;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeAccountRepository;
import com.thiru.wealthlens.shared.dto.enums.EntityStatus;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Annual maintenance, billed per demat account.
 *
 * <p>Unlike every other charge here this one is not triggered by a trade: it is a cycle run over
 * accounts by a clock. That is why it is a service rather than another calculator — the engine
 * prices an event, and this decides which events there are.
 *
 * <h2>Re-running a cycle is a no-op</h2>
 * Someone will run it twice: a retried job, a reprocessed quarter. The account's
 * {@code lastBilledThrough} watermark is what makes the second run do nothing, and the synthetic
 * transaction id is stable per account and period so that even a forced recomputation rewrites the
 * same charge row rather than appending a second.
 */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class AmcChargeService {

    private final ChargeAccountRepository chargeAccountRepository;
    private final UserChargeService userChargeService;
    private final HeldAccounts heldAccounts;
    private final ChargeEngine chargeEngine;
    private final Clock clock;

    /** Use the same account facts and rates as billing, without recording a charge or advancing the account. */
    @Transactional(readOnly = true)
    public Optional<MaintenanceEstimate> nextFee(ChargeAccountEntity account) {
        if (account.getStatus() != EntityStatus.ACTIVE || account.getAmcFrequency() == null || periodStart(account) == null) {
            return Optional.empty();
        }
        int months = 12 / account.getAmcFrequency().getBillingsPerYear();
        // One bill covers every period left unbilled, so the next is the one that ends first from today on, however old the last
        LocalDate today = LocalDate.now(clock);
        LocalDate through = Stream.iterate(1, period -> period + 1)
                .map(period -> periodStart(account).plusMonths((long) months * period).minusDays(1))
                .filter(end -> !end.isBefore(today)).findFirst().orElseThrow();
        return Optional.of(feeThrough(account, through));
    }

    /**
     * What a run through this day would charge the account, priced as {@link #runCycle} prices it and recording nothing (W-754). No
     * amount means the run would skip the account; the resolution says why.
     */
    @Transactional(readOnly = true)
    public MaintenanceEstimate feeThrough(ChargeAccountEntity account, LocalDate billedThrough) {
        ChargeComputation estimate = chargeEngine.compute(cycleContext(account, billedThrough));
        Optional<Double> amount = estimate.resolution() == ChargeResolution.RESOLVED ? Optional.of(estimate.total()) : Optional.empty();
        return new MaintenanceEstimate(billedThrough, estimate.resolution(), amount);
    }

    /**
     * The accounts a cycle would bill, without billing them.
     *
     * <p>Nothing schedules the AMC cycle — it runs when somebody calls it. That is deliberate, and it
     * makes silent non-billing the failure mode: months can pass with nobody billed and nothing
     * anywhere saying so. This is the query that makes the gap visible, so "is anything owed?" has an
     * answer that does not involve running the thing that charges money.
     *
     * <p>A read. It touches no charge and moves no watermark, which is what lets it be called as
     * often as anyone likes.
     */
    public List<ChargeAccountEntity> findDue(AmcChargeFrequency frequency, LocalDate billedThrough) {
        return notHeld(chargeAccountRepository.findDueForAmc(frequency, billedThrough));
    }

    /**
     * Bills every account of the given frequency not yet covered through the given date.
     *
     * @return the accounts actually billed
     */
    public List<ChargeAccountEntity> runCycle(AmcChargeFrequency frequency, LocalDate billedThrough) {
        List<ChargeAccountEntity> billed = new ArrayList<>();

        for (ChargeAccountEntity account : notHeld(chargeAccountRepository.findDueForAmcLocked(frequency, billedThrough))) {
            if (alreadyCovered(account, billedThrough)) {
                // The repository query excludes these; the guard is restated because a duplicate
                // charge is indistinguishable from a legitimate one once written.
                continue;
            }
            bill(account, billedThrough).ifPresent(billed::add);
        }
        return billed;
    }

    /** An account held for erasure is not billed: the request stops processing at once (W-237d C3a). */
    private List<ChargeAccountEntity> notHeld(List<ChargeAccountEntity> accounts) {
        return accounts.stream().filter(account -> !heldAccounts.contains(account.getEmail())).toList();
    }

    private static boolean alreadyCovered(ChargeAccountEntity account, LocalDate billedThrough) {
        return account.getLastBilledThrough() != null
                && !account.getLastBilledThrough().isBefore(billedThrough);
    }

    private Optional<ChargeAccountEntity> bill(ChargeAccountEntity account, LocalDate billedThrough) {
        LocalDate periodFrom = periodStart(account);
        ChargeComputation computation = userChargeService.computeAndRecord(
                cycleContext(account, billedThrough));

        if (computation.resolution() != ChargeResolution.RESOLVED) {
            // Charging nothing because no card was on file is a gap, not a free account. Advancing
            // the watermark would mean the period is never billed once the card is added.
            log.warn("Maintenance charge for demat account {} through {} resolved as {}; leaving the"
                            + " billing watermark where it was so the period can be billed later",
                    account.getDematAccountId(), billedThrough, computation.resolution());
            return Optional.empty();
        }

        UserChargeEntity row = userChargeService.findForTransaction(
                account.getEmail(), transactionId(account, billedThrough));

        account.getBillingEvents().add(new ChargeAccountEntity.BillingEvent(
                row.getId(), periodFrom, billedThrough, billedThrough, computation.total()));
        account.setLastBilledThrough(billedThrough);

        return Optional.of(chargeAccountRepository.save(account));
    }

    /** The day after the last period ended, so consecutive cycles neither gap nor overlap. */
    private static LocalDate periodStart(ChargeAccountEntity account) {
        return account.getLastBilledThrough() == null
                ? account.getOpenedOn()
                : account.getLastBilledThrough().plusDays(1);
    }

    /**
     * The account as a chargeable event.
     *
     * <p>No scrip, no quantity, no turnover — so a rate card scoped to an asset type cannot apply,
     * and the maintenance card has to leave that dimension unset to be resolvable at all.
     */
    private static ChargeContext cycleContext(ChargeAccountEntity account, LocalDate billedThrough) {
        return new ChargeContext(
                account.getEmail(),
                transactionId(account, billedThrough),
                null,
                null,
                account.getAccountHolderId(),
                account.getBrokerName(),
                null,
                null,
                null,
                account.getPlanCode(),
                ChargeEvent.AMC_CYCLE,
                billedThrough,
                null,
                0,
                0,
                1,
                Map.of(AmountBasis.TURNOVER, 0.0),
                List.of(),
                accountFacts(account, billedThrough));
    }

    /**
     * What a maintenance card may read of the account. The opening date is ISO text, so a card compares it with a date of
     * its own; an account without one leaves both facts out, and the card then charges rather than waives.
     */
    private static Map<String, Object> accountFacts(ChargeAccountEntity account, LocalDate billedThrough) {
        Map<String, Object> facts = new HashMap<>();
        facts.put("billingsPerYear", account.getAmcFrequency().getBillingsPerYear());
        if (account.getOpenedOn() != null) {
            facts.put("accountOpenedOn", account.getOpenedOn().toString());
            facts.put("accountCompletedYears", ChronoUnit.YEARS.between(account.getOpenedOn(), billedThrough));
        }
        return facts;
    }

    /** Stable per account and period, so a recomputation replaces rather than appends. */
    private static String transactionId(ChargeAccountEntity account, LocalDate billedThrough) {
        return "AMC-" + account.getDematAccountId() + "-" + billedThrough;
    }
}
