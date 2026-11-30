# Verification scope

All compilation, unit tests, Minecraft execution and runtime assertions run on standard free GitHub-hosted `ubuntu-24.04` runners. Local work is source editing and read-only source/artifact inspection. The workflow does not deploy or install into an existing server, merge the default branch, or publish a release.

Results belong to the exact Actions run and commit. Compilation alone is not runtime evidence, and an earlier assertion passing in a failed sequential suite does not establish that later assertions ran. The final deliverable must be identified by its run, commit, filename, byte size and SHA-256.

## Hosted jobs and evidence

| Job | Scope | Evidence |
| --- | --- | --- |
| `build` | One product JAR compilation; config-validation/lossless-JSON5 unit tests; archive and 23 preserved reference-file hashes; runtime suite loading that exact packaged JAR with optional worlds absent; a second server JVM for saved-config/default persistence | JUnit reports, `integration.json`, `restart.json`, Minecraft logs, dependency hashes, exact test JAR and checksum |
| `optional-dimensions` | The same downloaded product JAR with actual Aether 1.5.10, Eternal Starlight 0.9.1 and OPAC 0.33.0; both real dimensions are required to be present; real native claim owner/outsider checks | `optional-dimensions.json`, Minecraft logs, dependency hashes |
| `visual-layout` | A disconnected Minecraft client renders the production settings screen with clearly labeled synthetic values at 960×600/scale 2, 640×480/effective scale 2, and 960×720/scale 3; unchanged production/fixture/build inputs reuse the completed original captures | Nine original PNGs for the current fixture, `visual-fixtures-result.json`, and actual capture provenance |
| `evidence-batch` | Consolidates the existing job outputs without executing tests again | One `Raid-Den-Keeper-Controls-test-evidence` artifact containing `EVIDENCE.md`, `index.json`, original captures, headless reports/logs, exact JAR identity when available, and SHA-256 checksums |

Every server and fresh visual run checks that NeoForge loaded the exact selected production JAR, verifies representative class origins and all packaged resource bytes, and records loaded dependency versions/hashes plus the actual JVM. Optional and visual jobs consume the base job's artifact; they do not build independent product JARs. The pinned hosted JVM is the supplied Eclipse Adoptium **21.0.13.1+2-LTS**, and runtime assertions must confirm that identity. The disposable config seed is archived **1.0.14**, explicitly labeled as a fixture and not the live active preset.

The runtime and visual harnesses are separate source sets. Their classes, passive observation mixins, test dimensions and bootstrap modification are excluded from the product JAR. The product archive check also rejects bundled upstream classes and additional world-generation/biome-modifier data.

Capture reuse preserves the original run and commit; it never labels an older screenshot as captured against the current JAR. The index explicitly distinguishes the disconnected visual demo from headless checks, which have no screenshot. Copying is allowlisted to evidence files, and original PNG bytes are hash-checked during consolidation. Player saves, worlds, options, account/credential files and unrelated asset directories are excluded.

## What runtime checks establish

The server suite exercises the actual pinned upstream classes and native world APIs:

- The production OP-level-2 authorization predicate, including an ordinary-player denial, plus survival and creative-operator attempts against protected crystals.
- Direct registered-feature placement and exclusion, distinct from actual fresh-chunk decoration. Fresh-chunk checks request `FULL` chunks in previously absent regions, observe real native crystal block entities, and compare enabled, dimension-excluded and globally-disabled zones.
- Native cached tier selection with explicit per-dimension weights, Overworld fallback, native omitted-entry defaults, cache refresh and concurrent-reader checks; preservation of existing dens when natural generation is disabled.
- Valid saves, stale-edit rejection, malformed reload rejection, preservation of externally edited file bytes until explicit reload, and a second JVM reading saved settings through native load-then-save normalization, including omitted Overworld defaults.
- Real break/removal paths, no item awards on denied destruction, adventure and active-session protection, and preservation of another listener's break cancellation.
- Real Carry On pickup with a successful chest control; real Building Wands world-drop/container routes, copy buffer and placement with ordinary controls; vanilla clone copy/move, protected destinations, preflight atomicity, native masks and filters.
- Native raid hosting, arena/home-block creation, boss creation, participant registration, teleport and cleanup. Any battle-initialization assertion is reported separately from those hosting checks.

Enabled fresh-chunk probes use native rate `1` so the test completes in a bounded region. They do not estimate the long-run frequency of the archived rate `256`. Preservation of that exact archived setting is established by the source bytes/hashes, and the addon still uses the existing feature and placement modifiers.

Vanilla's GameTest bootstrap normally bakes its flat preset against an empty dimension registry. A test-only redirect supplies the already-loaded datapack dimension registry so Raid Dens, Aether, Eternal Starlight and the noise probe retain their real definitions and generators. No mod dimension is replaced with a synthetic generator. The report records the actual Overworld generator; noise-probe checks are explicitly labeled and are not misrepresented as normal `minecraft:overworld` terrain.

## Limits that must remain explicit

- The supplied 1.0.14/1.0.15 ZIPs are archived references. They do not prove the currently deployed server's config or active datapacks. The addon inherits the installed native settings and applies neither reference automatically.
- The suite runs the pinned dependency subset, not a complete installed Unyielding server. The base suite has an independent cancellation-listener check. The optional suite separately installs exact OPAC 0.33.0 and exercises a native claim with owner/outsider break attempts; direct claim creation is fixture setup, not a test of claim commands or claiming limits. Other inspected mover integrations have source-audit limits recorded in dependency provenance.
- Fake-player server checks do not verify login, client packet transport, a real client Save/Reload round trip, client mining duration, or an addon-absent-client connection. Client-optional ordinary play is supported by the exact NeoForge connection design reviewed, but requires its own end-to-end join observation.
- A real native battle starting is distinct from playing turns through a client, winning, catching, or receiving rewards. Those outcomes must not be claimed without corresponding evidence.
- The visual job verifies actual rendering, reachable controls, dimension navigation, sticky actions, compact layouts and explicit native Overworld default labels using synthetic snapshots. It opens no world and sends no network actions. Its values are not a pack preset.
- Native Raid Dens hardness is initialized at startup and is not synchronized to clients. Enabling breaking after negative-hardness initialization needs a full server/client restart; a client with its own native `can_break=false` also needs that setting corrected and a client restart. Server protection takes effect immediately.
- Generic removal guards cannot certify arbitrary mods that write directly into chunk sections or perform unrelated command/NBT mutations. The concrete installed Carry On/Building Wands copy-before-removal paths and vanilla clone are guarded explicitly; native same-block updates remain available for raid lifecycle behavior.

- The current live log names a custom Carry On player-stacking/portal fix. Its supplied JAR has an unchanged block-pickup method under exact static comparison, but hosted runtime uses official Carry On 2.2.6 (file 2.2.6.13). The custom binary itself is not runtime-certified; see `carryon-live-comparison.md`.
