package com.thiru.wealthlens.portfolio.charges.controller;

import com.thiru.wealthlens.portfolio.charges.dto.request.BrokerComparisonRequest;
import com.thiru.wealthlens.portfolio.charges.dto.request.ChargeSimulationRequest;
import com.thiru.wealthlens.portfolio.charges.dto.response.ApplicableRateCards;
import com.thiru.wealthlens.portfolio.charges.dto.response.BrokerComparison;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeBreakdownResponse;
import com.thiru.wealthlens.portfolio.charges.service.ChargeSimulationService;
import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Prices a trade and records nothing.
 *
 * <p>A POST because the request is a document, not a set of query parameters — but it is a read,
 * and the service behind it holds no repository, so no route through this controller can write.
 * That is asserted, not promised: {@code ChargeSimulationServiceTest} reads the service's fields
 * and fails if a repository ever appears among them.
 *
 * <p>The endpoint earns its place twice over: it makes the whole engine exercisable from the API
 * collection without a portfolio to mutate, and it gives the interface a "what will this cost?"
 * answer that today can only be had by placing the trade.
 *
 * <p>This controller once also carried {@code POST /charges/backfill}, which repriced a user's whole
 * history. It was removed with ADR-32: existing transactions keep their charges and are never
 * re-driven, so an endpoint whose only purpose is re-driving them could do nothing correct and
 * plenty that was wrong.
 */
@RequiredArgsConstructor
@MeApi
@RestController
public class ChargeSimulationController {

    private final ChargeSimulationService chargeSimulationService;

    @PostMapping("/simulate/rate-cards")
    public ApplicableRateCards rateCards(@CallerEmail String email, @Valid @RequestBody ChargeSimulationRequest request) {
        return chargeSimulationService.rateCards(email, request);
    }

    @PostMapping("/simulate")
    public ChargeBreakdownResponse simulate(@CallerEmail String email, @Valid @RequestBody ChargeSimulationRequest request) {
        return chargeSimulationService.simulate(email, request);
    }

    /** The same trade at each broker asked for, in the order asked (W-771). */
    @PostMapping("/simulate/brokers")
    public List<BrokerComparison> compareBrokers(@CallerEmail String email, @Valid @RequestBody BrokerComparisonRequest request) {
        return chargeSimulationService.compareBrokers(email, request);
    }
}
