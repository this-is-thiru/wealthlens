package com.thiru.wealthlens.portfolio.service.intake;

import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.shared.dto.user.UserMail;

/** A trade as it reaches the intake: whose it is, what it says and the way it came. */
public record IncomingTrade(UserMail userMail, AssetRequest request, IntakeRoute route) {
}
