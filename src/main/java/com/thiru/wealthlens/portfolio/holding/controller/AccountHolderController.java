package com.thiru.wealthlens.portfolio.holding.controller;

import com.thiru.wealthlens.portfolio.holding.dto.AccountHolderMergeEffect;
import com.thiru.wealthlens.portfolio.holding.dto.AccountHolderMergeRequest;
import com.thiru.wealthlens.portfolio.holding.dto.AccountHolderRequest;
import com.thiru.wealthlens.portfolio.holding.dto.AccountHolderResponse;
import com.thiru.wealthlens.portfolio.holding.dto.BrokerHolderResetRequest;
import com.thiru.wealthlens.portfolio.holding.dto.BrokerHolderResetResponse;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.holding.service.BrokerHolderResetService;
import com.thiru.wealthlens.portfolio.holding.service.HolderChangePreview;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The login's account holders, whose ids every trade, import, charge account and tax profile names (W-502a, D-1273). */
@RequiredArgsConstructor
@MeApi
@RestController
@RequestMapping("/account-holders")
public class AccountHolderController {

    private final AccountHolders accountHolders;
    private final BrokerHolderResetService brokerHolderResetService;
    private final HolderChangePreview holderChangePreview;

    @GetMapping
    public List<AccountHolderResponse> holders(@CallerEmail String email) {
        return accountHolders.list(email).stream().map(AccountHolderResponse::from).toList();
    }

    @PostMapping
    public AccountHolderResponse register(@CallerEmail String email, @Valid @RequestBody AccountHolderRequest request) {
        return AccountHolderResponse.from(accountHolders.register(email, request.name()));
    }

    @PutMapping("/{id}")
    public AccountHolderResponse rename(@CallerEmail String email, @PathVariable String id,
            @Valid @RequestBody AccountHolderRequest request) {
        return AccountHolderResponse.from(accountHolders.rename(email, id, request.name()));
    }

    @PostMapping("/{id}/merge")
    public AccountHolderResponse merge(@CallerEmail String email, @PathVariable String id,
            @Valid @RequestBody AccountHolderMergeRequest request) {
        return AccountHolderResponse.from(accountHolders.merge(email, id, request.intoId()));
    }

    /** What a merge would move, or its refusal, and nothing kept (W-746). */
    @PostMapping("/{id}/merge/preview")
    public AccountHolderMergeEffect previewMerge(@CallerEmail String email, @PathVariable String id,
            @Valid @RequestBody AccountHolderMergeRequest request) {
        return holderChangePreview.ofMerge(email, id, request.intoId());
    }

    /** What a reset would delete, or its refusal, and nothing deleted (W-745). */
    @PostMapping("/{holderId}/brokers/{broker}/reset/preview")
    public BrokerHolderResetResponse previewReset(@CallerEmail String email, @PathVariable String holderId, @PathVariable BrokerName broker) {
        return holderChangePreview.ofReset(email, holderId, broker);
    }

    @PostMapping("/{holderId}/brokers/{broker}/reset")
    public BrokerHolderResetResponse resetBrokerHolder(@CallerEmail String email,
            @PathVariable String holderId, @PathVariable BrokerName broker,
            @Valid @RequestBody BrokerHolderResetRequest request) {
        return brokerHolderResetService.reset(email, holderId, broker, request.confirmHolderName());
    }
}
