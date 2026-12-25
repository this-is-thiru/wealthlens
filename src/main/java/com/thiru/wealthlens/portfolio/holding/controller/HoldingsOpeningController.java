package com.thiru.wealthlens.portfolio.holding.controller;

import com.thiru.wealthlens.portfolio.holding.dto.HoldingsOpeningResponse;
import com.thiru.wealthlens.portfolio.holding.service.HoldingsOpeningService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import java.time.LocalDate;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Opens positions from a broker's holdings statement of today (W-591, D-1434): {@code confirm=false} previews what would be
 * opened and skipped, {@code confirm=true} records them and sets the import start to tomorrow in one transaction.
 */
@RequiredArgsConstructor
@MeApi
@RestController
public class HoldingsOpeningController {

    private final HoldingsOpeningService holdingsOpeningService;

    @PostMapping("/holdings/openings")
    public HoldingsOpeningResponse open(
            @CallerEmail String email,
            @RequestParam("file") MultipartFile file,
            @RequestParam("brokerName") BrokerName brokerName,
            @RequestParam("accountHolderId") Optional<String> accountHolderId,
            @RequestParam("acquiredOnOrBefore") LocalDate acquiredOnOrBefore,
            @RequestParam(value = "confirm", defaultValue = "false") boolean confirm,
            @RequestParam(value = "allowUnknownCost", defaultValue = "false") boolean allowUnknownCost) {
        return holdingsOpeningService.open(UserMail.from(email), brokerName, accountHolderId, acquiredOnOrBefore,
                confirm, allowUnknownCost, file);
    }
}
