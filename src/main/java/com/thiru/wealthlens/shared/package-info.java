/** What every module stands on: errors, route zones, audit columns, queries, utilities. A library: it uses no module (W-691). */
@ApplicationModule(
    type = ApplicationModule.Type.OPEN,
    allowedDependencies = {}
)
package com.thiru.wealthlens.shared;

import org.springframework.modulith.ApplicationModule;
