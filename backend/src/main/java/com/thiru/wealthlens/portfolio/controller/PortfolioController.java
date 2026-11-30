package com.thiru.wealthlens.portfolio.controller;

import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.AssetResponse;
import com.thiru.wealthlens.portfolio.dto.ErasureReport;
import com.thiru.wealthlens.portfolio.dto.ProfitAndLossResponse;
import com.thiru.wealthlens.portfolio.service.PortfolioQueryService;
import com.thiru.wealthlens.portfolio.service.TradeCollisionRetry;
import com.thiru.wealthlens.portfolio.service.UserRecordsErasureService;
import com.thiru.wealthlens.shared.dto.BulkGetRequest;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.util.collection.TJsonMapper;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RequiredArgsConstructor
@RestController()
@MeApi
public class PortfolioController {

    static final String HELD_TRADES_HEADER = "X-Held-Trades";

    private final PortfolioQueryService portfolioQueryService;
    private final UserRecordsErasureService userRecordsErasureService;
    private final TradeCollisionRetry tradeCollisionRetry;

    @PostMapping("/transaction")
    public String addTransaction(@CallerEmail String email, @Valid @RequestBody AssetRequest assetRequest) {
        return tradeCollisionRetry.addTransaction(UserMail.from(email), assetRequest);
    }

    @PostMapping("/transaction/v2")
    public ResponseEntity<String> addTransactionV2(@CallerEmail String email, @Valid @RequestBody AssetRequest assetRequest) {
        return ResponseEntity.ok(tradeCollisionRetry.addTransactionV2(UserMail.from(email), assetRequest));
    }

    @PostMapping("/transactions/uploads")
    public String uploadTransactions(@CallerEmail String email, @RequestParam("quarter") String quarter,
                                                     @RequestParam("file") MultipartFile file) {
        return tradeCollisionRetry.uploadTransactions(UserMail.from(email), quarter, file);
    }

    @GetMapping("/profit-and-loss")
    public ProfitAndLossResponse getProfitAndLoss(@CallerEmail String email,
                                                                  @RequestParam String financialYear) {
        return portfolioQueryService.getProfitAndLoss(UserMail.from(email), financialYear);
    }

    /**
     * Erases every record this user owns.
     *
     * <p>Answers which collections could not be cleared when any could not. It used to answer
     * "deleted successfully" whatever happened, because the service caught each failure and logged
     * it — telling a user their data was gone while it was still there.
     */
    @DeleteMapping
    public String deleteAllRecords(@CallerEmail String email) {
        ErasureReport report = userRecordsErasureService.erase(UserMail.from(email));
        if (report.isComplete()) {
            return "User: " + email + ", records and transactions deleted successfully";
        }
        return "User: " + email + ", records partially deleted. Could not clear: "
                + String.join(", ", report.getFailed());
    }

    @GetMapping("/stocks")
    public ResponseEntity<List<AssetResponse>> getAllStocks(@CallerEmail String email) {
        return withHeldTrades(email, portfolioQueryService.getAllStocks(UserMail.from(email)));
    }

    @GetMapping("/mutual-funds")
    public ResponseEntity<List<AssetResponse>> getAllMutualFunds(@CallerEmail String email) {
        return withHeldTrades(email, portfolioQueryService.getMutualFunds(UserMail.from(email)));
    }

    @PostMapping("/stocks/search")
    public ResponseEntity<List<AssetResponse>> getStocks(@CallerEmail String email,
                                                         @Valid @RequestBody BulkGetRequest bulkGetRequest) {
        return withHeldTrades(email, portfolioQueryService.getStocksWithDateRange(UserMail.from(email), bulkGetRequest.getDateRange()));
    }

    @GetMapping("/stocks/{stockCode}")
    public ResponseEntity<List<AssetResponse>> getAllStocks(@CallerEmail String email,
                                                            @PathVariable String stockCode) {
        return withHeldTrades(email, portfolioQueryService.getStockQuantity(UserMail.from(email), stockCode));
    }


    @PostMapping("/assets/search")
    public ResponseEntity<List<AssetResponse>> searchAssets(@CallerEmail String email, @Valid @RequestBody BulkGetRequest bulkGetRequest) {
        return withHeldTrades(email, portfolioQueryService.searchAssets(UserMail.from(email), bulkGetRequest.getQueryFilters()).stream()
                .map(asset -> TJsonMapper.copy(asset, AssetResponse.class)).toList());
    }

    /**
     * A holding read with {@value #HELD_TRADES_HEADER}: how many trades are held for the owner's answer and so missing from it
     * (W-440e3, D-1063 C16). A header, not a field, so the list each route answers keeps its shape.
     */
    private ResponseEntity<List<AssetResponse>> withHeldTrades(String email, List<AssetResponse> holdings) {
        return ResponseEntity.ok().header(HELD_TRADES_HEADER, String.valueOf(portfolioQueryService.heldTrades(UserMail.from(email))))
                .body(holdings);
    }

}
