package com.thiru.wealthlens.tax.engine.input;

/** The class of an asset the employer transfers, which sets its wear and tear (Table IV Sl. 8; r.3(7)(viii); D-119). */
public enum TransferredAssetKind {

    /** Computers and electronic items, valued under {@code PERQ-ASSET-TRANSFER-ELECTRONIC}. */
    COMPUTER_OR_ELECTRONIC,

    /** Motor cars, valued under {@code PERQ-ASSET-TRANSFER-CAR}. */
    MOTOR_CAR,

    /** Any other asset, valued under {@code PERQ-ASSET-TRANSFER-OTHER}. */
    OTHER
}
