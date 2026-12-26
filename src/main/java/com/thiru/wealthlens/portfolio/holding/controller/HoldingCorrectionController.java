package com.thiru.wealthlens.portfolio.holding.controller;

import com.thiru.wealthlens.portfolio.holding.dto.HoldingCorrectionFilter;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingCorrectionResponse;
import com.thiru.wealthlens.portfolio.holding.service.HoldingCorrectionService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The caller's holding corrections, newest first (W-540d2b). The token names the user; a page, since the list grows. */
@RequiredArgsConstructor
@MeApi
@RequestMapping("/holding-corrections")
@RestController
public class HoldingCorrectionController {

    private final HoldingCorrectionService holdingCorrectionService;

    @GetMapping
    public PagedModel<HoldingCorrectionResponse> corrections(@CallerEmail String email, @ParameterObject HoldingCorrectionFilter filter,
            Pageable pageable) {
        return new PagedModel<>(holdingCorrectionService.page(UserMail.from(email), filter, pageable));
    }
}
