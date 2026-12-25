package com.thiru.wealthlens.portfolio.trade.controller;

import com.thiru.wealthlens.portfolio.trade.dto.TransactionResponse;
import com.thiru.wealthlens.portfolio.trade.service.TransactionService;
import com.thiru.wealthlens.shared.dto.BulkGetRequest;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import jakarta.validation.Valid;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RequiredArgsConstructor
@MeApi
@RequestMapping("/transactions")
@RestController
public class TransactionController {
    private final TransactionService transactionService;

    @PostMapping("/search")
    public PagedModel<TransactionResponse> getUserTransaction(@CallerEmail String email, @Valid @RequestBody BulkGetRequest bulkGetRequest,
            Pageable pageable) {
        return new PagedModel<>(transactionService.userTransactions(UserMail.from(email), bulkGetRequest.getQueryFilters(), pageable));
    }

    /** @param search kept where each of its words is in the stock's code or name, the broker, buy or sell, or the day (W-683) */
    @GetMapping
    public PagedModel<TransactionResponse> getUserTransaction(@CallerEmail String email, @RequestParam Optional<String> search, Pageable pageable) {
        return new PagedModel<>(transactionService.getAllUserTransactions(UserMail.from(email), search, pageable));
    }
}
