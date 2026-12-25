package com.thiru.wealthlens.tax.engine.rules.filing;

import com.thiru.wealthlens.tax.engine.rules.id.CertificateCode;
import java.util.Optional;

/**
 * One section code from a department statement's legend (e.g. TRACES Annual Tax Statement PDF legend: {@code 1002} →
 * {@code 392}; W-455c2 C4a), held as per-year rule data rather than a Java constant.
 *
 * @param code the printed code (e.g. {@code 1002})
 * @param section the statutory section token (e.g. {@code 392}, {@code 393(1)}, {@code 394(1)})
 * @param description the legend's description as printed
 * @param certifiedBy the certificate the deductor issues for a credit under this code; empty where the law prescribing it
 *     was not read (W-486)
 */
public record CertificateSectionCode(String code, String section, String description, Optional<CertificateCode> certifiedBy) {

    public CertificateSectionCode {
        if (code == null || code.isBlank() || section == null || section.isBlank() || description == null || description.isBlank()
                || certifiedBy == null) {
            throw new IllegalArgumentException("A section code needs its code, section, description and certificate, if any");
        }
    }
}
