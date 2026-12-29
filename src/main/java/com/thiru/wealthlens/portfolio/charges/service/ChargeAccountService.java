package com.thiru.wealthlens.portfolio.charges.service;

import com.thiru.wealthlens.portfolio.charges.dto.DematAccountRefusal;
import com.thiru.wealthlens.portfolio.charges.dto.DematAccountRefusal.Reason;
import com.thiru.wealthlens.portfolio.charges.dto.request.ChargeAccountChanges;
import com.thiru.wealthlens.portfolio.charges.dto.request.ChargeAccountRequest;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeAccountEntity;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeAccountRepository;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.shared.dto.enums.EntityStatus;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The demat accounts an annual-maintenance charge is billed against.
 *
 * <p>A user may hold several accounts with one broker, and maintenance is levied per account — so
 * the account is what carries the billing watermark, not the user.
 */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class ChargeAccountService {

    private final ChargeAccountRepository chargeAccountRepository;
    private final AccountHolders accountHolders;

    /**
     * Registers the account a caller describes, held by the holder its id names, or the caller's own (W-502a).
     *
     * @throws BadRequestException if the broker and number are already registered: a second entry changed the first unasked (W-772)
     */
    public ChargeAccountEntity register(String email, ChargeAccountRequest request) {
        ChargeAccountEntity account = request.asAccount(email,
                accountHolders.resolve(email, Optional.ofNullable(request.accountHolderId())));
        if (account.getStatus() == null) {
            account.setStatus(EntityStatus.ACTIVE);
        }
        if (chargeAccountRepository.findByEmailAndBrokerNameAndDematAccountId(email, account.getBrokerName(), account.getDematAccountId())
                .isPresent()) {
            throw DematAccountRefusal.of(Reason.ALREADY_REGISTERED, "This demat account is already registered; change it instead of adding it again");
        }
        return chargeAccountRepository.save(account);
    }

    /**
     * Changes a registered account. Its billing history is kept: resetting the watermark would make every period already charged billable
     * again, and a second maintenance charge is indistinguishable from a first one once written.
     *
     * @throws BadRequestException if the caller has no such account
     */
    public ChargeAccountEntity change(String email, String accountId, ChargeAccountChanges changes) {
        ChargeAccountEntity account = chargeAccountRepository.findById(accountId).filter(found -> found.getEmail().equals(email))
                .orElseThrow(() -> DematAccountRefusal.of(Reason.NOT_ON_FILE, "You have no such demat account"));
        account.setAccountHolderId(accountHolders.resolve(email, Optional.of(changes.accountHolderId())).getId());
        account.setPlanCode(changes.planCode());
        account.setOpenedOn(changes.openedOn());
        account.setAmcFrequency(changes.amcFrequency());
        account.setStatus(changes.status());
        return chargeAccountRepository.save(account);
    }

    public List<ChargeAccountEntity> findByEmail(String email) {
        return chargeAccountRepository.findByEmail(email);
    }

    public void deleteByEmail(String email) {
        chargeAccountRepository.deleteByEmail(email);
    }
}
