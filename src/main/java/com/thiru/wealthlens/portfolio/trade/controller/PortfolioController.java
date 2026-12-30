package com.thiru.wealthlens.portfolio.trade.controller;

import com.thiru.wealthlens.portfolio.holding.dto.AssetResponse;
import com.thiru.wealthlens.portfolio.importing.dto.TemplateImportAnswer;
import com.thiru.wealthlens.portfolio.profitloss.dto.ProfitAndLossResponse;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.UserRecordCounts;
import com.thiru.wealthlens.portfolio.trade.service.PortfolioQueryService;
import com.thiru.wealthlens.portfolio.trade.service.TradeCollisionRetry;
import com.thiru.wealthlens.portfolio.trade.service.UserRecordTotals;
import com.thiru.wealthlens.portfolio.trade.service.UserRecordsErasureService;
import com.thiru.wealthlens.shared.dto.BulkGetRequest;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Optional;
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
    private final UserRecordTotals userRecordTotals;

    @PostMapping("/transaction/v2")
    public ResponseEntity<String> addTransactionV2(@CallerEmail String email, @Valid @RequestBody AssetRequest assetRequest) {
        return ResponseEntity.ok(tradeCollisionRetry.addTransactionV2(UserMail.from(email), assetRequest));
    }

    @PostMapping("/transactions/uploads")
    public String uploadTransactions(@CallerEmail String email, @RequestParam("quarter") String quarter,
                                                     @RequestParam("file") MultipartFile file) {
        return tradeCollisionRetry.uploadTransactions(UserMail.from(email), quarter, file);
    }

    /** The filled-in template recorded, answered as counts (W-861). */
    @PostMapping("/transactions/template-imports")
    public TemplateImportAnswer importTemplate(@CallerEmail String email, @RequestParam("quarter") String quarter,
                                               @RequestParam("file") MultipartFile file) {
        return tradeCollisionRetry.importTemplate(UserMail.from(email), quarter, file);
    }

    @GetMapping("/profit-and-loss")
    public ProfitAndLossResponse getProfitAndLoss(@CallerEmail String email,
                                                  @RequestParam String financialYear,
                                                  @RequestParam Optional<String> accountHolderId) {
        return portfolioQueryService.getProfitAndLoss(UserMail.from(email), accountHolderId, financialYear);
    }

    @GetMapping("/profit-and-loss/every-holder")
    public ProfitAndLossResponse getEveryHoldersProfitAndLoss(@CallerEmail String email, @RequestParam String financialYear) {
        return portfolioQueryService.getEveryHoldersProfitAndLoss(UserMail.from(email), financialYear);
    }

    @GetMapping("/profit-and-loss/years")
    public List<String> getProfitAndLossYears(@CallerEmail String email, @RequestParam Optional<String> accountHolderId) {
        return portfolioQueryService.getProfitAndLossYears(UserMail.from(email), accountHolderId);
    }

    /** How many rows {@link #deleteAllRecords} would delete, by table (W-745). */
    @GetMapping("/deletion-preview")
    public UserRecordCounts previewDeletion(@CallerEmail String email) {
        return userRecordTotals.of(email);
    }

    /**
     * Erases every record this user owns, in one transaction: all of them, or on a failure none, answered 500 (W-385f). The
     * answer names no email.
     */
    @DeleteMapping
    public String deleteAllRecords(@CallerEmail String email) {
        userRecordsErasureService.erase(UserMail.from(email));
        return "Your records and transactions were deleted successfully";
    }

    /** The same erasure as {@link #deleteAllRecords}, answering how many rows of each table went (W-936). */
    @PostMapping("/reset")
    public UserRecordCounts resetPortfolio(@CallerEmail String email) {
        return userRecordsErasureService.reset(UserMail.from(email));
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
        return withHeldTrades(email, portfolioQueryService.asResponses(
                portfolioQueryService.searchAssets(UserMail.from(email), bulkGetRequest.getQueryFilters())));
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
