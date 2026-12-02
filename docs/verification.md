# Verification scope

## Current completed evidence

The original checkpoint notes below are historical. The optional suite subsequently passed in [canonical run 46540400962](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46540400962), commit `71d274447bacd0b0463190d4495c4392ebe562f1`, with 58 optional-world checks passed. The connected-client continuation then passed in [run 46811853236](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46811853236), tested fixture commit `fbf85401a553fc10bd70768f10bdaf481aa1de07`: 17 client checks, 9 independent server checks and 14 original screenshots. It reused every prior successful headless/restart/layout result and the unchanged 104,618-byte beta.2 JAR.

The no-addon/Carry On continuation subsequently passed in [run 46834768116](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46834768116), tested fixture commit `ce55907271555ae5050d3a304a0851d29269a691`: 12 client checks, 12 independent server checks and 11 original in-game screenshots. The actual client physically lacked Keeper; the server retained the same exact beta.2 JAR. Native client input verified join/permission behavior, protected den pickup denial and ordinary chest carrying/placement with preserved contents. No live or archived preset was used in this new fixture, and no previous successful job was rerun.

See [the settings/raid connected result](connected-client-verification.md), [the no-addon/Carry On result and limits](coexist-client-verification.md), and [the current canonical consolidated artifact](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46834768116/artifacts/15580864722). The live active Unyielding preset remains unverified. These results establish only the recorded exact-version fixtures; historical limitations below are superseded only where the later results explicitly supply new evidence.

All compilation, unit tests, Minecraft execution and runtime assertions run on standard free GitHub-hosted `ubuntu-24.04` runners. Local work is source editing and read-only source/artifact inspection. The workflow does not deploy or install into an existing server, merge the default branch, or publish a release.

Results belong to the exact Actions run and commit. Compilation alone is not runtime evidence, and an earlier assertion passing in a failed sequential suite does not establish that later assertions ran. The final deliverable must be identified by its run, commit, filename, byte size and SHA-256.

## Beta.2 continuation checkpoint

The product JAR was compiled in [run 46536710017](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46536710017), commit **`67e6de6a6c2d775ff58e9ab03c45d949f30e9980`**. That run completed the base and visual jobs, while its optional job failed during server startup. It is not an all-jobs-passed result.

| Original result | Recorded outcome and scope |
| --- | --- |
| Unit tests | **22 passed**; configuration validation and JSON5 preservation checks |
| Base server integration | **46 passed, 3 skipped**; Aether, Eternal Starlight and real OPAC coverage were skipped because those optional mods were absent |
| Restart | **4 passed** in the second server JVM, including saved controls and native omitted-entry normalization |
| Visual fixtures | **9 passed**, with nine original Minecraft PNGs; disconnected synthetic snapshots, no world, Save/Reload action or network request |
| Optional dimensions and OPAC | **Failed before tests**: OPAC startup encountered GameTestServer's null native profile cache; no optional-runtime pass is established by that job |

The original artifact is **`Raid-Den-Keeper-Controls-1.21.1-neoforge-0.1.0-beta.2.jar`**, **104,618 bytes**, SHA-256 **`8abc674711bde9e23cfa30077f96070dddbf9dd840705400fd209f3fb0f76a4b`**. Its original JAR artifact ID is **15435535252**; original base evidence is **15434787797**. These identities are pinned in [the continuation source record](../ci/base-evidence-source.json). The completed server phases and visual capture checked that the packaged product JAR, rather than development output directories, supplied the production code and resources.

The optional fixture now supplies native profile services before GameTestServer's superclass constructor runs. That **test-only repair awaits hosted verification** at this checkpoint. A later consolidated artifact and its individual reports determine the final optional outcome; this document does not promote the pending repair to a pass.

### Follow-up: native OPAC player lifecycle

[Continuation 46539213780](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46539213780), commit `f9dcd82cf352fd7c52cfd684d033e1034faff16c`, validated reuse of the original JAR, base/restart results and nine captures. Its optional server initialized native profile services successfully. The log records a successful real OPAC owner/outsider claim check and enabled/excluded/globally-disabled fresh-chunk checks in the actual Aether and Eternal Starlight dimensions. The job then failed in OPAC's party scheduler when the disconnected raid host was added to the native player list without normal OPAC login initialization. Those individual log observations do not make the failed sequential job a complete optional-suite pass.

The next test-only repair performs OPAC 0.33.0's own pre-world-join, world-join and post-world-join initialization, in its native order, for that owned FakePlayer registration, with native logout during cleanup. It preserves the absent network channel, unnegotiated client capabilities and non-admin claim policy; no OPAC scheduler or claim handler is suppressed. This is explicit disposable fixture setup, not a client login or packet-transport test. The production JAR, original evidence pins and real claim assertions remain unchanged. The next hosted result must establish completion before the optional suite can be reported as passed.

## Hosted jobs and evidence

| Job | Scope | Evidence |
| --- | --- | --- |
| `build` | In this continuation, validates and reuses the exact original product JAR, 22 unit tests, archive/reference-file checks, base integration and second-JVM restart results; no product rebuild or repeat of those tests | Original JUnit reports, `integration.json`, `restart.json`, logs, dependency hashes, JAR/checksum and original run/commit files; a separate reuse-provenance record |
| `optional-dimensions` | New hosted execution of the repaired test fixture using the same downloaded product JAR with Aether 1.5.10, Eternal Starlight 0.9.1 and OPAC 0.33.0; both real dimensions must be present; native claim owner/outsider assertions remain enabled | Current optional report if reached, startup/test logs, runtime identity and dependency hashes; success remains pending at this checkpoint |
| `visual-layout` | Validates and reuses the nine completed original captures from the source run, at 960×600/scale 2, 640×480/effective scale 2, and 960×720/scale 3; no repeat rendering of unchanged inputs | Original PNGs, `visual-fixtures-result.json` and `capture-provenance.json` unchanged; current reuse validation is recorded separately |
| `evidence-batch` | Consolidates the existing job outputs without executing tests again | One `Raid-Den-Keeper-Controls-test-evidence` artifact containing `EVIDENCE.md`, `index.json`, original captures, headless reports/logs, exact JAR identity when available, and SHA-256 checksums |

Every server and fresh visual run checks that NeoForge loaded the exact selected production JAR, verifies representative class origins and all packaged resource bytes, and records loaded dependency versions/hashes plus the actual JVM. Optional and visual jobs consume the base job's artifact; they do not build independent product JARs. The pinned hosted JVM is the supplied Eclipse Adoptium **21.0.13.1+2-LTS**, and runtime assertions must confirm that identity. The disposable config seed is archived **1.0.14**, explicitly labeled as a fixture and not the live active preset.

The runtime and visual harnesses are separate source sets. Their classes, passive observation mixins, test dimensions and bootstrap modifications are excluded from the product JAR. The product archive check also rejects bundled upstream classes and additional world-generation/biome-modifier data.

Reuse fails closed. The continuation must establish that production, unit-test, runtime-probe and build inputs match the pinned source, that the original base job succeeded, that its artifacts remain available, and that the product filename, size, hash and runtime-origin assertions agree. A changed input or missing/invalid original artifact stops reuse instead of silently rebuilding or rerunning successful checks. Visual reuse separately verifies its production, visual-fixture, probe and build inputs and the complete nine-scenario capture set. See the [base reuse planner](../ci/base_evidence_plan.py) and [visual reuse planner](../ci/visual_capture_plan.py).

Original JAR identity files, reports, PNGs and capture provenance keep their original run and commit. Separate sidecars record the continuation's validation; neither an older screenshot nor an original base assertion is relabeled as new execution. New Minecraft execution is confined to the repaired optional fixture, whose test/support classes can compile without rebuilding the product. The consolidated index distinguishes the disconnected visual demo from headless checks, which have no screenshot. Copying is allowlisted to evidence files, and PNG bytes are hash-checked during consolidation. Player saves, worlds, options, account/credential files and unrelated asset directories are excluded.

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

### Optional OPAC startup repair

Minecraft 1.21.1's GameTestServer passes `NO_SERVICES` with a null profile cache. NeoForge invokes OPAC's normal `ServerAboutToStart` handler before loading the GameTest world; OPAC 0.33.0's `ServerPlayerClaimInfoManager.onAdd` performs a UUID lookup through that cache. This is the original optional job's startup failure, before the claim or dimension assertions ran.

The [test-only services hook](../src/gametest/java/dev/anya/raidkeeper/gametest/mixin/GameTestServicesMixin.java) replaces the constructor's Services argument only when OPAC is loaded and the original cache is null. Its [helper](../src/gametest/java/dev/anya/raidkeeper/gametest/GameTestProfileServices.java) calls native `Services.create(new YggdrasilAuthenticationService(Proxy.NO_PROXY), directory)` inside the disposable game directory. MinecraftServer then performs its normal cache-executor initialization and shutdown cleanup. OPAC's own profile-cache mixin and claim handlers remain active. The helper does not change authentication flags, player profiles, operator permissions or claim policy, and its cache files are excluded from delivered evidence. The hosted log marker is `RAIDKEEPER_GAMETEST_PROFILE_SERVICES_INITIALIZED`; that marker alone is not a claim-test pass.

## Limits that must remain explicit

- The supplied 1.0.14/1.0.15 ZIPs are archived references. They do not prove the currently deployed server's config or active datapacks. The addon inherits the installed native settings and applies neither reference automatically.
- The suite runs the pinned dependency subset, not a complete installed Unyielding server. The completed base suite has an independent cancellation-listener check; that is not an OPAC installation. The optional fixture separately installs exact OPAC 0.33.0 and requires native claim owner/outsider break checks, but this checkpoint has no successful optional result. Direct claim creation is fixture setup, not a test of claim commands or claiming limits. Other inspected mover integrations have source-audit limits recorded in dependency provenance.
- Fake-player server checks do not verify login, client packet transport, a real client Save/Reload round trip, client mining duration, or an addon-absent-client connection. Client-optional ordinary play is supported by the exact NeoForge connection design reviewed, but requires its own end-to-end join observation.
- A real native battle starting is distinct from playing turns through a client, winning, catching, or receiving rewards. Those outcomes must not be claimed without corresponding evidence.
- The visual job verifies actual rendering, reachable controls, dimension navigation, sticky actions, compact layouts and explicit native Overworld default labels using synthetic snapshots. It opens no world and sends no network actions. Its values are not a pack preset.
- Native Raid Dens hardness is initialized at startup and is not synchronized to clients. Enabling breaking after negative-hardness initialization needs a full server/client restart; a client with its own native `can_break=false` also needs that setting corrected and a client restart. Server protection takes effect immediately.
- Generic removal guards cannot certify arbitrary mods that write directly into chunk sections or perform unrelated command/NBT mutations. The concrete installed Carry On/Building Wands copy-before-removal paths and vanilla clone are guarded explicitly; native same-block updates remain available for raid lifecycle behavior.
- The current live log names a custom Carry On player-stacking/portal fix. Its supplied JAR has an unchanged block-pickup method under exact static comparison, but hosted runtime uses official Carry On 2.2.6 (file 2.2.6.13). The custom binary itself is not runtime-certified; see `carryon-live-comparison.md`.
