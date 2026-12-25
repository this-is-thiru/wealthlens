package com.thiru.wealthlens.portfolio.charges.dto.enums;

import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeReconciliationResponse;

/** The kinds of reconciliation row a reader acts on, each a part of the whole report (W-665). */
public enum ReconciliationRowKind {

    /** Both figures are on file and differ. */
    DIFFERENT {
        @Override
        public boolean holds(ChargeReconciliationResponse.Row row) {
            return row.delta() != null && row.delta() != 0;
        }
    },

    /** The engine could not fully price the trade. */
    UNRESOLVED {
        @Override
        public boolean holds(ChargeReconciliationResponse.Row row) {
            return row.resolution() != null && row.resolution().isUnresolved();
        }
    };

    public abstract boolean holds(ChargeReconciliationResponse.Row row);
}
