package com.thiru.wealthlens.portfolio.controller;

import com.thiru.wealthlens.portfolio.dto.TransactionResponse;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.service.AccountHolders;
import com.thiru.wealthlens.portfolio.service.TemporaryTransactionService;
import com.thiru.wealthlens.portfolio.service.TradeCollisionRetry;
import com.thiru.wealthlens.shared.dto.RedriveResult;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.util.collection.TJsonMapper;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;


@MeApi
@RequestMapping("/temporary-transactions")
@RestController
@RequiredArgsConstructor
public class TemporaryTransactionsController {

    private final TradeCollisionRetry tradeCollisionRetry;
    private final TemporaryTransactionService temporaryTransactionService;
    private final AccountHolders accountHolders;

    @GetMapping
    public List<TransactionResponse> getAllTemporaryTransactions(@CallerEmail String email) {
        List<TransactionEntity> transactions = temporaryTransactionService.getAllTemporaryTransactions(UserMail.from(email));
        Map<String, String> names = accountHolders.names(transactions.stream().map(TransactionEntity::getAccountHolderId).toList());
        return transactions.stream().map(transaction -> response(transaction, names)).toList();
    }

    /**
     * The id is carried by hand: {@code TransactionEntity.id} is {@code @JsonIgnore}, so the copy through JSON drops it. The holder's
     * name is the register's, the one place it is kept (W-502b).
     */
    private static TransactionResponse response(TransactionEntity transaction, Map<String, String> holderNames) {
        TransactionResponse response = TJsonMapper.copy(transaction, TransactionResponse.class);
        response.setTransactionId(transaction.getId());
        response.setAccountHolder(holderNames.get(transaction.getAccountHolderId()));
        return response;
    }

    @PostMapping("/redrive")
    public RedriveResult redriveTemporaryTransactions(@CallerEmail String email) {
        return tradeCollisionRetry.redriveTemporaryTransactions(UserMail.from(email));
    }
}
