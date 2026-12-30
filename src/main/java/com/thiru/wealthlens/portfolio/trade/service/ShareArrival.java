package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.holding.dto.CustodyTransferRequest;
import com.thiru.wealthlens.portfolio.holding.dto.CustodyTransferResponse;
import com.thiru.wealthlens.portfolio.holding.dto.SecurityMovementRequest;
import com.thiru.wealthlens.portfolio.holding.dto.SecurityMovementResponse;
import com.thiru.wealthlens.portfolio.holding.service.CustodyTransferService;
import com.thiru.wealthlens.portfolio.holding.service.SecurityMovementService;
import com.thiru.wealthlens.portfolio.trade.dto.PendingTradeResponse;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Names the waiting trades recorded when shares arrive. The recording service must commit and its after-commit
 * listener must finish between the two reads, so this service stays outside the recording transaction.
 */
@Service
@RequiredArgsConstructor
public class ShareArrival {

    private final PendingTradeRepository pendingTradeRepository;
    private final PendingTradeService pendingTradeService;
    private final SecurityMovementService securityMovementService;
    private final CustodyTransferService custodyTransferService;

    public SecurityMovementResponse record(UserMail user, SecurityMovementRequest request) {
        List<String> waiting = waitingIds(user, request.stockCode());
        SecurityMovementResponse movement = securityMovementService.record(user, request);
        return securityMovementService.named(List.of(movement)).getFirst().withReleased(released(user, waiting));
    }

    public CustodyTransferResponse record(UserMail user, CustodyTransferRequest request) {
        List<String> waiting = waitingIds(user, request.stockCode());
        CustodyTransferResponse transfer = custodyTransferService.record(user, request);
        return custodyTransferService.named(List.of(transfer)).getFirst().withReleased(released(user, waiting));
    }

    private List<String> waitingIds(UserMail user, String stockCode) {
        return pendingTradeRepository.findIdsByEmailAndStockCodeAndStatus(user.getEmail(), stockCode, PendingTradeStatus.PENDING);
    }

    private List<PendingTradeResponse> released(UserMail user, List<String> waiting) {
        return pendingTradeService.asStored(user, waiting).stream()
                .filter(trade -> trade.status() == PendingTradeStatus.RECORDED)
                .toList();
    }
}
