package com.thiru.wealthlens.portfolio.importing.service.parser;

import com.thiru.wealthlens.portfolio.importing.dto.BrokerTradebook;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.io.InputStream;
import java.util.Optional;

/**
 * Reads one broker's tradebook export into trades and credits (W-540l1, W-540l2). Implementations are Spring components dispatched by
 * {@link BrokerTradebookRegistry}, which validates the file-level exchange argument before calling {@link #read}.
 */
public interface BrokerTradebookReader {

    BrokerName broker();

    /** Whether the file names no exchange, so the caller names one for the whole file. */
    boolean requiresFileExchange();

    /** Reads the uploaded tradebook; {@code exchangeName} is present only for a broker that requires it. */
    BrokerTradebook read(InputStream in, Optional<String> exchangeName, boolean allowEmpty);
}
