package com.thiru.wealthlens.portfolio.event.controller;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionPerformDto;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionPerformResult;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionPerformResult.PerformedAction;
import com.thiru.wealthlens.portfolio.event.dto.HeldCorporateActionFilter;
import com.thiru.wealthlens.portfolio.event.dto.HeldCorporateActionResponse;
import com.thiru.wealthlens.portfolio.event.service.CorporateActionService;
import com.thiru.wealthlens.portfolio.event.service.HeldCorporateActions;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RequiredArgsConstructor
@MeApi
@RestController
public class UserCorporateActionController {

    private final CorporateActionService corporateActionService;
    private final HeldCorporateActions heldCorporateActions;

    @GetMapping("/held")
    public PagedModel<HeldCorporateActionResponse> held(@CallerEmail String email, @ParameterObject HeldCorporateActionFilter filter, Pageable pageable) {
        return new PagedModel<>(heldCorporateActions.list(email, filter, pageable));
    }

    @PutMapping("/perform")
    public CorporateActionPerformResult performCorporateActions(@CallerEmail String email,
            @Valid @RequestBody CorporateActionPerformDto actionPerformDto,
            @RequestParam(value = "allBrokers", required = false, defaultValue = "false") boolean allBrokers) {
        return corporateActionService.performPendingCorporateActions(email, actionPerformDto, allBrokers);
    }

    /** Applies one action at one broker, where {@code /perform} applies a whole quarter's (W-735). */
    @PutMapping("/{id}/perform")
    public PerformedAction performCorporateAction(@CallerEmail String email, @PathVariable String id, @RequestParam BrokerName brokerName) {
        return corporateActionService.performForBroker(email, id, brokerName);
    }
}
