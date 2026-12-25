package com.thiru.wealthlens.portfolio.importing.controller;

import com.thiru.wealthlens.portfolio.holding.dto.AccountCoverage;
import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimelineAnswer;
import com.thiru.wealthlens.portfolio.holding.dto.OpeningSuggestion;
import com.thiru.wealthlens.portfolio.holding.service.CoveredPeriods;
import com.thiru.wealthlens.portfolio.holding.service.OpeningSuggestions;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerImportPeriod;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerImportStartRequest;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerImportStartResponse;
import com.thiru.wealthlens.portfolio.importing.dto.TradebookCheck;
import com.thiru.wealthlens.portfolio.importing.dto.TradebookImportAnswer;
import com.thiru.wealthlens.portfolio.importing.service.BrokerImportStartService;
import com.thiru.wealthlens.portfolio.importing.service.BrokerTradebookImport;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * A broker's own tradebook, imported as V2 trades (W-440c1 – W-440c4; D-1057 – D-1061), beside the template upload at
 * {@code /transactions/uploads} (C4a). The holder (by its id, the login's own when none, W-502a) is named by the caller,
 * since no broker file carries them (C12a); so is a Fyers file's exchange (C7b), and each IPO row's depository credit date
 * (repeatable {@code ipoCreditDate=SYMBOL:yyyy-MM-dd}, W-540l2; an Upstox allotment's by its scrip code, W-540q8).
 */
@RequiredArgsConstructor
@MeApi
@RestController
public class BrokerImportController {

    private final BrokerTradebookImport brokerTradebookImport;
    private final BrokerImportStartService brokerImportStartService;
    private final CoveredPeriods coveredPeriods;
    private final OpeningSuggestions openingSuggestions;

    @PostMapping("/transactions/broker-imports")
    public String importTrades(@CallerEmail String email, @RequestParam("file") MultipartFile file,
                               @RequestParam("brokerName") BrokerName brokerName,
                               @RequestParam("accountHolderId") Optional<String> accountHolderId,
                               @RequestParam("exchangeName") Optional<String> exchangeName,
                               @RequestParam(value = "ipoCreditDate", required = false) List<String> ipoCreditDates,
                               @ParameterObject @ModelAttribute(binding = false) BrokerImportPeriod period) {
        return brokerTradebookImport.importTrades(UserMail.from(email), brokerName, accountHolderId, exchangeName,
                ipoCreditDates == null ? List.of() : ipoCreditDates, file, period).summary();
    }

    /** The same import, answered in counts (W-722); the text answer above stays while a front end reads it (W-724). */
    @PostMapping("/tradebook-imports")
    public TradebookImportAnswer importTradebook(@CallerEmail String email, @RequestParam("file") MultipartFile file,
                               @RequestParam("brokerName") BrokerName brokerName,
                               @RequestParam("accountHolderId") Optional<String> accountHolderId,
                               @RequestParam("exchangeName") Optional<String> exchangeName,
                               @RequestParam(value = "ipoCreditDate", required = false) List<String> ipoCreditDates,
                               @ParameterObject @ModelAttribute(binding = false) BrokerImportPeriod period) {
        return brokerTradebookImport.importTrades(UserMail.from(email), brokerName, accountHolderId, exchangeName,
                ipoCreditDates == null ? List.of() : ipoCreditDates, file, period);
    }

    /** What importing the file would find, recording nothing (W-725). */
    @PostMapping("/tradebook-checks")
    public TradebookCheck checkTradebook(@CallerEmail String email, @RequestParam("file") MultipartFile file,
                               @RequestParam("brokerName") BrokerName brokerName,
                               @RequestParam("accountHolderId") Optional<String> accountHolderId,
                               @RequestParam("exchangeName") Optional<String> exchangeName) {
        return brokerTradebookImport.check(UserMail.from(email), brokerName, accountHolderId, exchangeName, file);
    }

    @GetMapping("/covered-periods")
    public CoverageTimelineAnswer coveredPeriods(@CallerEmail String email, @RequestParam("brokerName") BrokerName brokerName,
                                                 @RequestParam("accountHolderId") Optional<String> accountHolderId) {
        return coveredPeriods.timeline(email, brokerName, accountHolderId);
    }

    @GetMapping("/covered-periods/by-account")
    public List<AccountCoverage> coverageByAccount(@CallerEmail String email) {
        return coveredPeriods.timelines(email);
    }

    @GetMapping("/opening-suggestions")
    public List<OpeningSuggestion> openingSuggestions(@CallerEmail String email) {
        return openingSuggestions.suggest(email);
    }

    @GetMapping("/broker-import-starts")
    public List<BrokerImportStartResponse> starts(@CallerEmail String email) {
        return brokerImportStartService.starts(UserMail.from(email));
    }

    @PutMapping("/broker-import-starts")
    public String setStart(@CallerEmail String email, @Valid @RequestBody BrokerImportStartRequest request) {
        return brokerImportStartService.setStart(UserMail.from(email), request);
    }
}
