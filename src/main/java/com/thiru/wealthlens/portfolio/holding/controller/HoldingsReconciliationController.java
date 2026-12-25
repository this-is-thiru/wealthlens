package com.thiru.wealthlens.portfolio.holding.controller;

import com.thiru.wealthlens.portfolio.holding.dto.HoldingsReconciliation;
import com.thiru.wealthlens.portfolio.holding.service.HoldingsReconciliationService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * A broker's holdings statement set beside the caller's own open lots (W-355a, D-1181 C1a). Read-only, so a POST only because the
 * statement is an upload. The holder is named by the caller, since no statement is read for it.
 */
@RequiredArgsConstructor
@MeApi
@RestController
public class HoldingsReconciliationController {

    private final HoldingsReconciliationService holdingsReconciliationService;

    @PostMapping("/holdings/reconciliations")
    public HoldingsReconciliation reconcile(@CallerEmail String email, @RequestParam("file") MultipartFile file,
                                            @RequestParam("brokerName") BrokerName brokerName,
                                            @RequestParam("accountHolderId") Optional<String> accountHolderId) {
        return holdingsReconciliationService.reconcile(UserMail.from(email), brokerName, accountHolderId, file);
    }
}
