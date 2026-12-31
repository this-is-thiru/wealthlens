package com.thiru.wealthlens.portfolio.holding.controller;

import com.thiru.wealthlens.portfolio.holding.dto.EntryEffect;
import com.thiru.wealthlens.portfolio.holding.dto.EntryVoidRequest;
import com.thiru.wealthlens.portfolio.holding.dto.GiftRelationshipRequest;
import com.thiru.wealthlens.portfolio.holding.dto.OpeningCostRequest;
import com.thiru.wealthlens.portfolio.holding.dto.SecurityMovementRequest;
import com.thiru.wealthlens.portfolio.holding.dto.SecurityMovementResponse;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.service.EntryPreview;
import com.thiru.wealthlens.portfolio.holding.service.GiftRelationshipService;
import com.thiru.wealthlens.portfolio.holding.service.SecurityMovementService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.service.ShareArrival;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** A holding's security movements that are not trades (W-540h1): recording a credit, and reading them. */
@RequiredArgsConstructor
@MeApi
@RequestMapping("/movements")
@RestController
public class SecurityMovementController {

    private final SecurityMovementService securityMovementService;
    private final ShareArrival shareArrival;
    private final EntryPreview entryPreview;
    private final GiftRelationshipService giftRelationshipService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SecurityMovementResponse record(@CallerEmail String email, @Valid @RequestBody SecurityMovementRequest request) {
        return shareArrival.record(UserMail.from(email), request);
    }

    @PostMapping("/{id}/void")
    public SecurityMovementResponse voidMovement(@CallerEmail String email, @PathVariable String id,
                                                 @Valid @RequestBody(required = false) EntryVoidRequest request) {
        return securityMovementService.voidMovement(UserMail.from(email), id, EntryVoidRequest.reasonIn(request));
    }

    /** What recording the same movement would change; nothing is kept (W-731). */
    @PostMapping("/preview")
    public EntryEffect previewRecord(@CallerEmail String email, @Valid @RequestBody SecurityMovementRequest request) {
        return entryPreview.effectOf(UserMail.from(email), user -> securityMovementService.record(user, request));
    }

    /** What voiding the movement would change; nothing is kept (W-731). */
    @PostMapping("/{id}/void/preview")
    public EntryEffect previewVoid(@CallerEmail String email, @PathVariable String id) {
        return entryPreview.effectOf(UserMail.from(email), user -> securityMovementService.voidMovement(user, id, Optional.empty()));
    }

    /** What an opening position's shares cost, stated afterwards (W-720). */
    @PutMapping("/{id}/cost")
    public SecurityMovementResponse stateOpeningCost(@CallerEmail String email, @PathVariable String id,
                                                     @Valid @RequestBody OpeningCostRequest cost) {
        return securityMovementService.stateOpeningCost(UserMail.from(email), id, cost);
    }

    /** What the receiver of a gift was to its giver on the day of the gift, which decides whose income its sale is (W-968). */
    @PutMapping("/{id}/relationship")
    public SecurityMovementResponse stateRelationship(@CallerEmail String email, @PathVariable String id,
                                                      @Valid @RequestBody GiftRelationshipRequest request) {
        return giftRelationshipService.state(email, id, request.relationship());
    }

    @GetMapping
    public List<SecurityMovementResponse> movements(@CallerEmail String email,
                                                    @RequestParam(required = false) String accountHolderId,
                                                    @RequestParam(required = false) BrokerName brokerName,
                                                    @RequestParam(required = false) String stockCode,
                                                    @RequestParam(required = false) MovementReasonCode reasonCode) {
        return securityMovementService.list(UserMail.from(email), accountHolderId, brokerName, stockCode, reasonCode);
    }
}
