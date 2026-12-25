package com.thiru.wealthlens.portfolio.event.controller;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionFilter;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionResponse;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionLegEntity;
import com.thiru.wealthlens.portfolio.event.service.CorporateActionService;
import com.thiru.wealthlens.shared.web.MeApi;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RequiredArgsConstructor
@MeApi
@RestController
public class CorporateActionController {

    private final CorporateActionService corporateActionService;

    @GetMapping("/{id}")
    public CorporateActionResponse getCorporateAction(@PathVariable String id) {
        CorporateActionEntity action = corporateActionService.getCorporateActionDetails(id);
        return CorporateActionResponse.from(action, corporateActionService.getLegs(action.getId()));
    }

    /** Every corporate action, or only those whose ids are given (W-358c3a: was {@code /all} and {@code /list}), narrowed by the filter's parameters (W-711), a page at a time. */
    @GetMapping
    public PagedModel<CorporateActionResponse> corporateActions(@RequestParam Optional<List<String>> ids,
            @ParameterObject CorporateActionFilter filter, Pageable pageable) {
        Page<CorporateActionEntity> actions = corporateActionService.getCorporateActions(ids, filter, pageable);
        List<String> actionIds = actions.getContent().stream().map(CorporateActionEntity::getId).toList();
        Map<String, List<CorporateActionLegEntity>> legsByAction = corporateActionService.legsByActionIds(actionIds);
        return new PagedModel<>(actions.map(action -> CorporateActionResponse.from(
                action, legsByAction.getOrDefault(action.getId(), List.of()))));
    }
}
