package com.thiru.wealthlens.portfolio.holding.service;

import com.thiru.wealthlens.portfolio.holding.dto.OpenLot;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.trade.dto.TradeHolder;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.modulith.NamedInterface;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Answers what a holder still holds, lot by lot, so no other module reads the stored lots (W-693). */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
@NamedInterface(name = "holdings", propagate = false)
public class OpenLotsService {

    private final PortfolioRepository portfolioRepository;
    private final AccountHolders accountHolders;

    /** The lots of {@code email} that {@code holder} takes with something still held, oldest first. */
    public List<OpenLot> openLots(String email, TradeHolder holder) {
        List<AssetEntity> held = portfolioRepository.findByEmail(email).stream()
                .filter(lot -> lot.getQuantity() != null && lot.getQuantity() > 0)
                .filter(lot -> holder.includes(lot.getAccountHolderId())).toList();
        Map<String, String> names = accountHolders.names(held.stream().map(AssetEntity::getAccountHolderId).toList());
        return held.stream().map(lot -> openLot(lot, Optional.ofNullable(names.get(lot.getAccountHolderId())))).toList();
    }

    private static OpenLot openLot(AssetEntity lot, Optional<String> holderName) {
        return new OpenLot(lot.getStockCode(), lot.getAssetType(), lot.getQuantity(), lot.getTransactionDate(),
                Optional.ofNullable(lot.getExchangeName()), Optional.ofNullable(lot.getBrokerName()), holderName);
    }
}
