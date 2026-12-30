package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.time.LocalDate;
import java.util.Optional;

/** Why one broker's data of a person is not cleared, as facts beside the sentence (W-827). */
public record BrokerResetRefusal(Reason reason, Optional<Transfer> transfer) implements RefusalFacts {

    public enum Reason {
        /** The name typed to confirm is not the person's, exactly as written. */
        NAME_DOES_NOT_MATCH,
        /** Shares were moved to or from the broker; the move is undone first. */
        TRANSFER_IN_THE_WAY
    }

    /** The first move of shares that touches the broker. */
    public record Transfer(String id, LocalDate transferDate, BrokerName fromBroker, BrokerName toBroker) {
    }

    public static ExplainedRefusalException nameDoesNotMatch(String message) {
        return new ExplainedRefusalException(message, new BrokerResetRefusal(Reason.NAME_DOES_NOT_MATCH, Optional.empty()));
    }

    public static ExplainedRefusalException inTheWay(Transfer transfer, String message) {
        return new ExplainedRefusalException(message, new BrokerResetRefusal(Reason.TRANSFER_IN_THE_WAY, Optional.of(transfer)));
    }
}
