package com.thiru.wealthlens.portfolio.controller;

import com.thiru.wealthlens.portfolio.dto.TradeAmendmentRequest;
import com.thiru.wealthlens.portfolio.dto.TradeAmendmentResponse;
import com.thiru.wealthlens.portfolio.service.TradeAmendmentService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Correcting one of the caller's trades, and reading the corrections (W-540k K2). */
@RequiredArgsConstructor
@MeApi
@RequestMapping("/transactions")
@RestController
public class TradeAmendmentController {

    private final TradeAmendmentService tradeAmendmentService;

    @PostMapping("/{id}/amendments")
    public TradeAmendmentResponse amend(@CallerEmail String email, @PathVariable String id,
                                        @Valid @RequestBody TradeAmendmentRequest request) {
        return tradeAmendmentService.amend(UserMail.from(email), id, request);
    }

    @GetMapping("/amendments")
    public PagedModel<TradeAmendmentResponse> amendments(@CallerEmail String email, Pageable pageable) {
        return new PagedModel<>(tradeAmendmentService.amendments(UserMail.from(email), pageable));
    }
}
