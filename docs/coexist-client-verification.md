# Client without Keeper and native Carry On verification

## Completed result

[Hosted run 46834768116](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46834768116) passed both jobs at tested fixture commit **`ce55907271555ae5050d3a304a0851d29269a691`**, on the existing `work/raid-den-keeper-controls` branch. It records **12 client checks, 12 independent dedicated-server checks and 11 original in-game screenshots**. The client and server both exited with code 0. Only the new fixture source sets were compiled; the production JAR was reused without rebuilding.

The canonical artifact is [Raid-Den-Keeper-Controls-test-evidence](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46834768116/artifacts/15580864722): **5,318,193 bytes**, ZIP SHA-256 **`410765831869bf22f1faa4a022d2e5b2b2d9cf5a7818681f8360835b99578f18`**. Its index reports `coexist_complete=true` and no warnings. All **120 outer checksum entries** were verified after download; all **87 prior canonical files** were compared byte for byte against the original download. No prior successful headless, restart, optional-world, settings, raid-lifecycle or disconnected visual job was executed again.

## Exact product and runtime

The server loads **`Raid-Den-Keeper-Controls-1.21.1-neoforge-0.1.0-beta.2.jar`**, **104,618 bytes**, SHA-256 **`8abc674711bde9e23cfa30077f96070dddbf9dd840705400fd209f3fb0f76a4b`**. The original product was compiled in [run 46536710017](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46536710017), commit **`67e6de6a6c2d775ff58e9ab03c45d949f30e9980`**. The server runtime probe verifies its actual archive, class origins and packaged resource bytes.

The client deliberately has **no Keeper JAR**. Its runtime probe establishes that the loader has no `raidkeeper` entry, the product class cannot load, four named product classes/resources are absent, and no loaded mod originates from the product archive. The dedicated server independently verifies that this actual connection negotiated none of Keeper's three payload channels.

| Runtime component | Observed in both game processes | Product dependency range |
| --- | --- | --- |
| Minecraft | `1.21.1` | `[1.21.1]` |
| NeoForge | `21.1.249` | `[21.1.249]` |
| Java | Eclipse Adoptium `21.0.13.1+2-LTS`, Linux amd64, Java 21 | Java 21 toolchain/runtime |
| Cobblemon | `1.8.4+1.21.1` | `[1.8.4+1.21.1]` |
| Cobblemon Raid Dens | `0.14.2+1.21.1` | `[0.14.2+1.21.1]` |
| Cloth Config | `15.0.140` | `[15.0.140,16)` |
| Carry On | Official mod version `2.2.6`, file `2.2.6.13` | Optional guarded integration; not a required dependency |

The exact official Carry On archive is **361,486 bytes**, SHA-256 **`d4f9576b6593db9486a89d35c1d84c31ee89141d99dbae2aa470350ab53c4e09`**. The separately observed custom live player-stacking/portal-fix binary is not imported or runtime-certified. See [the exact binary comparison and limits](carryon-live-comparison.md).

## Actual client entry and independent observations

One rendered client uses native `ConnectScreen` to join the real dedicated server at `127.0.0.1:25565`. There is no integrated server or FakePlayer. The synthetic offline identity and fresh world exist only on a standard free `ubuntu-24.04` GitHub-hosted runner.

The operator enters `/raidkeeper` through native chat and Enter. Production code responds with its install-client guidance while leaving server config bytes/revision unchanged. After native OP revocation, the same real connection enters the command again and receives native command denial. The player remains connected and continues normal world interactions.

The client then supplies **eight ordinary mouse-use binding clicks**. Native client ticks process the normal Shift key and generate Carry On's own packets; the server observes **five key-down and five key-up packets**. The test driver neither calls pickup/placement handlers directly nor manufactures their packets or carried data. Named fixture commands only prepare the fresh blocks, move the synthetic player, change its role/disposable `can_break` setting and request observations.

| Scenario | Independently established server result |
| --- | --- |
| Protected ordinary den, non-operator | One real Carry On pickup entry with valid general preconditions; zero original-body entries because Keeper returned first; same source block/entity/saved NBT; no carried clone or drops |
| Protected ordinary den, OP2 | Same denial and unchanged source; operator status did not bypass protection |
| Ordinary den with Keeper protection disabled | One original-body entry; the existing native relocation exclusion still denied pickup; no rule or tag was weakened |
| Adventure-marked den with ordinary breaking enabled | One real Carry On entry and zero original-body entries; source remained protected and unchanged |
| Chest opened without Shift | Actual native container menu with the expected contents; no pickup |
| Chest picked up with Shift | Native Carry On carrying state synchronized to the real client; source removed once; no dropped items |
| Carried chest placed with right-click | Native placement cleared carrying, left the old source empty and preserved the destination chest's custom name and contents |
| Placed chest opened normally | Actual client container shows the same name, 13 emeralds and 2 diamonds; independent server check confirms all other chest slots and the player inventory are empty |

These are ordinary survival interactions. The OP2 control does not claim a new client creative-mode test. The crystal fixtures are explicitly inactive ordinary/adventure-marked native blocks; they are not a new raid-lifecycle or generation test.

## Original screenshots and reused evidence

All 11 new PNGs are under `coexist-client/screenshots/` in the named canonical artifact. Its `index.json` records each original filename, scenario, run, tested fixture commit, exact server JAR, client-absence scope, SHA-256, byte size, framebuffer dimensions and contemporaneous independent server observations.

All 11 were visually reviewed after download. The den, native command feedback, carried/placed chest and the before/after inventory contents are readable. Normal first-join notifications remain in the originals; an early chat message persists over the first den attempt. The PNGs are unedited. Permissions, product absence, guard-entry counts, source NBT and no-duplication facts are established by the structured observations alongside the images.

The preserved `prior-green/` folder contains [run 46811853236](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46811853236)'s completed operator settings/permission round trip and genuine connected raid lifecycle, with all 14 original captures and original run/commit labels. Its nested prior evidence retains the 22 unit passes, 46 base passes/3 optional skips, four restart passes and 58 optional-world passes. Those headless checks have **logs/results and no screenshot**. The nine older disconnected synthetic-layout captures retain their separate original demo scope. The batch therefore contains 11 new connected captures, 14 prior connected captures and nine prior disconnected demo captures, without relabeling earlier work as new execution.

## Fixture repairs and boundaries

[Run 46833644091](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46833644091) stopped at fixture compilation because Minecraft 1.21.1 names block entities through item components. The setup was corrected to use that native API. [Run 46833899591](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46833899591) reached chest placement and captured ten original PNGs, then Minecraft kicked the synthetic client for rapid fixture commands. That run remains incomplete. The input driver now waits 30 observed server ticks between commands, preserving the native spam check; the complete retry is the successful run identified above. Neither repair changes production code or metadata.

The new fixture imports **no live or archived raid preset/datapack**. Its two fresh directories specify only `enable_spawning=false` and `can_break=true`; all other values start from the exact native mods. Later named setup changes affect only the disposable `can_break` value. The running Unyielding preset remains unverified and untouched; historical archived references remain historical.

The custom live Carry On binary, entity/player stacking, portals, active-session client carrying and the full live pack are not runtime-certified here. A complete raid lifecycle with Keeper absent on the client was not executed; the preserved genuine raid lifecycle used a client with Keeper installed. Optional dimensions and OPAC are absent from this new client fixture, with their prior successful headless evidence retained separately. Arbitrary movement mods that bypass normal world APIs remain outside the verified scope.

No new product JAR, second generator, Unyielding repository change, local game/build/test, owner-PC use, live/Windows TEST installation, staging deployment, merge, release, paid runner or visibility change was performed. Only allowlisted original evidence is uploaded; worlds, player saves, private/custom binaries, accounts, secrets and asset archives are excluded.
