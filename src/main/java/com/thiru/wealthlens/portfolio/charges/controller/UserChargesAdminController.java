package com.thiru.wealthlens.portfolio.charges.controller;

import com.thiru.wealthlens.portfolio.charges.dto.enums.ReconciliationRowKind;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeBreakdownResponse;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeReconciliationResponse;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeReconciliationTotals;
import com.thiru.wealthlens.portfolio.charges.dto.response.UserChargeResponse;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.charges.service.ChargeReconciliationService;
import com.thiru.wealthlens.portfolio.charges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentLabel;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.shared.web.AdminApi;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * One user's charges, read by the owner when something looks wrong (runbook §4.4 in tag docs-history-m5, D-855 C3a): the gaps, a trade's contract note and
 * the reconciliation, as {@link UserChargesController} gives them to the user.
 */
@RequiredArgsConstructor
@AdminApi
@RequestMapping("/user-charges/users/{email}")
@RestController
public class UserChargesAdminController {

    private final UserChargeService userChargeService;
    private final ChargeReconciliationService chargeReconciliationService;
    private final AccountHolders accountHolders;
    private final InstrumentService instrumentService;

    @PreAuthorize("hasRole('SUPER_USER')")
    @GetMapping("/transaction/{transactionId}")
    public ChargeBreakdownResponse contractNote(@PathVariable String email, @PathVariable String transactionId) {
        return ChargeBreakdownResponse.from(userChargeService.findForTransaction(email, transactionId),
                chargeReconciliationService.enteredCharges(email, transactionId));
    }

    @PreAuthorize("hasRole('SUPER_USER')")
    @GetMapping("/gaps")
    public List<UserChargeResponse> gaps(@PathVariable String email) {
        List<UserChargeEntity> gaps = userChargeService.findGaps(email);
        Map<String, String> names = accountHolders.names(gaps.stream().map(UserChargeEntity::getAccountHolderId).toList());
        Map<String, InstrumentLabel> labels = instrumentService.labelsOf(UserChargeEntity.stockCodes(gaps));
        return gaps.stream().map(charge -> UserChargeResponse.from(charge, names, labels)).toList();
    }

    @PreAuthorize("hasRole('SUPER_USER')")
    @GetMapping("/reconciliation")
    public ChargeReconciliationResponse reconciliation(@PathVariable String email) {
        return chargeReconciliationService.reconcile(email);
    }

    @PreAuthorize("hasRole('SUPER_USER')")
    @GetMapping("/reconciliation/totals")
    public ChargeReconciliationTotals reconciliationTotals(@PathVariable String email) {
        return ChargeReconciliationTotals.of(chargeReconciliationService.reconcile(email));
    }

    /** @param only the rows of one kind; every row when left out */
    @PreAuthorize("hasRole('SUPER_USER')")
    @GetMapping("/reconciliation/rows")
    public PagedModel<ChargeReconciliationResponse.Row> reconciliationRows(@PathVariable String email,
            @RequestParam Optional<ReconciliationRowKind> only, Pageable pageable) {
        return new PagedModel<>(chargeReconciliationService.rows(email, only, pageable));
    }
}
