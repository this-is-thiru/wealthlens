package com.thiru.wealthlens.portfolio.instrument.controller;

import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentChoice;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.shared.web.MeApi;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Finding a stock by name, so a user need not know its code or ISIN to record shares of it (W-736). */
@RequiredArgsConstructor
@MeApi
@RequestMapping("/instruments")
@RestController
public class InstrumentSearchController {

    private final InstrumentService instrumentService;

    /** @param search part of a code, a name or an identifier, whatever its case */
    @GetMapping
    public PagedModel<InstrumentChoice> choices(@RequestParam String search, Pageable pageable) {
        return new PagedModel<>(instrumentService.choices(search, pageable));
    }
}
