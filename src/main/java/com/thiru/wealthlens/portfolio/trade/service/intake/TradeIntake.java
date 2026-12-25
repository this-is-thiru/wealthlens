package com.thiru.wealthlens.portfolio.trade.service.intake;

import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * The one way a trade enters the portfolio (W-540a): every route hands its trade here, and the checks guarding that route decide
 * whether it is recorded now. A new reason to stop a trade is a new {@link IntakeCheck}, not a change to a route.
 */
@Service
@RequiredArgsConstructor
public class TradeIntake {

    private final List<IntakeCheck> checks;

    public IntakeVerdict admit(IncomingTrade trade) {
        for (IntakeCheck check : checks) {
            if (check.guards(trade.route())) {
                Optional<IntakeVerdict> verdict = check.examine(trade);
                if (verdict.isPresent()) {
                    return verdict.get();
                }
            }
        }
        return new IntakeVerdict.Admitted();
    }
}
