package com.thiru.wealthlens.portfolio.controller;

import com.thiru.wealthlens.portfolio.dto.OutsourcedTradeMoveResponse;
import com.thiru.wealthlens.portfolio.service.OutsourcedTradeMove;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Moves the OUTSOURCED trades on the login's own holder to the holder named (W-505a, D-1276 C1a; removed by W-507). */
@RequiredArgsConstructor
@MeApi
@RestController
@RequestMapping("/account-holders")
public class OutsourcedTradeMoveController {

    private final OutsourcedTradeMove outsourcedTradeMove;

    @PostMapping("/{id}/outsourced-from-own")
    public OutsourcedTradeMoveResponse moveFromOwn(@CallerEmail String email, @PathVariable String id) {
        return outsourcedTradeMove.moveFromOwn(email, id);
    }
}
