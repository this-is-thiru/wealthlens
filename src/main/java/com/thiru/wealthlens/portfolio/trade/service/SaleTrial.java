package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.charges.repository.UserChargeRepository;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.FundShares;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentFundSharesRequest;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentFundSharesService;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.SaleToTry;
import com.thiru.wealthlens.portfolio.trade.dto.TradeHolder;
import com.thiru.wealthlens.portfolio.trade.dto.TradeRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.TriedSale;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.modulith.NamedInterface;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Lets a caller read the portfolio as it would stand after a sale (W-957): the sale itself, run in a transaction that is always rolled
 * back, so its lots, charges and refusals are those of making it.
 */
@Service
@Log4j2
@RequiredArgsConstructor
@NamedInterface(name = "gains", propagate = false)
public class SaleTrial {

    private final PortfolioService portfolioService;
    private final TradeCollisionRetry tradeCollisionRetry;
    private final PortfolioRepository portfolioRepository;
    private final UserChargeRepository userChargeRepository;
    private final InstrumentFundSharesService instrumentFundSharesService;
    private final PlatformTransactionManager transactionManager;

    /**
     * What {@code read} answers while {@code holder} has made the sale; nothing of the sale is kept. Never called inside a transaction,
     * which would be undone with it.
     */
    public <R> R whileSold(String email, TradeHolder holder, SaleToTry sale, Function<TriedSale, R> read) {
        return whileAllSold(email, holder, List.of(sale), tried -> read.apply(tried.getFirst()));
    }

    /** {@link #whileSold} with several sales made one after the other, each answered in the order given (W-960). */
    public <R> R whileAllSold(String email, TradeHolder holder, List<SaleToTry> sales, Function<List<TriedSale>, R> read) {
        R answer = tradeCollisionRetry.attempt(() -> new TransactionTemplate(transactionManager).execute(status -> {
            status.setRollbackOnly();
            Map<String, Optional<String>> fundSharesFrom = new HashMap<>();
            return read.apply(sales.stream().map(sale -> sell(UserMail.from(email), holder, sale, fundSharesFrom)).toList());
        }));
        log.info("Sales of {} were tried; nothing of them was kept", sales.stream().map(SaleToTry::stockCode).toList());
        return answer;
    }

    private TriedSale sell(UserMail userMail, TradeHolder holder, SaleToTry sale, Map<String, Optional<String>> fundSharesFrom) {
        List<AssetEntity> lots = portfolioRepository.findByHolding(userMail.getEmail(), sale.stockCode(), sale.brokerName(), holder.accountHolderId());
        if (lots.isEmpty()) {
            throw TradeRefusal.shortOfShares(new TradeRefusal.Shortage(0, sale.quantity().orElse(0.0), Optional.empty(), Optional.empty()),
                    "No " + sale.stockCode() + " is held with " + sale.brokerName() + ", so none can be sold");
        }
        Optional<String> estimatedFrom = fundSharesFrom.computeIfAbsent(sale.stockCode(), _ -> estimateFundShares(sale));
        PortfolioService.RecordedTrial made = portfolioService.recordTriedSale(userMail, requestOf(holder, sale, lots.getFirst()));
        boolean priced = userChargeRepository.findByEmailAndTransactionId(userMail.getEmail(), made.transactionId())
                .filter(charged -> !charged.getResolution().isUnresolved()).isPresent();
        return new TriedSale(made.transactionId(), made.lotIds(), priced, estimatedFrom);
    }

    /**
     * A fund's shares are an average known only once the year has ended, so a year with none registered takes the last registered year's
     * before it while the sale is tried; a sale really made waits for its own year's.
     */
    private Optional<String> estimateFundShares(SaleToTry sale) {
        FinancialYear year = FinancialYear.containing(sale.soldOn());
        Map<FinancialYear, FundShares> registered = instrumentFundSharesService.sharesByYear(List.of(sale.stockCode()))
                .getOrDefault(sale.stockCode(), Map.of());
        Optional<FinancialYear> before = registered.keySet().stream().filter(known -> known.startYear() < year.startYear())
                .max(Comparator.comparingInt(FinancialYear::startYear));
        if (registered.containsKey(year) || before.isEmpty()) {
            return Optional.empty();
        }
        FundShares shares = registered.get(before.get());
        instrumentFundSharesService.register(List.of(new InstrumentFundSharesRequest(sale.stockCode(), year.label(),
                shares.listedEquityBasisPoints(), shares.debtAndMoneyMarketBasisPoints(), shares.exchangeTradedFundUnitsBasisPoints(),
                shares.exchangeTradedFundEquityBasisPoints(), shares.debtFundUnitsBasisPoints())));
        return before.map(FinancialYear::label);
    }

    private static AssetRequest requestOf(TradeHolder holder, SaleToTry sale, AssetEntity held) {
        AssetRequest request = new AssetRequest();
        request.setAccountHolderId(holder.accountHolderId());
        request.setStockCode(sale.stockCode());
        request.setStockName(held.getStockName());
        request.setAssetType(held.getAssetType());
        request.setMaturityDate(held.getMaturityDate());
        request.setBrokerName(sale.brokerName());
        request.setExchangeName(sale.exchangeName());
        request.setTransactionType(TransactionType.SELL);
        request.setQuantity(sale.quantity().orElse(null));
        request.setPrice(sale.price());
        request.setTransactionDate(sale.soldOn());
        return request;
    }
}
