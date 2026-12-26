package com.thiru.wealthlens.portfolio.charges.controller;

import com.thiru.wealthlens.portfolio.charges.dto.request.ChargeAccountChanges;
import com.thiru.wealthlens.portfolio.charges.dto.request.ChargeAccountRequest;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeAccountResponse;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeAccountEntity;
import com.thiru.wealthlens.portfolio.charges.service.AmcChargeService;
import com.thiru.wealthlens.portfolio.charges.service.ChargeAccountService;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * A user's broker accounts, registered for AMC and account-opening charges. The AMC cycle that bills them runs against every account
 * of a frequency at once, so it is an admin's, in {@code AmcCycleController} (D-855 C6a).
 */
@RequiredArgsConstructor
@MeApi
@RequestMapping("/charge-accounts")
@RestController
public class ChargeAccountController {

    private final ChargeAccountService chargeAccountService;
    private final AccountHolders accountHolders;
    private final AmcChargeService amcChargeService;

    /** Registers a demat account for AMC and account-opening charges. */
    @PostMapping
    public ChargeAccountResponse register(@CallerEmail String email, @Valid @RequestBody ChargeAccountRequest account) {
        return named(chargeAccountService.register(email, account));
    }

    /** Changes a registered account; what it was billed stays (W-772). */
    @PutMapping("/{accountId}")
    public ChargeAccountResponse change(@CallerEmail String email, @PathVariable String accountId,
            @Valid @RequestBody ChargeAccountChanges changes) {
        return named(chargeAccountService.change(email, accountId, changes));
    }

    @GetMapping
    public List<ChargeAccountResponse> accounts(@CallerEmail String email) {
        List<ChargeAccountEntity> accounts = chargeAccountService.findByEmail(email);
        Map<String, String> names = accountHolders.names(accounts.stream().map(ChargeAccountEntity::getAccountHolderId).toList());
        return accounts.stream().map(account -> ChargeAccountResponse.from(account, names, amcChargeService.nextFee(account))).toList();
    }

    private ChargeAccountResponse named(ChargeAccountEntity account) {
        return ChargeAccountResponse.from(account, accountHolders.names(List.of(account.getAccountHolderId())), Optional.empty());
    }
}
