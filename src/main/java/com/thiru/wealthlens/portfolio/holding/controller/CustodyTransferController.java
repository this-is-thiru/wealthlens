package com.thiru.wealthlens.portfolio.holding.controller;

import com.thiru.wealthlens.portfolio.holding.dto.CustodyTransferRequest;
import com.thiru.wealthlens.portfolio.holding.dto.CustodyTransferResponse;
import com.thiru.wealthlens.portfolio.holding.service.CustodyTransferService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Own-account inter-broker custody transfers (W-525a): record, list and undo. */
@RequiredArgsConstructor
@MeApi
@RequestMapping("/custody-transfers")
@RestController
public class CustodyTransferController {

    private final CustodyTransferService custodyTransferService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CustodyTransferResponse record(@CallerEmail String email, @Valid @RequestBody CustodyTransferRequest request) {
        return custodyTransferService.record(UserMail.from(email), request);
    }

    @GetMapping
    public List<CustodyTransferResponse> transfers(@CallerEmail String email,
                                                   @RequestParam(required = false) String accountHolderId,
                                                   @RequestParam(required = false) String stockCode,
                                                   @RequestParam(defaultValue = "false") boolean includeVoided) {
        return custodyTransferService.list(UserMail.from(email), accountHolderId, stockCode, includeVoided);
    }

    @DeleteMapping("/{id}")
    public CustodyTransferResponse undo(@CallerEmail String email, @PathVariable String id) {
        return custodyTransferService.voidTransfer(UserMail.from(email), id);
    }
}
