package com.thiru.wealthlens.portfolio.controller;

import com.thiru.wealthlens.portfolio.dto.ProfitAndLossRebuildResponse;
import com.thiru.wealthlens.portfolio.service.ProfitAndLossRebuild;
import com.thiru.wealthlens.shared.web.AdminApi;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Rebuilds one user's profit and loss per account holder, dry run first (W-505a, D-1276 C2a; runbook §1.31; removed by W-507). */
@RequiredArgsConstructor
@AdminApi
@RequestMapping("/users/{email}/profit-and-loss/by-holder")
@RestController
public class ProfitAndLossRebuildController {

    private final ProfitAndLossRebuild profitAndLossRebuild;

    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping
    public ProfitAndLossRebuildResponse rebuild(@PathVariable String email, @RequestParam boolean dryRun) {
        return profitAndLossRebuild.rebuild(email, dryRun);
    }
}
