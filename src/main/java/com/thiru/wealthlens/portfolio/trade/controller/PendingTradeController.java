package com.thiru.wealthlens.portfolio.trade.controller;

import com.thiru.wealthlens.portfolio.trade.dto.PendingReasonCount;
import com.thiru.wealthlens.portfolio.trade.dto.PendingTradeFilter;
import com.thiru.wealthlens.portfolio.trade.dto.PendingTradeReleaseResponse;
import com.thiru.wealthlens.portfolio.trade.dto.PendingTradeResolutionRequest;
import com.thiru.wealthlens.portfolio.trade.dto.PendingTradeResolutionResponse;
import com.thiru.wealthlens.portfolio.trade.dto.PendingTradeResponse;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.service.PendingTradeRelease;
import com.thiru.wealthlens.portfolio.trade.service.PendingTradeService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Unified pending-trades routes: list, resolve per row or group, and release (W-540b2, C1, R2 – R5). */
@RequiredArgsConstructor
@MeApi
@RequestMapping("/pending-trades")
@RestController
public class PendingTradeController {

    private final PendingTradeService pendingTradeService;
    private final PendingTradeRelease pendingTradeRelease;

    /**
     * The waiting trades in trade order, or with other statuses named the answered ones, the latest answer first (W-835).
     *
     * @param reasonCode the reasons to keep, every one when none is named (W-712)
     */
    @GetMapping
    public PagedModel<PendingTradeResponse> list(
            @CallerEmail String email,
            @RequestParam(defaultValue = "") List<PendingTradeStatus> status,
            @RequestParam(defaultValue = "") List<PendingReasonCode> reasonCode,
            @ParameterObject PendingTradeFilter filter,
            Pageable pageable) {
        return new PagedModel<>(pendingTradeService.list(UserMail.from(email), status, reasonCode, filter, pageable));
    }

    /** Narrowed as the list is, so the two agree (W-912). */
    @GetMapping("/counts")
    public List<PendingReasonCount> counts(@CallerEmail String email, @ParameterObject PendingTradeFilter filter) {
        return pendingTradeService.countsByReason(UserMail.from(email), filter);
    }

    @PostMapping("/{id}/resolution")
    public PendingTradeResolutionResponse resolve(
            @CallerEmail String email,
            @PathVariable String id,
            @Valid @RequestBody PendingTradeResolutionRequest request) {
        return pendingTradeRelease.resolve(UserMail.from(email), id, request);
    }

    @PostMapping("/groups/{groupId}/resolution")
    public PendingTradeResolutionResponse resolveGroup(
            @CallerEmail String email,
            @PathVariable String groupId,
            @Valid @RequestBody PendingTradeResolutionRequest request) {
        return pendingTradeRelease.resolveGroup(UserMail.from(email), groupId, request);
    }

    @PostMapping("/release")
    public PendingTradeReleaseResponse release(@CallerEmail String email) {
        return pendingTradeRelease.releaseAll(UserMail.from(email));
    }
}
