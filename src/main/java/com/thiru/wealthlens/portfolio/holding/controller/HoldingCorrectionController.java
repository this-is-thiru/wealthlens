package com.thiru.wealthlens.portfolio.holding.controller;

import com.thiru.wealthlens.portfolio.holding.dto.HoldingCorrectionFilter;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingCorrectionResponse;
import com.thiru.wealthlens.portfolio.holding.service.HoldingCorrectionService;
import com.thiru.wealthlens.shared.dto.DatePeriod;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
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
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate to, Pageable pageable) {
        return new PagedModel<>(holdingCorrectionService.page(UserMail.from(email), filter, DatePeriod.of(from, to), pageable));
    }
}
