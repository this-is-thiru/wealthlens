@ApplicationModule(
    type = ApplicationModule.Type.OPEN,
    allowedDependencies = {"shared", "auth"}
)
package com.thiru.wealthlens.portfolio;

import org.springframework.modulith.ApplicationModule;
