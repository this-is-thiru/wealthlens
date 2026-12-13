package com.thiru.wealthlens.portfolio.controller;

import com.thiru.wealthlens.portfolio.dto.TradeAmendmentRequest;
import com.thiru.wealthlens.portfolio.dto.TradeAmendmentResponse;
import com.thiru.wealthlens.portfolio.service.TradeAmendmentService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.web.AdminApi;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The owner's correction of any user's trade (W-540k K2). */
@RequiredArgsConstructor
@AdminApi
@RequestMapping("/users/{email}/transactions/{id}/amendments")
@RestController
public class TradeAmendmentAdminController {

    private final TradeAmendmentService tradeAmendmentService;

    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping
    public TradeAmendmentResponse amend(@PathVariable String email, @PathVariable String id,
                                        @Valid @RequestBody TradeAmendmentRequest request) {
        return tradeAmendmentService.amend(UserMail.from(email), id, request);
    }
}
