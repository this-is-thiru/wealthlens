package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.portfolio.dto.BrokerImportStartRequest;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.entity.BrokerImportStartEntity;
import com.thiru.wealthlens.portfolio.repository.BrokerImportStartRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.LocalDate;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Where a user's broker imports start (W-440c1, D-1057 C8a). Trades before the date were entered by hand, and a broker's file names
 * them differently, so they cannot be recognised as already recorded; the import refuses them instead. Set once: moving the date
 * would let an import record a hand-entered trade again, so a different date is a runbook correction, never a call.
 */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class BrokerImportStartService {

    private final BrokerImportStartRepository brokerImportStartRepository;
    private final AccountHolders accountHolders;

    public String setStart(UserMail userMail, BrokerImportStartRequest request) {
        AccountHolderEntity holder = accountHolders.resolve(userMail.getEmail(), Optional.ofNullable(request.accountHolderId()));
        Optional<BrokerImportStartEntity> onFile = brokerImportStartRepository.findByEmailAndBrokerNameAndAccountHolderId(
                userMail.getEmail(), request.brokerName(), holder.getId());
        if (onFile.isPresent()) {
            LocalDate startsOn = onFile.get().getStartsOn();
            if (!startsOn.equals(request.startsOn())) {
                throw new BadRequestException("Imports from " + request.brokerName() + " for this account holder already start on "
                        + startsOn + "; a different date is a correction, not a change made here");
            }
            return "Imports from " + request.brokerName() + " for " + holder.getName() + " start on " + startsOn;
        }
        BrokerImportStartEntity start = new BrokerImportStartEntity();
        start.setEmail(userMail.getEmail());
        start.setBrokerName(request.brokerName());
        start.setAccountHolderId(holder.getId());
        start.setAccountHolder(holder.getName());
        start.setStartsOn(request.startsOn());
        brokerImportStartRepository.save(start);
        return "Imports from " + request.brokerName() + " for " + holder.getName() + " start on " + request.startsOn();
    }

    @Transactional(readOnly = true)
    public Optional<LocalDate> startOf(UserMail userMail, BrokerName brokerName, String accountHolderId) {
        return brokerImportStartRepository.findByEmailAndBrokerNameAndAccountHolderId(userMail.getEmail(), brokerName, accountHolderId)
                .map(BrokerImportStartEntity::getStartsOn);
    }

    public void deleteByEmail(String email) {
        brokerImportStartRepository.deleteByEmail(email);
    }
}
