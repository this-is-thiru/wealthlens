/**
 * Who a person is to the app: their account, sign-in and tokens ({@code auth}), and what the Digital Personal Data Protection Act
 * asks for them, from consent to erasure ({@code privacy}). It uses only {@code shared}.
 *
 * <p>Other modules see only its named interfaces, each on the types themselves (W-692): {@code erasure}, how a module takes part in
 * erasing an account; {@code retention}, how long records are kept; {@code audit}, who wrote a row. Each says {@code propagate = false}: without it Modulith
 * publishes every type a marked one refers to as well.
 */
@ApplicationModule(
    type = ApplicationModule.Type.CLOSED,
    allowedDependencies = {"shared"}
)
package com.thiru.wealthlens.identity;

import org.springframework.modulith.ApplicationModule;
