package com.thiru.wealthlens.portfolio.trade.controller;

import com.thiru.wealthlens.portfolio.trade.dto.PropertySaleRequest;
import com.thiru.wealthlens.portfolio.trade.dto.PropertySaleResponse;
import com.thiru.wealthlens.portfolio.trade.service.PropertySaleService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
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

    @GetMapping("/properties/sales")
    public PagedModel<PropertySaleResponse> sales(@CallerEmail String email, Pageable pageable) {
        return new PagedModel<>(propertySaleService.sales(UserMail.from(email), pageable));
    }

    @DeleteMapping("/properties/sales/{id}")
    public String removeSale(@CallerEmail String email, @PathVariable String id) {
        return propertySaleService.removeSale(UserMail.from(email), id);
    }
}
