# Raid Den Keeper Controls

A small client/server addon for **Minecraft 1.21.1, NeoForge 21.1.249, Cobblemon 1.8.4 and Cobblemon Raid Dens 0.14.4**. It edits the existing Raid Dens controls. It does not register a den generator, retrogen chunks, rewrite battles, change bosses/rewards, or modify Unyielding.

## Server controls

Use `/raidkeeper` or `/raidkeeper open` as an operator with permission level 2. The server checks permission when opening and saving, including direct network requests. Admins need this addon on their client for the screen. Ordinary play is designed to allow clients without the addon: its payloads are optional and it adds no game registries, data maps, extended enums or feature flags. A real client-without-addon join is a separate runtime verification item.

One screen edits natural generation, each dimension's native 1-in-X rate, seven native tier weights, and ordinary crystal breakability. Dimension identifiers come from the running server registry and existing configuration. Missing optional dimensions retain their entries as dormant settings. Compatible-biome counts check whether the existing upstream placed features are actually attached.

The settings always start from the server's current `config/cobblemonraiddens/common.json5` and live native configuration. No bundled preset is applied automatically. Saving uses a revision check, validates edits, retains a complete backup, and atomically replaces only the four controlled JSON5 values. Other settings, comments and unknown fields outside those values are preserved.

- A missing spawn-rate entry or rate 0 means **disabled**, not Overworld inheritance.
- A missing tier-weight entry uses Raid Dens' hardcoded **9 / 15 / 25 / 25 / 20 / 5 / 1**, not edited Overworld weights.
- Generation edits affect future chunk decoration. Existing dens remain available; no old chunks are populated again.
- Native tier-weight changes can also affect existing dens when their existing reset/cycle rules select a new boss/tier. Locked or bucket-based behavior remains upstream behavior.
- Protection takes effect server-side immediately. If crystals started with native negative hardness, making ordinary dens mineable also requires a full **server and client restart**. The screen reports this condition.
- Raid Dens does not synchronize its native crystal hardness. A client whose own `common.json5` still has `can_break=false` needs that native client setting enabled and a full client restart to mine ordinary crystals. The archived Unyielding client config already has it enabled. Server-side protection remains authoritative.
- Active raids, adventure crystals and raid home blocks stay protected. Creative mode and operator status do not bypass those protections. Claims and other mods' break denials remain effective.

`/raidkeeper status` prints the four effective controls. `/raidkeeper reload` validates and reloads those four controls from the native file; a malformed file leaves the old runtime settings intact. Minecraft `/reload` is not a Raid Dens JSON5 config reload.

## Preserved Unyielding references

The JAR and source include exact raid-config files from the supplied **Cobblemon Unyielding 1.0.14 and 1.0.15** archives under `presets/`. They are editable reference presets after extraction, not automatically installed config files. Both have the same generation rate, dimension map, seven weights and breakability. The 1.0.15 common config additionally contains `wish_uses`; other tier files also changed between the archives.

The supplied 1.0.14 was reported accepted by CurseForge, whereas 1.0.15 was supplied with a rejection report. These are precise archived sources; neither establishes the current live server's bytes. See [source provenance](docs/preset-provenance.json). Current runtime values always take priority.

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

Server break events, explosion filtering and ordinary level/chunk removal guards cover protected crystals. The optional Carry On hook rejects a protected den before serialization, because Carry On 2.2.6.13 ignores a failed removal after creating carried data. The optional Building Wands 2.14 hooks deny item awards before removal, omit protected sources from its copy buffer, and reject protected destinations before placement effects. Vanilla `/clone` rejects selected protected sources and destinations before copying or overwriting block-entity data, preserving its normal filters. Existing relocation tags and claim checks remain in place. Arbitrary unrelated mods that bypass normal world APIs are not certified by these checks.

## Verification and development

Builds and tests run only on standard free GitHub-hosted Ubuntu Actions runners on `work/raid-den-keeper-controls`. No local builds, live/TEST installation, release or default-branch merge are performed. The workflow produces the exact JAR, checksums, commit/run provenance and test reports. Runtime evidence is reported separately from unit/source/archive checks; see [verification scope](docs/verification.md).

The consolidated artifact is **`Raid-Den-Keeper-Controls-test-evidence`**. Its `EVIDENCE.md` and `index.json` identify every original screenshot's scenario, actual capture commit/run and scope, alongside headless results and logs. Headless checks have no screenshot. Disconnected client captures use labeled synthetic settings and are not evidence of the server tests. Completed captures are reused when all production, visual-harness and build inputs match their recorded source; changed inputs require new captures on the same free hosted workflow. Worlds, player-save files, account settings and credentials are excluded from the evidence bundle.
