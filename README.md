# Raid Den Keeper Controls

A small client/server addon for the verified running target: **Minecraft 1.21.1, NeoForge 21.1.249, Java 21, Cobblemon 1.8.4+1.21.1 and Cobblemon Raid Dens 0.14.2+1.21.1**. It edits the existing Raid Dens controls. It does not register a den generator, retrogen chunks, rewrite battles, change bosses/rewards, or modify Unyielding.

The target comes from the supplied November 30, 2026 dedicated-server startup at **21:13:34 UTC**, not the archived pack manifests. The supplied live header reports **Eclipse Adoptium 21.0.13.1+2-LTS**; every hosted test separately records its actual JVM and loaded versions. See [live-target provenance](docs/live-target-provenance.json). Earlier beta.1 evidence used Raid Dens 0.14.4 and does not verify this target. Beta.2 compiles against the actual 0.14.2 API and the hosted server tests must load the packaged product JAR with its expected SHA-256.

## Server controls

Use `/raidkeeper` or `/raidkeeper open` as an operator with permission level 2. The server checks permission when opening and saving, including direct network requests. Admins need this addon on their client for the screen. Ordinary play is designed to allow clients without the addon: its payloads are optional and it adds no game registries, data maps, extended enums or feature flags. A real client-without-addon join is a separate runtime verification item.

One screen edits natural generation, each dimension's native 1-in-X rate, seven native tier weights, and ordinary crystal breakability. Dimension identifiers come from the running server registry and existing configuration. Missing optional dimensions retain their entries as dormant settings. Compatible-biome counts check whether the existing upstream placed features are actually attached.

The settings always start from the server's current `config/cobblemonraiddens/common.json5` and live native configuration. No bundled preset is applied automatically. Saving uses a revision check, validates edits, retains a complete backup, and atomically replaces only the four controlled JSON5 values. Other settings, comments and unknown fields outside those values are preserved.

- An explicit rate **0 disables** generation. An omitted non-Overworld entry is disabled. Omitting the Overworld override restores the native **1-in-256** startup default; the screen labels that default explicitly.
- A missing tier-weight entry inherits Raid Dens 0.14.2's effective **Overworld weights**. Omitting the Overworld override restores its native **9 / 15 / 25 / 25 / 20 / 5 / 1** defaults. Stored overrides and effective native values are tracked separately. Applying or reloading controls refreshes the native cache under the same lock used by its readers.
- Generation edits affect future chunk decoration. Existing dens remain available; no old chunks are populated again.
- Native tier-weight changes can also affect existing dens when their existing reset/cycle rules select a new boss/tier. Locked or bucket-based behavior remains upstream behavior.
- Protection takes effect server-side immediately. If crystals started with native negative hardness, making ordinary dens mineable also requires a full **server and client restart**. The screen reports this condition.
- Raid Dens does not synchronize its native crystal hardness. A client whose own `common.json5` still has `can_break=false` needs that native client setting enabled and a full client restart to mine ordinary crystals. The archived Unyielding client config already has it enabled. Server-side protection remains authoritative.
- Active raids, adventure crystals and raid home blocks stay protected. Creative mode and operator status do not bypass those protections. Claims and other mods' break denials remain effective.

`/raidkeeper status` prints the four effective controls. `/raidkeeper reload` validates and reloads those four controls from the native file; a malformed file leaves the old runtime settings intact. Minecraft `/reload` is not a Raid Dens JSON5 config reload. Native Raid Dens startup loads into default-initialized maps and then saves its merged config, so omitted Overworld entries are written back by that upstream startup path. Keeper reload preserves the raw file while producing the same effective defaults; it does not invoke the native load-then-save routine.

## Preserved Unyielding references

The JAR and source include exact raid-config files from the supplied **Cobblemon Unyielding 1.0.14 and 1.0.15** archives under `presets/`. They are editable reference presets after extraction, not automatically installed config files. Both have the same generation rate, dimension map, seven weights and breakability. The 1.0.15 common config additionally contains `wish_uses`; other tier files also changed between the archives.

The supplied 1.0.14 was reported accepted by CurseForge, whereas 1.0.15 was supplied with a rejection report. These are precise archived sources; neither establishes the current live server's bytes. Their historical dependency records are retained unchanged, even where they differ from today's loaded mods. See [source provenance](docs/preset-provenance.json). Current runtime values always take priority. The current active config and datapacks were not supplied with the version-only evidence; no archived file is labeled or installed as today's preset.

| Archived control | Exact value in both supplied archives |
| --- | --- |
| `enable_spawning` | `true` |
| `dimension_spawn_rate` | `{ "minecraft:overworld": 256 }` |
| `dimension_tier_weights` | `{ "minecraft:overworld": [9, 15, 25, 25, 20, 5, 1] }` |
| `can_break` | `true` |

The rate is Raid Dens' native 1-in-X feature-attempt setting, not a promise of one den per X chunks. Both archives omit End, Aether and Eternal Starlight from the rate map, so those worlds are disabled by that exact archived policy. The editor can explicitly enable their existing upstream feature when the dimension is installed and compatible; it never enables them implicitly.

## Packaging

Unyielding's existing Configtopia editor accepts NeoForge `ModConfigSpec` scalar settings. Raid Dens uses Cloth AutoConfig/Jankson JSON5 and compound dimension maps, so a config-only preset cannot provide this screen and protection layer. This separate addon is the smallest packaging supported by the audited hooks. It does not replace Cobblemon Raid Dens or justify removing that JAR. A future approved integration into Unyielding could remove this addon JAR; no such merge is part of this work.

See the [upstream and integration audit](docs/upstream-audit.md) and [exact dependency provenance](docs/dependency-provenance.json). The optional-dimension verification uses the supplied Aether 1.5.10 and Eternal Starlight 0.9.1 files; neither is a required dependency of this addon.

## Protection integration

Server break events, explosion filtering and ordinary level/chunk removal guards cover protected crystals. The optional Carry On hook rejects a protected den before serialization, because official Carry On 2.2.6 (file 2.2.6.13) ignores a failed removal after creating carried data. The live log names a custom `player-stacking-portal-fix` build with the same mod version; the exact supplied custom JAR was inspected and its guarded block-pickup method matches the official release, but it is not loaded in the hosted fixture. See [comparison and limits](docs/carryon-live-comparison.md). The optional Building Wands 2.14 hooks deny item awards before removal, omit protected sources from its copy buffer, and reject protected destinations before placement effects. Vanilla `/clone` rejects selected protected sources and destinations before copying or overwriting block-entity data, preserving its normal filters. Existing relocation tags and claim checks remain in place. Arbitrary unrelated mods that bypass normal world APIs are not certified by these checks.

## Verification and development

Builds and tests run only on standard free GitHub-hosted Ubuntu Actions runners on `work/raid-den-keeper-controls`. No local builds, live/TEST installation, release or default-branch merge are performed. The workflow produces the exact JAR, checksums, commit/run provenance and test reports. Runtime evidence is reported separately from unit/source/archive checks; see [verification scope](docs/verification.md).

The original packaged beta.2 JAR was compiled in [run 46536710017](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46536710017), commit **`67e6de6a6c2d775ff58e9ab03c45d949f30e9980`**. That run completed **22 unit tests**, **46 base runtime checks** with **3 explicit optional-mod skips**, **4 second-JVM restart checks**, and **9 original visual captures**. Its optional-dimensions job failed before testing because GameTestServer supplied no native profile cache to OPAC. A narrow test-only native-services initialization now addresses that startup prerequisite; its hosted optional result is **pending at this continuation checkpoint**. The product JAR and claim assertions are unchanged.

This continuation reuses the original JAR, successful base/restart evidence and original screenshots. Reuse requires matching production, unit, runtime-probe and build inputs, verified original success/artifact identities, and the exact recorded JAR hash; missing or changed evidence stops the workflow instead of triggering another product build or repeating successful checks. The visual planner also verifies its original inputs and complete capture set. Only the repaired optional fixture receives new hosted Minecraft execution. Original run/commit files and captured bytes stay unchanged; separate records identify the continuation's reuse validation.

The consolidated artifact is **`Raid-Den-Keeper-Controls-test-evidence`**. Its `EVIDENCE.md` and `index.json` identify every original screenshot's scenario, actual capture commit/run and scope, alongside headless results and logs. Headless checks have no screenshot. The nine disconnected client captures use labeled synthetic settings and send no Save/Reload or network action; they do not establish server permissions, persistence, generation or claim behavior. A later consolidated report determines the final optional outcome; no pending repair is counted as passed here. Worlds, player-save files, account settings and credentials are excluded from the evidence bundle. See [the checkpoint, exact JAR identity and detailed limits](docs/verification.md).
