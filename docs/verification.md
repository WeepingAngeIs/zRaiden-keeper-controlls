# Verification scope

The workflow first compiles the product, runs the config/security unit tests, verifies all bundled source-config hashes, and inspects the product archive. Separate hosted GameTests exercise actual Minecraft/NeoForge/upstream Raid Dens code. Runtime results must be read from the exact run and must not be inferred from compilation.

The runtime suite is intentionally separate from the product JAR. It covers registered feature placement, existing feature linkage, permitted/excluded dimension policy, optional-dimension absence, native tier selection, breaking/removal, preservation of another protection listener's cancellation, malformed/stale edits, supported reload, restart persistence, and the normal upstream raid host/session path where feasible.

Direct calls to a registered feature are not a complete world-pregeneration test. A successful host/session/boss spawn is not a complete played battle or reward payout. Actual Aether/Eternal Starlight installations and a full Unyielding pack require their own observed evidence. Pending checks remain unverified until the corresponding hosted run passes.
