@ApplicationModule(
    type = ApplicationModule.Type.OPEN,
    allowedDependencies = {"shared", "auth", "corporate", "brokercharges"}
)
package com.thiru.wealthlens.portfolio;

import org.springframework.modulith.ApplicationModule;
