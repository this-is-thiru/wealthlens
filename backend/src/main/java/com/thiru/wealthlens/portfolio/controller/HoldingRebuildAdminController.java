package com.thiru.wealthlens.portfolio.controller;

import com.thiru.wealthlens.portfolio.dto.HoldingDifference;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingRebuildDryRun;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.web.AdminApi;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The holding rebuild's dry run for one user, read by the owner (W-540d1a): where their holdings, replayed from their trades,
 * differ from what is stored. It writes nothing.
 */
@RequiredArgsConstructor
@AdminApi
@RequestMapping("/users/{email}/holding-rebuild")
@RestController
public class HoldingRebuildAdminController {

    private final HoldingRebuildDryRun holdingRebuildDryRun;

    @PreAuthorize("hasRole('SUPER_USER')")
    @GetMapping("/differences")
    public PagedModel<HoldingDifference> differences(@PathVariable String email, Pageable pageable) {
        return new PagedModel<>(holdingRebuildDryRun.differences(UserMail.from(email), pageable));
    }
}
