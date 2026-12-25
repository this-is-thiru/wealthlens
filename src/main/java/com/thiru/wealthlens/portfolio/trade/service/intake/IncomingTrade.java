package com.thiru.wealthlens.portfolio.trade.service.intake;

import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.service.HeldTradeService;
import com.thiru.wealthlens.shared.dto.user.UserMail;

/** A trade as it reaches the intake: whose it is, what it says, the way it came, and (for file routes) its file row. */
public record IncomingTrade(UserMail userMail, AssetRequest request, IntakeRoute route, HeldTradeService.FileRow fileRow) {

    public IncomingTrade(UserMail userMail, AssetRequest request, IntakeRoute route) {
        this(userMail, request, route, null);
    }
}
