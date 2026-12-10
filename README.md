# Raid Den Keeper Controls

**Beta.4 is a separate test candidate for Minecraft 1.21.1, NeoForge 21.1.249, Java 21, Cobblemon 1.8.4+1.21.1 and Raid Dens 0.14.5+1.21.1.** The disposable fixture uses Asymmetric Battles 1.5.5+1.21.1. Raid Dens owns that dependency and declares a minimum of 1.5.0. Keeper pins the Raid Dens provider exactly. The original beta.3 artifact and its 0.14.2 requirement remain unchanged.

The [hosted binary comparison](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/48623839557) covers the 0.14.2 and 0.14.5 NeoForge archives. The [upstream source used for review](https://github.com/necro50n3/cobblemon-raiddens/tree/2a05a48277ef48102985690157fbab38db1cf0a5) explains the changes. Both feature variants now delegate to RaidCrystalSpawner. Keeper reads one published policy for the two checks inside each spawn attempt. The native selector reads weights directly. Arena construction spans several ticks, so the protection exception covers only the three native block writes in RaidRegion.tick at their specific raid-world positions. It expires before the completion callback.

The earlier [dedicated-server record](docs/live-target-provenance.json), 0.14.2 tests and archived pack files are historical. The beta.4 workflow checks a synthetic configuration on both sides and uses the operator screen and native den command. It does not certify an existing world or a full modpack.

## Server controls

Use `/raidkeeper` or `/raidkeeper open` as an operator with permission level 2. The server checks permission when opening and saving, including direct network requests. Admins need this addon on their client for the screen. Its payloads are optional and it adds no game registries, data maps, extended enums or feature flags. A real client without the addon joined and completed native Carry On interactions in the [hosted coexistence fixture](docs/coexist-client-verification.md), including ordinary-player permission and protected-den controls.

One screen edits natural generation, each dimension's native 1-in-X rate, seven native tier weights, and ordinary crystal breakability. Dimension identifiers come from the running server registry and existing configuration. Missing optional dimensions retain their entries as dormant settings. Compatible-biome counts check whether the existing upstream placed features are actually attached.

The settings always start from the server's current `config/cobblemonraiddens/common.json5` and live native configuration. No bundled preset is applied automatically. Saving uses a revision check, validates edits, retains a complete backup, and atomically replaces only the four controlled JSON5 values. Other settings, comments and unknown fields outside those values are preserved.

- An explicit rate **0 disables** generation. An omitted non-Overworld entry is disabled. Omitting the Overworld override restores the native **1-in-256** startup default; the screen labels that default explicitly.
- Missing tier weights use the upstream **9 / 15 / 25 / 25 / 20 / 5 / 1** defaults, even when the Overworld has custom weights.
- Generation edits affect future native spawn attempts. Keeper adds no generator or retroactive population and leaves existing dens in place.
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

For earlier versions see the [upstream and integration audit](docs/upstream-audit.md) and [exact dependency provenance](docs/dependency-provenance.json). The optional-dimension verification uses the supplied Aether 1.5.10 and Eternal Starlight 0.9.1 files; neither is a required dependency of this addon.

The [native adventure and manual parity verification](docs/adventure-verification.md) also records a complete no-addon client fossil adventure on the exact beta.2 server, plus seven native manual creation/replacement/reset/respawn/permission cases compared with a server without Keeper. Original screenshots retain their actual execution runs; completed checks are reused.

## Protection integration

Server break events, explosion filtering and ordinary level/chunk removal guards cover protected crystals. The optional Carry On hook rejects a protected den before serialization, because official Carry On 2.2.6 (file 2.2.6.13) ignores a failed removal after creating carried data. The live log names a custom `player-stacking-portal-fix` build with the same mod version; the exact supplied custom JAR was inspected and its guarded block-pickup method matches the official release, but it is not loaded in the hosted fixture. See [comparison and limits](docs/carryon-live-comparison.md). The optional Building Wands 2.14 hooks deny item awards before removal, omit protected sources from its copy buffer, and reject protected destinations before placement effects. Vanilla `/clone` rejects selected protected sources and destinations before copying or overwriting block-entity data, preserving its normal filters. Existing relocation tags and claim checks remain in place. Arbitrary unrelated mods that bypass normal world APIs are not certified by these checks.

## Verification and development

Builds and tests run only on standard free GitHub-hosted Ubuntu Actions runners on `work/raid-den-keeper-controls`. No local builds, live/TEST installation, release or default-branch merge are performed. Hosted verification records the exact JAR, checksums, commit/run provenance and test reports. Runtime evidence is reported separately from unit/source/archive checks; see [verification scope](docs/verification.md).

The no-addon/Carry On continuation passed in [run 46834768116](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46834768116), tested fixture commit **`ce55907271555ae5050d3a304a0851d29269a691`**: **12 client checks, 12 independent server checks and 11 original in-game captures**. The client physically lacked Keeper while the server loaded the unchanged beta.2 archive. Native chat/Shift/right-click verified join and permission behavior, protected ordinary/OP/adventure den pickup denial, preservation of the native relocation exclusion, and successful ordinary chest pickup/place with its name and contents intact. This fresh fixture used no live or archived preset. See [exact scope and remaining gaps](docs/coexist-client-verification.md).

The connected-client continuation passed in [run 46811853236](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46811853236), tested fixture commit **`fbf85401a553fc10bd70768f10bdaf481aa1de07`**: **17 client checks, 9 independent dedicated-server checks and 14 original in-game captures**. It exercised actual `/raidkeeper` entry, Save/Reload, native OP revocation and ordinary-player denials, followed by native raid hosting, battle input, victory, catching, pouch rewards, return and cleanup. Both actual processes verified the exact product JAR, loaded dependency versions and deployed JVM. See [connected verification and its limits](docs/connected-client-verification.md).

The original packaged beta.2 JAR was compiled in [run 46536710017](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46536710017), product commit **`67e6de6a6c2d775ff58e9ab03c45d949f30e9980`**. Its bytes are unchanged: **104,618 bytes**, SHA-256 **`8abc674711bde9e23cfa30077f96070dddbf9dd840705400fd209f3fb0f76a4b`**. The prior fully green [canonical run 46540400962](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46540400962) records **22 unit passes**, **46 base passes / 3 optional skips**, **4 restart passes**, **58 optional-world passes** and **9 disconnected layout captures**. The connected continuation validated and preserved all 50 original evidence files without rerunning those completed jobs or rebuilding the product.

The historical beta.2 consolidated artifact is **[Raid-Den-Keeper-Controls-test-evidence](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46834768116/artifacts/15580864722)**. Its `EVIDENCE.md` and `index.json` distinguish **11 new no-addon/Carry On captures**, **14 prior connected settings/raid captures** and **nine original disconnected layout captures**. All 87 prior canonical files and their original run/commit labels are preserved byte for byte; successful prior jobs were not rerun. Headless checks have logs/results and **no screenshots**. All PNGs remain unedited, including normal first-join notifications. Structured observations establish permissions, exact runtime identity, guard entry, persistence, PC contents and no duplication. Worlds, player saves, accounts, private/custom binaries, secrets and asset archives are excluded. The active live preset remains unverified and was not read or inferred by the new fixture.
