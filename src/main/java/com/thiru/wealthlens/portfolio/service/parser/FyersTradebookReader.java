package com.thiru.wealthlens.portfolio.service.parser;

import com.thiru.wealthlens.portfolio.dto.BrokerTradebook;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import java.io.InputStream;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Registered reader for Fyers tradebooks, whose file names no exchange (W-540l1). */
@Component
public final class FyersTradebookReader implements BrokerTradebookReader {

    @Override
    public BrokerName broker() {
        return BrokerName.FYERS;
    }

    @Override
    public boolean requiresFileExchange() {
        return true;
    }

    @Override
    public BrokerTradebook read(InputStream in, Optional<String> exchangeName, boolean allowEmpty) {
        return new BrokerTradebook(FyersTradebook.read(in, exchangeName.orElseThrow(), allowEmpty), List.of());
    }
}
