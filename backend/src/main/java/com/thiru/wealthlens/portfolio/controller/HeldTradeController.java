package com.thiru.wealthlens.portfolio.controller;

import com.thiru.wealthlens.portfolio.dto.HeldTradeAnswerRequest;
import com.thiru.wealthlens.portfolio.dto.HeldTradeResponse;
import com.thiru.wealthlens.portfolio.service.HeldTradeRelease;
import com.thiru.wealthlens.portfolio.service.HeldTradeService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Broker-import rows held for the owner's answer, and the answer (W-440e1, D-1063 C16). */
@RequiredArgsConstructor
@MeApi
@RestController
public class HeldTradeController {

    private final HeldTradeService heldTradeService;
    private final HeldTradeRelease heldTradeRelease;

    @GetMapping("/held-trades")
    public PagedModel<HeldTradeResponse> heldTrades(@CallerEmail String email, Pageable pageable) {
        return new PagedModel<>(heldTradeService.heldTrades(UserMail.from(email), pageable));
    }

    @PostMapping("/held-trades/{id}/answers")
    public String answer(@CallerEmail String email, @PathVariable String id, @Valid @RequestBody HeldTradeAnswerRequest request) {
        return heldTradeRelease.answer(UserMail.from(email), id, request.answer());
    }
}
