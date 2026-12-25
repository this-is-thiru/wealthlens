package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeComputation;
import com.thiru.wealthlens.portfolio.profitloss.dto.context.ProfitLossContext;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.util.Optional;

public interface ChargeRecordingGateway {

    Optional<ChargeComputation> record(UserMail userMail, ProfitLossContext profitLossContext);
}
