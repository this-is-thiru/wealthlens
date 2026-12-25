package com.thiru.wealthlens.portfolio.trade.controller;

import com.thiru.wealthlens.portfolio.trade.dto.ChargesByCodeRequest;
import com.thiru.wealthlens.portfolio.trade.dto.SameDaySetOffRequest;
import com.thiru.wealthlens.portfolio.trade.dto.SameDaySetOffResponse;
import com.thiru.wealthlens.portfolio.trade.dto.TradeAmendmentRequest;
import com.thiru.wealthlens.portfolio.trade.dto.TradeAmendmentResponse;
import com.thiru.wealthlens.portfolio.trade.service.ChargesByCodeEntry;
import com.thiru.wealthlens.portfolio.trade.service.RecordedDaySetOff;
import com.thiru.wealthlens.portfolio.trade.service.TradeAmendmentService;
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
@RequestMapping("/users/{email}/transactions")
@RestController
public class TradeAmendmentAdminController {

    private final TradeAmendmentService tradeAmendmentService;
    private final RecordedDaySetOff recordedDaySetOff;
    private final ChargesByCodeEntry chargesByCodeEntry;

    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping("/{id}/amendments")
    public TradeAmendmentResponse amend(@PathVariable String email, @PathVariable String id,
                                        @Valid @RequestBody TradeAmendmentRequest request) {
        return tradeAmendmentService.amend(UserMail.from(email), id, request);
    }

    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping("/{id}/charges-by-code")
    public TradeAmendmentResponse enterCharges(@PathVariable String email, @PathVariable String id, @Valid @RequestBody ChargesByCodeRequest request) {
        return chargesByCodeEntry.enter(UserMail.from(email), id, request);
    }

    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping("/same-day-set-offs")
    public SameDaySetOffResponse setOffDay(@PathVariable String email, @Valid @RequestBody SameDaySetOffRequest request) {
        return recordedDaySetOff.setOff(UserMail.from(email), request);
    }
}
