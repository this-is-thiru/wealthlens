package com.thiru.wealthlens.portfolio.holding.controller;

import com.thiru.wealthlens.portfolio.holding.dto.HoldingDifference;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingRebuildRequest;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingRebuildResult;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuild;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuildDryRun;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.web.AdminApi;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The owner's holding rebuild for one user (W-540d1a, W-540d2a): a read-only dry run of every difference, or a write of one key
 * from its replay, with the before and after returned together.
 */
@RequiredArgsConstructor
@AdminApi
@RequestMapping("/users/{email}/holding-rebuild")
@RestController
public class HoldingRebuildAdminController {

    private final HoldingRebuildDryRun holdingRebuildDryRun;
    private final HoldingRebuild holdingRebuild;

    @PreAuthorize("hasRole('SUPER_USER')")
    @GetMapping("/differences")
    public PagedModel<HoldingDifference> differences(@PathVariable String email, Pageable pageable) {
        return new PagedModel<>(holdingRebuildDryRun.differences(UserMail.from(email), pageable));
    }

    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping
    public HoldingRebuildResult rebuild(@PathVariable String email, @Valid @RequestBody HoldingRebuildRequest request) {
        HoldingKey key = new HoldingKey(email, request.stockCode(), request.brokerName(), request.accountHolderId());
        return holdingRebuild.rebuild(UserMail.from(email), key);
    }
}
