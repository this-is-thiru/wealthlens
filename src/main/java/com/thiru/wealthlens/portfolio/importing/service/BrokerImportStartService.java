package com.thiru.wealthlens.portfolio.importing.service;

import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerImportStartRequest;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerImportStartResponse;
import com.thiru.wealthlens.portfolio.importing.dto.ImportRefusal;
import com.thiru.wealthlens.portfolio.importing.entity.BrokerImportStartEntity;
import com.thiru.wealthlens.portfolio.importing.repository.BrokerImportStartRepository;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.service.HeldTradeService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Where a user's broker imports start. An earlier upload may move the date when no hand entry predates the current start.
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
                throw ImportRefusal.onDay(ImportRefusal.Reason.IMPORT_START_ALREADY_SET, startsOn, "Imports from " + request.brokerName()
                        + " for this account holder already start on " + startsOn + "; a different date is a correction, not a change made here");
            }
            return "Imports from " + request.brokerName() + " for " + holder.getName() + " start on " + startsOn;
        }
        BrokerImportStartEntity start = new BrokerImportStartEntity();
        start.setEmail(userMail.getEmail());
        start.setBrokerName(request.brokerName());
        start.setAccountHolderId(holder.getId());
        start.setStartsOn(request.startsOn());
        brokerImportStartRepository.save(start);
        return "Imports from " + request.brokerName() + " for " + holder.getName() + " start on " + request.startsOn();
    }

    /** Every start this user has set, one for each broker and holder. */
    @Transactional(readOnly = true)
    public List<BrokerImportStartResponse> starts(UserMail userMail) {
        List<BrokerImportStartEntity> starts = brokerImportStartRepository.findByEmailOrderByBrokerNameAscAccountHolderIdAsc(userMail.getEmail());
        Map<String, String> holders = accountHolders.names(starts.stream().map(BrokerImportStartEntity::getAccountHolderId).collect(Collectors.toSet()));
        return starts.stream().map(start -> BrokerImportStartResponse.from(start, holders.get(start.getAccountHolderId()))).toList();
    }

    @Transactional(readOnly = true)
    public Optional<LocalDate> startOf(UserMail userMail, BrokerName brokerName, String accountHolderId) {
        return brokerImportStartRepository.findByEmailAndBrokerNameAndAccountHolderId(userMail.getEmail(), brokerName, accountHolderId)
                .map(BrokerImportStartEntity::getStartsOn);
    }

    public LocalDate requireStart(UserMail user, BrokerName broker, String holder) {
        return startOf(user, broker, holder).orElseThrow(() ->
                ImportRefusal.of(ImportRefusal.Reason.IMPORT_START_NOT_SET, "No import start is set for " + broker + " and this account holder"
                        + ": set it at PUT /api/v1/me/portfolio/broker-import-starts first"));
    }

    @Transactional(readOnly = true)
    void requireNoHandEntry(UserMail user, BrokerName broker, String holder, LocalDate start) {
        brokerImportStartRepository.earliestHandEntry(user.getEmail(), broker.name(), holder, start, HeldTradeService.IMPORT_KEY_PREFIX)
                .ifPresent(entry -> {
                    throw ImportRefusal.onDay(ImportRefusal.Reason.HAND_ENTRY_BEFORE_START, entry.getEntryDate(), "Import start " + start + " cannot move earlier: "
                            + entry.getKind() + " " + entry.getId() + " on " + entry.getEntryDate() + " was entered by hand");
                });
    }

    /** Called before any reads or writes in the transaction that would move the start. */
    Optional<String> moveEarlier(UserMail user, BrokerName broker, String holder, LocalDate date) {
        brokerImportStartRepository.lockHandEntryTables();
        LocalDate start = requireStart(user, broker, holder);
        if (!date.isBefore(start)) {
            return Optional.empty();
        }
        requireNoHandEntry(user, broker, holder, start);
        int moved = brokerImportStartRepository.moveEarlier(user.getEmail(), broker, holder, date);
        return moved == 0 ? Optional.empty() : Optional.of("Import start moved from " + start + " to " + date);
    }

    public void deleteByEmail(String email) {
        brokerImportStartRepository.deleteByEmail(email);
    }
}
