package com.thiru.wealthlens.portfolio.trade.controller;

import com.thiru.wealthlens.portfolio.holding.dto.HoldingCorrectionFilter;
import com.thiru.wealthlens.portfolio.trade.dto.ChargesByCodeRequest;
import com.thiru.wealthlens.portfolio.trade.dto.CorrectionEffect;
import com.thiru.wealthlens.portfolio.trade.dto.SameDaySetOffRequest;
import com.thiru.wealthlens.portfolio.trade.dto.SameDaySetOffResponse;
import com.thiru.wealthlens.portfolio.trade.dto.TradeAmendmentRequest;
import com.thiru.wealthlens.portfolio.trade.dto.TradeAmendmentResponse;
import com.thiru.wealthlens.portfolio.trade.service.ChargesByCodeEntry;
import com.thiru.wealthlens.portfolio.trade.service.RecordedDaySetOff;
import com.thiru.wealthlens.portfolio.trade.service.TradeAmendmentPreview;
import com.thiru.wealthlens.portfolio.trade.service.TradeAmendmentService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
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
    private final TradeAmendmentPreview tradeAmendmentPreview;
    private final RecordedDaySetOff recordedDaySetOff;
    private final ChargesByCodeEntry chargesByCodeEntry;

    @PostMapping("/{id}/amendments")
    public TradeAmendmentResponse amend(@CallerEmail String email, @PathVariable String id,
                                        @Valid @RequestBody TradeAmendmentRequest request) {
        return tradeAmendmentService.amend(UserMail.from(email), id, request);
    }

    /** What the same correction would do; nothing is changed (W-717). */
    @PostMapping("/{id}/amendments/preview")
    public CorrectionEffect preview(@CallerEmail String email, @PathVariable String id, @Valid @RequestBody TradeAmendmentRequest request) {
        return tradeAmendmentPreview.effectOf(UserMail.from(email), id, request);
    }

    @PostMapping("/{id}/charges-by-code")
    public TradeAmendmentResponse enterCharges(@CallerEmail String email, @PathVariable String id, @Valid @RequestBody ChargesByCodeRequest request) {
        return chargesByCodeEntry.enter(UserMail.from(email), id, request);
    }

    @PostMapping("/same-day-set-offs")
    public SameDaySetOffResponse setOffDay(@CallerEmail String email, @Valid @RequestBody SameDaySetOffRequest request) {
        return recordedDaySetOff.setOff(UserMail.from(email), request);
    }

    /** The caller's past corrections, newest first, narrowed by the trade each corrected (W-916). */
    @GetMapping("/amendments")
    public PagedModel<TradeAmendmentResponse> amendments(@CallerEmail String email, @ParameterObject HoldingCorrectionFilter filter,
            Pageable pageable) {
        return new PagedModel<>(tradeAmendmentService.amendments(UserMail.from(email), filter, pageable));
    }
}
