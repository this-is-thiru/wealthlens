package com.thiru.wealthlens.portfolio.holding.controller;

import com.thiru.wealthlens.portfolio.holding.dto.HoldingEntryFilter;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingEntryResponse;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingEntryTotals;
import com.thiru.wealthlens.portfolio.holding.dto.RemovedEntryResponse;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingEntry;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingLedger;
import com.thiru.wealthlens.portfolio.trade.controller.TransactionController;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** How the caller's shares came and went, trades and all else (W-540q11); {@link TransactionController} lists trades alone. */
@RequiredArgsConstructor
@MeApi
@RequestMapping("/holding-entries")
@RestController
public class HoldingEntriesController {

    private final HoldingLedger holdingLedger;

    /** Every entry, or with {@code ids} those entries alone (W-668), narrowed by the filter's parameters (W-713). */
    @GetMapping
    public PagedModel<HoldingEntryResponse> entries(@CallerEmail String email, @RequestParam Optional<List<String>> ids,
            @ParameterObject HoldingEntryFilter filter, Pageable pageable) {
        Page<HoldingEntry> entries = ids.map(named -> holdingLedger.newestFirst(email, named, filter, pageable))
                .orElseGet(() -> holdingLedger.newestFirst(email, filter, pageable));
        return new PagedModel<>(entries.map(HoldingEntryResponse::from));
    }

    /** What the entries the filter keeps add up to, every page of them (W-715). */
    @GetMapping("/totals")
    public HoldingEntryTotals totals(@CallerEmail String email, @ParameterObject HoldingEntryFilter filter) {
        return holdingLedger.totals(email, filter);
    }

    /** The entries that no longer count, with the day and any reason, narrowed as the list is (W-834). */
    @GetMapping("/removed")
    public PagedModel<RemovedEntryResponse> removed(@CallerEmail String email, @ParameterObject HoldingEntryFilter filter, Pageable pageable) {
        return new PagedModel<>(holdingLedger.removed(email, filter, pageable));
    }

    @GetMapping("/{id}")
    public ResponseEntity<HoldingEntryResponse> entry(@CallerEmail String email, @PathVariable String id) {
        return ResponseEntity.of(holdingLedger.entryOf(email, id).map(HoldingEntryResponse::from));
    }
}
