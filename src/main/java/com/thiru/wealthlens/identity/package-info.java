/**
 * Who a person is to the app: their account, sign-in and tokens ({@code auth}), and what the Digital Personal Data Protection Act
 * asks for them, from consent to erasure ({@code privacy}). Portfolio and tax use it; it uses only {@code shared}.
 */
@ApplicationModule(
    type = ApplicationModule.Type.OPEN,
    allowedDependencies = {"shared"}
)
package com.thiru.wealthlens.identity;

import org.springframework.modulith.ApplicationModule;
