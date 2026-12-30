package com.thiru.wealthlens.portfolio.trade.controller;

import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.trade.dto.PropertySaleRequest;
import com.thiru.wealthlens.portfolio.trade.dto.PropertySaleResponse;
import com.thiru.wealthlens.portfolio.trade.dto.PropertySaleTotals;
import com.thiru.wealthlens.portfolio.trade.service.PropertySaleService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import jakarta.validation.Valid;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Where a land or building's sale is entered, listed and removed, since it is not a broker trade (W-088g9, W-225). */
@RequiredArgsConstructor
@MeApi
@RestController
public class PropertySaleController {

    private final PropertySaleService propertySaleService;

    @PostMapping("/properties/sales")
    public String recordSale(@CallerEmail String email, @Valid @RequestBody PropertySaleRequest request) {
        return propertySaleService.recordSale(UserMail.from(email), request);
    }

    /** The same entry, answering the sale recorded (W-933). */
    @PostMapping("/property-sales")
    @ResponseStatus(HttpStatus.CREATED)
    public PropertySaleResponse record(@CallerEmail String email, @Valid @RequestBody PropertySaleRequest request) {
        return propertySaleService.record(UserMail.from(email), request);
    }

    /** The same removal, answering the sale removed (W-933). */
    @DeleteMapping("/property-sales/{id}")
    public PropertySaleResponse remove(@CallerEmail String email, @PathVariable String id) {
        return propertySaleService.remove(UserMail.from(email), id);
    }

    /** @param search kept where each of its words is in the property's name, how it was acquired, its kind, or the day it was bought or sold (W-729) */
    @GetMapping("/properties/sales")
    public PagedModel<PropertySaleResponse> sales(@CallerEmail String email, @RequestParam Optional<String> search,
            @RequestParam Optional<AcquisitionMode> acquisitionMode, Pageable pageable) {
        return new PagedModel<>(propertySaleService.sales(UserMail.from(email), search, acquisitionMode, pageable));
    }

    /** The same search's totals over every page (W-837). */
    @GetMapping("/properties/sales/totals")
    public PropertySaleTotals totals(@CallerEmail String email, @RequestParam Optional<String> search,
            @RequestParam Optional<AcquisitionMode> acquisitionMode) {
        return propertySaleService.totals(UserMail.from(email), search, acquisitionMode);
    }

    @DeleteMapping("/properties/sales/{id}")
    public String removeSale(@CallerEmail String email, @PathVariable String id) {
        return propertySaleService.removeSale(UserMail.from(email), id);
    }
}
