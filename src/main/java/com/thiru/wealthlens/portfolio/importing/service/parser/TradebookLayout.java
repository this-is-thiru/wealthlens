package com.thiru.wealthlens.portfolio.importing.service.parser;

import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * One export layout a broker writes (W-440c, D-1059, D-1060): its exact header, the notice rows it may carry below its trades — a row
 * holding nothing but one of these texts in its first column, passed over — and how a row becomes a trade.
 */
record TradebookLayout<T>(List<String> header, Set<String> notices, Function<TradebookRow, T> reader) {

    TradebookLayout {
        header = List.copyOf(header);
        notices = Set.copyOf(notices);
    }
}
