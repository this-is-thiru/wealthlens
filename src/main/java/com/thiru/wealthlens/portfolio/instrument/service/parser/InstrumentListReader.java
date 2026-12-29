package com.thiru.wealthlens.portfolio.instrument.service.parser;

import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentListRefusal;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentListRefusal.Reason;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.Underlying;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads the official lists NSE, BSE and AMFI publish (W-650c), as their files of 2026-12-23 write them. */
public final class InstrumentListReader {

    private static final Pattern ISIN = Pattern.compile("[A-Z]{2}[A-Z0-9]{9}[0-9]");
    /** AMFI's heading above the funds of one category: {@code Open Ended Schemes(Index Funds - Debt Funds)}. */
    private static final Pattern AMFI_CATEGORY = Pattern.compile("[A-Za-z ]+ Schemes[(](.+)[)]");
    private static final Pattern AMFI_ETF = Pattern.compile("(^|[^A-Za-z])ETFs?($|[^A-Za-z])");
    private static final String NSE_REIT_SERIES = "RR";
    private static final String NSE_INVIT_SERIES = "IV";

    private InstrumentListReader() {
    }

    /** Every row naming an ISIN; the lists' blank lines and closing notes name none. */
    public static List<ListedInstrument> read(String fileName, String text) {
        List<String> lines = text.lines().toList();
        InstrumentList list = lines.stream().findFirst().flatMap(InstrumentList::ofHeader)
                .orElseThrow(() -> InstrumentListRefusal.of(Reason.NOT_A_KNOWN_LIST, fileName, fileName + " is not one of the lists known here: NSE's shares, REITs, InvITs or"
                        + " exchange-traded funds, BSE's daily prices, or AMFI's daily NAVs; its first line is not theirs"));
        List<String> header = list.fields(lines.getFirst(), 1);
        List<Integer> positions = list.columns().stream().map(header::indexOf).toList();
        List<ListedInstrument> listed = new ArrayList<>();
        String category = null;
        for (int index = 1; index < lines.size(); index++) {
            String line = lines.get(index);
            Matcher heading = AMFI_CATEGORY.matcher(line.strip());
            if (list == InstrumentList.AMFI && heading.matches()) {
                category = heading.group(1);
                continue;
            }
            List<String> fields = list.fields(line, index + 1);
            if (fields.size() == header.size()) {
                listed.addAll(rows(list, positions.stream().map(fields::get).toList(), category, fileName));
            } else if (fields.stream().anyMatch(field -> ISIN.matcher(field).matches())) {
                throw InstrumentListRefusal.atRow(fileName, index + 1, fileName + ", row " + (index + 1) + ": " + fields.size() + " fields; the header has "
                        + header.size());
            }
        }
        return listed;
    }

    /** The row's instrument, its fields in the order {@link InstrumentList} names its columns; two of a fund with two ISINs. */
    private static List<ListedInstrument> rows(InstrumentList list, List<String> row, String category, String fileName) {
        List<ListedInstrument> named = switch (list) {
            case AMFI -> {
                InstrumentKind kind = category != null && AMFI_ETF.matcher(category).find() ? InstrumentKind.EXCHANGE_TRADED_FUND
                        : InstrumentKind.MUTUAL_FUND;
                String name = String.join(" - ", row.subList(2, row.size()).stream().filter(part -> !part.isEmpty()).toList());
                Underlying underlying = category == null ? null : ListedUnderlying.ofAmfi(category).orElse(null);
                yield row.subList(0, 2).stream().map(isin -> new ListedInstrument(list, isin, name, kind, category, underlying, null, null))
                        .toList();
            }
            case NSE_SECURITIES -> List.of(new ListedInstrument(list, row.get(3), row.get(1), nseKind(row.get(2)), null, null,
                    InstrumentAliasKind.NSE_SYMBOL, row.get(0)));
            case NSE_ETFS -> List.of(new ListedInstrument(list, row.get(2), row.get(1), InstrumentKind.EXCHANGE_TRADED_FUND, row.get(3),
                    ListedUnderlying.ofNse(row.get(3), row.get(4)).orElse(null), InstrumentAliasKind.NSE_SYMBOL, row.get(0)));
            case BSE_DAILY -> {
                if (!"BSE".equals(row.get(0))) {
                    throw InstrumentListRefusal.of(Reason.ANOTHER_EXCHANGES_PRICES, fileName, fileName + " holds the daily prices of " + row.get(0) + ", not of BSE");
                }
                yield List.of(new ListedInstrument(list, row.get(2), row.get(3), null, null, null, InstrumentAliasKind.BSE_NUMBER, row.get(1)));
            }
        };
        return named.stream().filter(instrument -> ISIN.matcher(instrument.isin()).matches()).toList();
    }

    private static InstrumentKind nseKind(String series) {
        return switch (series) {
            case NSE_REIT_SERIES -> InstrumentKind.REIT;
            case NSE_INVIT_SERIES -> InstrumentKind.INVIT;
            default -> InstrumentKind.COMPANY_SHARE;
        };
    }
}
