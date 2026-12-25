package com.thiru.wealthlens.brokercharges.service;

import com.thiru.wealthlens.brokercharges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.dto.DatePeriod;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;
import org.springframework.data.jpa.domain.Specification;

/**
 * One user's charge rows whose stock, trade id, broker or rate card contains a text, whatever its case, within the history's other
 * filters (W-660). Matched by the database, so a page of matches is a full page.
 */
record ChargeHistorySearch(String email, Optional<DatePeriod> period, Optional<AssetType> assetType, String text) {

    private static final char ESCAPE = '\\';

    Specification<UserChargeEntity> matching() {
        return (row, _, criteria) -> {
            List<Predicate> all = new ArrayList<>();
            all.add(criteria.equal(row.get("email"), email));
            period.ifPresent(days -> all.add(criteria.between(row.get("transactionDate"), days.from(), days.to())));
            assetType.ifPresent(type -> all.add(criteria.equal(row.get("assetType"), type)));
            all.add(containsText(row, criteria));
            return criteria.and(all.toArray(Predicate[]::new));
        };
    }

    private Predicate containsText(Root<UserChargeEntity> row, CriteriaBuilder criteria) {
        String wanted = text.toLowerCase(Locale.ROOT);
        // The text is what the user typed, so its % and _ are letters, not wildcards
        String pattern = "%" + wanted.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        List<Predicate> any = new ArrayList<>(Stream.of("stockCode", "transactionId", "scheduleCode")
                .map(name -> criteria.like(criteria.lower(row.<String>get(name)), pattern, ESCAPE)).toList());
        List<BrokerName> brokers = Arrays.stream(BrokerName.values())
                .filter(broker -> broker.name().toLowerCase(Locale.ROOT).contains(wanted)).toList();
        if (!brokers.isEmpty()) {
            any.add(row.get("brokerName").in(brokers));
        }
        return criteria.or(any.toArray(Predicate[]::new));
    }
}
