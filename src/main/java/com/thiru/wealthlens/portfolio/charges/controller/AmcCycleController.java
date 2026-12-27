package com.thiru.wealthlens.portfolio.charges.controller;

import com.thiru.wealthlens.portfolio.charges.dto.enums.AmcChargeFrequency;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeAccountResponse;
import com.thiru.wealthlens.portfolio.charges.dto.response.MaintenanceEstimate;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeAccountEntity;
import com.thiru.wealthlens.portfolio.charges.service.AmcChargeService;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.shared.web.AdminApi;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The AMC cycle, run against every account of a frequency at once: an admin's operation (split from {@code ChargeAccountController},
 * D-855 C6a). One call bills real money across every user.
 */
@RequiredArgsConstructor
@AdminApi
@RestController
public class AmcCycleController {

    private final AmcChargeService amcChargeService;
    private final AccountHolders accountHolders;

    /**
     * What an AMC run would bill, without billing it.
     *
     * <p>There is no scheduler: the cycle runs when somebody calls it. That makes silent
     * non-billing the failure mode — months can pass with nobody billed and nothing saying so — and
     * this is the endpoint that makes the gap visible. Safe to poll: it writes nothing and moves no
     * billing watermark. Each account comes with its fee; one without an amount is one a run would skip (W-754).
     */
    @PreAuthorize("hasRole('SUPER_USER')")
    @GetMapping("/charge-accounts/due")
    public List<ChargeAccountResponse> amcDue(
            @RequestParam AmcChargeFrequency frequency,
            @RequestParam @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate billedThrough) {
        return named(amcChargeService.findDue(frequency, billedThrough),
                account -> Optional.of(amcChargeService.feeThrough(account, billedThrough)));
    }

    /**
     * Bills every account of the given frequency not yet covered through the given date.
     *
     * <p>Restricted to a super user: one call bills every account of a frequency, across every
     * user, and the charges it writes are real money against real cost bases.
     *
     * @return the accounts actually billed, so a caller can see what a run did rather than assume
     */
    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping("/amc/impose")
    public List<ChargeAccountResponse> imposeAmc(
            @RequestParam AmcChargeFrequency frequency,
            @RequestParam @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate billedThrough) {
        return named(amcChargeService.runCycle(frequency, billedThrough), account -> Optional.empty());
    }

    private List<ChargeAccountResponse> named(List<ChargeAccountEntity> accounts,
            Function<ChargeAccountEntity, Optional<MaintenanceEstimate>> fee) {
        Map<String, String> names = accountHolders.names(accounts.stream().map(ChargeAccountEntity::getAccountHolderId).toList());
        return accounts.stream().map(account -> ChargeAccountResponse.from(account, names, fee.apply(account))).toList();
    }
}
