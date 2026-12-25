@ApplicationModule(
    type = ApplicationModule.Type.OPEN,
    allowedDependencies = {"shared", "portfolio", "corporate"}
)
package com.thiru.wealthlens.brokercharges;

import org.springframework.modulith.ApplicationModule;
