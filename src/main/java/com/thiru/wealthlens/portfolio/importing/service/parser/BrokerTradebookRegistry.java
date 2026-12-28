package com.thiru.wealthlens.portfolio.importing.service.parser;

import com.thiru.wealthlens.portfolio.importing.dto.BrokerTradebook;
import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal;
import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal.Reason;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Dispatches a broker tradebook import to the reader registered for that broker (W-540l1).
 *
 * <p>Spring injects every {@link BrokerTradebookReader} bean, so adding a broker layout is a new component and
 * nothing else. The constructor refuses duplicate readers for one broker and any broker with none at startup.
 */
@Component
public class BrokerTradebookRegistry {

    private static final Set<String> FILE_EXCHANGES = Set.of("NSE", "BSE");

    private final Map<BrokerName, BrokerTradebookReader> readers = new EnumMap<>(BrokerName.class);

    public BrokerTradebookRegistry(List<BrokerTradebookReader> candidates) {
        List<String> duplicates = new ArrayList<>();
        for (BrokerTradebookReader reader : candidates) {
            BrokerTradebookReader existing = readers.putIfAbsent(reader.broker(), reader);
            if (existing != null) {
                duplicates.add(reader.broker().name());
            }
        }
        if (!duplicates.isEmpty()) {
            throw new IllegalStateException(
                    "More than one broker tradebook reader claims the same broker: " + String.join(", ", duplicates));
        }
        List<String> unserved = new ArrayList<>();
        for (BrokerName broker : BrokerName.values()) {
            if (!readers.containsKey(broker)) {
                unserved.add(broker.name());
            }
        }
        if (!unserved.isEmpty()) {
            throw new IllegalStateException(
                    "No broker tradebook reader registered for broker: " + String.join(", ", unserved));
        }
    }

    /** Reads the file through the broker's reader after validating the file-level exchange argument. */
    public BrokerTradebook read(BrokerName brokerName, Optional<String> exchangeName, InputStream in, boolean allowEmpty) {
        BrokerTradebookReader reader = readers.get(brokerName);
        if (!reader.requiresFileExchange() && exchangeName.isPresent()) {
            throw FileRefusal.of(Reason.EXCHANGE_NOT_TAKEN, "exchangeName is for a Fyers file only; a " + brokerName
                    + " file names each trade's exchange");
        }
        if (reader.requiresFileExchange()) {
            requireFileExchange(exchangeName);
        }
        return reader.read(in, exchangeName, allowEmpty);
    }

    /** Fyers names no exchange (D-1060 C7b): the caller names one for the file, NSE or BSE as V2 accepts for equity (D-826). */
    private static void requireFileExchange(Optional<String> exchangeName) {
        String exchange = exchangeName.orElseThrow(() -> FileRefusal.of(Reason.EXCHANGE_NEEDED,
                "exchangeName is required for a Fyers file, which names no exchange: NSE or BSE"));
        if (!FILE_EXCHANGES.contains(exchange)) {
            throw FileRefusal.of(Reason.EXCHANGE_NEEDED, "exchangeName \"" + exchange + "\" is not one of " + FILE_EXCHANGES);
        }
    }
}
