package com.thiru.wealthlens.portfolio.trade.service.intake;

import java.util.Optional;

/**
 * One reason a trade may not be recorded as it arrives (W-540a). A check refuses by throwing, stops the trade with a verdict, or
 * lets it pass with an empty one; checks run in their {@code @Order}, which is the order each route checked them before the intake.
 */
public interface IntakeCheck {

    boolean guards(IntakeRoute route);

    Optional<IntakeVerdict> examine(IncomingTrade trade);
}
