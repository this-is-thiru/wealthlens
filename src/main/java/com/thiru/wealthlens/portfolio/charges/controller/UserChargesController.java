package com.thiru.wealthlens.portfolio.charges.controller;

import com.thiru.wealthlens.portfolio.charges.dto.enums.ReconciliationRowKind;
import com.thiru.wealthlens.portfolio.charges.dto.request.ChargeHistoryFilter;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeBreakdownResponse;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeReconciliationResponse;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeReconciliationTotals;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeTotalsResponse;
import com.thiru.wealthlens.portfolio.charges.dto.response.UserChargeResponse;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.charges.service.ChargeReconciliationService;
import com.thiru.wealthlens.portfolio.charges.service.ChargeTotalsService;
import com.thiru.wealthlens.portfolio.charges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentLabel;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * What a user was actually charged.
 */
@RequiredArgsConstructor
@MeApi
@RequestMapping("/user-charges")
@RestController
public class UserChargesController {

    private final UserChargeService userChargeService;
    private final ChargeReconciliationService chargeReconciliationService;
    private final ChargeTotalsService chargeTotalsService;
    private final AccountHolders accountHolders;
    private final InstrumentService instrumentService;

    /** Charge history, newest first. */
    @GetMapping
    public PagedModel<UserChargeResponse> history(@CallerEmail String email, @ParameterObject ChargeHistoryFilter filter, Pageable pageable) {
        Page<UserChargeEntity> charges = userChargeService.searchHistory(email, filter, pageable);
        Map<String, String> names = accountHolders.names(charges.map(UserChargeEntity::getAccountHolderId).getContent());
        Map<String, InstrumentLabel> labels = instrumentService.labelsOf(UserChargeEntity.stockCodes(charges.getContent()));
        return new PagedModel<>(charges.map(charge -> UserChargeResponse.from(charge, names, labels)));
    }

    /** What the history adds up to over the same filters, so its table can be read a page at a time (W-648, W-743). */
    @GetMapping("/totals")
    public ChargeTotalsResponse totals(@CallerEmail String email, @ParameterObject ChargeHistoryFilter filter) {
        return chargeTotalsService.totals(email, filter);
    }

    /** The contract note for one trade, line by line. */
    @GetMapping("/transaction/{transactionId}")
    public ChargeBreakdownResponse contractNote(@CallerEmail String email, @PathVariable String transactionId) {
        return ChargeBreakdownResponse.from(userChargeService.findForTransaction(email, transactionId),
                chargeReconciliationService.enteredCharges(email, transactionId));
    }

    /**
     * Trades whose charges could not be fully assessed — no rate card for the period, no instrument
     * profile, or a provisional computation.
     *
     * <p>Worth an endpoint rather than a log line. Backfilling several years crosses periods with no
     * card on file, and a warning that scrolls away leaves a portfolio quietly under-costed.
     */
    @GetMapping("/gaps")
    public List<UserChargeResponse> gaps(@CallerEmail String email) {
        List<UserChargeEntity> gaps = userChargeService.findGaps(email);
        Map<String, String> names = accountHolders.names(gaps.stream().map(UserChargeEntity::getAccountHolderId).toList());
        Map<String, InstrumentLabel> labels = instrumentService.labelsOf(UserChargeEntity.stockCodes(gaps));
        return gaps.stream().map(charge -> UserChargeResponse.from(charge, names, labels)).toList();
    }

    /**
     * What the engine computed against what the user entered, per trade, with the difference.
     *
     * <p>A V2 buy's lot costs the computed total when the engine has a figure, else the charges entered,
     * so a delta here is a difference in what a lot cost; this is where the two are compared.
     *
     * <p>Rows the engine could not price, rows whose transaction is gone, and rows with no charge entered are listed
     * with a note and left out of the totals. Subtracting any of them produces a figure that reads as a defect and is
     * not one.
     */
    @GetMapping("/reconciliation")
    public ChargeReconciliationResponse reconciliation(@CallerEmail String email) {
        return chargeReconciliationService.reconcile(email);
    }

    /** What {@link #reconciliation} adds up to, so its rows can be read a page at a time (W-665). */
    @GetMapping("/reconciliation/totals")
    public ChargeReconciliationTotals reconciliationTotals(@CallerEmail String email) {
        return ChargeReconciliationTotals.of(chargeReconciliationService.reconcile(email));
    }

    /**
     * The rows of {@link #reconciliation}, newest first, a page at a time (W-665).
     *
     * @param only the rows of one kind; every row when left out
     */
    @GetMapping("/reconciliation/rows")
    public PagedModel<ChargeReconciliationResponse.Row> reconciliationRows(@CallerEmail String email,
            @RequestParam Optional<ReconciliationRowKind> only, Pageable pageable) {
        return new PagedModel<>(chargeReconciliationService.rows(email, only, pageable));
    }
}
