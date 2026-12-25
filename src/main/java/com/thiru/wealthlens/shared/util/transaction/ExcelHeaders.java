package com.thiru.wealthlens.shared.util.transaction;

import lombok.experimental.UtilityClass;

@UtilityClass
public class ExcelHeaders {

    public static final String EMAIL = "EMAIL";
    public static final String STOCK_CODE = "STOCK CODE";
    public static final String STOCK_NAME = "STOCK NAME";
    public static final String ISIN = "ISIN";
    public static final String ACCOUNT_TYPE = "ACCOUNT TYPE";
    public static final String ACCOUNT_HOLDER = "ACCOUNT HOLDER";
    public static final String ORDER_ID = "ORDER ID";
    public static final String ORDER_EXECUTION_TIME = "ORDER EXECUTION TIME";
    public static final String TIME_ZONE = "TIME ZONE";
    public static final String EXCHANGE_NAME = "EXCHANGE NAME";
    public static final String SEGMENT = "SEGMENT";
    public static final String BROKER_NAME = "BROKER NAME";
    public static final String ASSET_TYPE = "ASSET TYPE";
    public static final String MATURITY_DATE = "MATURITY DATE";
    public static final String PRICE = "PRICE";
    public static final String TOTAL_VALUE = "TOTAL VALUE";
    public static final String QUANTITY = "QUANTITY";
    public static final String TOTAL_QUANTITY = "TOTAL QUANTITY";
    public static final String TRANSACTION_TYPE = "TRANSACTION TYPE";
    public static final String TRANSACTION_DATE = "TRANSACTION DATE";
    public static final String BROKER_CHARGES = "BROKER CHARGES";
    public static final String MISC_CHARGES = "MISC CHARGES";
    public static final String COMMENTS = "COMMENTS";

    /** What the charges engine worked out, as distinct from what the user entered. */
    public static final String COMPUTED_BUY_CHARGES = "COMPUTED BUY CHARGES";
    public static final String COMPUTED_SELL_CHARGES = "COMPUTED SELL CHARGES";
    public static final String TOTAL_COMPUTED_CHARGES = "TOTAL COMPUTED CHARGES";

    /** What a held lot's cost and acquisition date rest on (W-606, D-1488). */
    public static final String COST_EVIDENCE = "COST EVIDENCE";
    public static final String ACQUISITION_DATE_BOUND = "ACQUISITION DATE BOUND";

    /** One entry of a holding's history, a trade or not (W-540q11). */
    public static final String DATE = "DATE";
    public static final String ENTRY_KIND = "ENTRY KIND";
    public static final String FROM_BROKER = "FROM BROKER";
    public static final String TO_BROKER = "TO BROKER";
    public static final String DIRECTION = "DIRECTION";
    public static final String REASON_CODE = "REASON CODE";
    public static final String CORPORATE_ACTION = "CORPORATE ACTION";
    public static final String CHARGES = "CHARGES";
    public static final String CASH_RECORD = "CASH RECORD";
    public static final String CASH_FLOW = "CASH FLOW RUPEES";
}
