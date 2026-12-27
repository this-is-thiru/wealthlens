package com.thiru.wealthlens.portfolio.holding.controller;

import com.thiru.wealthlens.portfolio.holding.dto.AssetResponse;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingEntryFilter;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingEntryResponse;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingLedger;
import com.thiru.wealthlens.portfolio.trade.service.PortfolioQueryService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.web.AdminApi;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * One user's holdings, read by the owner (D-855 C3a). A user reads their own at
 * {@code /api/v1/me/portfolio/stocks}.
 */
@RequiredArgsConstructor
@AdminApi
@RequestMapping("/users/{email}")
@RestController
public class HoldingsAdminController {

    private final PortfolioQueryService portfolioQueryService;
    private final HoldingLedger holdingLedger;

    @PreAuthorize("hasRole('SUPER_USER')")
    @GetMapping("/stocks")
    public List<AssetResponse> stocks(@PathVariable String email) {
        return portfolioQueryService.getAllStocks(UserMail.from(email));
    }

    @PreAuthorize("hasRole('SUPER_USER')")
    @GetMapping("/mutual-funds")
    public List<AssetResponse> mutualFunds(@PathVariable String email) {
        return portfolioQueryService.getMutualFunds(UserMail.from(email));
    }

    /** How the user's shares came and went, as {@link HoldingEntriesController} gives it to them: where a correction starts (W-753). */
    @PreAuthorize("hasRole('SUPER_USER')")
    @GetMapping("/holding-entries")
    public PagedModel<HoldingEntryResponse> holdingEntries(@PathVariable String email, @ParameterObject HoldingEntryFilter filter,
            Pageable pageable) {
        return new PagedModel<>(holdingLedger.newestFirst(UserMail.from(email).getEmail(), filter, pageable).map(HoldingEntryResponse::from));
    }
}
