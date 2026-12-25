/**
 * Income tax: {@code planning} holds a taxpayer's profile, tax years, filing drafts, documents, reports and jobs, and stores them;
 * {@code engine} is the calculation, a module of its own inside this one.
 *
 * <p>{@code planning} assembles {@code EngineInputs} from stored state and hands them to {@code engine}, which fetches nothing for
 * itself. It sees only what {@code engine} publishes, so the law stays walled off from how the app stores and asks for it (W-690).
 */
@ApplicationModule(
    type = ApplicationModule.Type.CLOSED,
    allowedDependencies = {"shared", "identity :: *", "tax.engine :: *", "portfolio :: *"}
)
package com.thiru.wealthlens.tax;

import org.springframework.modulith.ApplicationModule;
