@ApplicationModule(
    type = ApplicationModule.Type.OPEN,
    allowedDependencies = {"shared", "identity :: erasure"}
)
package com.thiru.wealthlens.portfolio;

import org.springframework.modulith.ApplicationModule;
