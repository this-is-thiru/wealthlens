package com.thiru.wealthlens.portfolio.importing.service.parser;

import com.thiru.wealthlens.portfolio.importing.dto.BrokerTradebook;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.io.InputStream;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Registered reader for Upstox tradebooks (W-540l1). */
@Component
public final class UpstoxTradebookReader implements BrokerTradebookReader {

    @Override
    public BrokerName broker() {
        return BrokerName.UPSTOX;
    }

    @Override
    public boolean requiresFileExchange() {
        return false;
    }

    @Override
    public BrokerTradebook read(InputStream in, Optional<String> exchangeName, boolean allowEmpty) {
        return UpstoxTradebook.read(in, allowEmpty);
    }
}
