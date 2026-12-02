# Connected-client continuation

## Recorded result

[Hosted run 46811853236](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46811853236) completed successfully at tested fixture commit **`fbf85401a553fc10bd70768f10bdaf481aa1de07`**. The actual client passed **17 named checks**, and the actual dedicated server passed **9 independent checks**. The unchanged production permission guard recorded **3 authorized and 2 denied requests**. All **14 original connected screenshots** are present. The final native raid report records the ordinary player's real turn, victory, Magikarp in PC storage, ball count 4 to 3, issued/used pouch, native loot, home return, preserved den with clear count 1, restored party and normal cleanup.

The canonical [Raid-Den-Keeper-Controls-test-evidence artifact](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46811853236/artifacts/15571648167) is **4,358,469 bytes**, ZIP SHA-256 **`0a5fb1b4fed1ef707594897d8a70401958a9899ce73fd24dcc23f078b810d89d`**. Its collector reports `connected_complete=true` with no warnings; all 86 entries in its outer checksum manifest were verified after download. The 50 prior canonical files are preserved byte for byte under `prior-green/` with their own provenance.

All 14 original connected PNGs were visually inspected after download. The End rate, Save acknowledgement, permission denials, battle controls, native success prompt and inventory changes are readable. Native first-join notifications cover part of the upper-right settings title/toggle area, and tier inputs lie below the captured scroll viewport. Early raid images retain the expected permission-error chat and normal advancement toasts; the return image places the den partly behind the hotbar. These original frames remain unedited. Global toggle values, revision/disk persistence, PC contents and exact cleanup are independently established by structured server observations, not inferred from the images. No completed job was rerun to improve presentation.

This continuation addresses the previously unverified real client settings round trip and native raid lifecycle. It compiles only disposable test fixtures and reuses the existing production archive:

- `Raid-Den-Keeper-Controls-1.21.1-neoforge-0.1.0-beta.2.jar`
- 104,618 bytes
- SHA-256 `8abc674711bde9e23cfa30077f96070dddbf9dd840705400fd209f3fb0f76a4b`
- Original build [46536710017](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46536710017), commit `67e6de6a6c2d775ff58e9ab03c45d949f30e9980`.
- Prior canonical green evidence [46540400962](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46540400962), commit `71d274447bacd0b0463190d4495c4392ebe562f1`.

## Hosted execution and exact runtime

The existing isolated branch workflow uses standard `ubuntu-24.04` GitHub-hosted runners. It validates the prior source/artifact provenance, downloads the unchanged JAR, compiles `src/livetest` against that archive, and prepares ModDev's native standalone server/client launch scripts. Gradle exits before the two game JVMs start. The test fixture source sets never substitute `main.output` for the product JAR.

Both processes independently verify loaded product class/resource origins, archive bytes/hash and actual loaded versions: Minecraft 1.21.1, NeoForge 21.1.249, Cobblemon 1.8.4+1.21.1, Raid Dens 0.14.2+1.21.1, and Java 21 / Eclipse Adoptium runtime `21.0.13.1+2-LTS`. Carry On is the already verified official 2.2.6 archive, SHA-256 `d4f9576b6593db9486a89d35c1d84c31ee89141d99dbae2aa470350ab53c4e09`. This is not execution of the separately inspected custom live Carry On build.

The client connects normally to a dedicated server bound to `127.0.0.1:25565`. Both fresh game directories, the synthetic offline identity and the Xvfb-rendered client exist only on that disposable runner. No owner login, existing player profile, live server, Windows TEST instance or local game launch is involved.

## Entry points exercised

The client enters `/raidkeeper` through Minecraft's chat screen. It clicks the production settings controls and Save/Reload buttons. Passive test observers record the received production snapshots, while the independent server records revision, stored/effective values and the native configuration file hash. Reload means the screen's authoritative snapshot refresh; it does not mean Minecraft `/reload`.

The ordinary-player negative control revokes this same connected player's native OP permission after opening the actual operator form. It then clicks Save and Reload on that form and attempts `/raidkeeper` again. A pass requires real server denial, configuration-free error payloads, retained unsaved draft, cleared pending state and unchanged server file/revision. This is a same-session privilege-revocation test, not a second login account.

The native raid fixture supplies a separate ordinary Magikarp den, a level-100 Pikachu with Thunderbolt and four ordinary Poké Balls. The setup uses the existing upstream boss assignment before interaction, retaining its actual boss/tier rules. The connected non-operator then uses the den, aims the normal send-Pokémon key at the native boss, clicks the real battle controls, wins through native damage, accepts the native catch/reward, leaves through the native raid HUD and uses the issued pouch. Independent observations require the actual battle/raid victory, PC catch, consumed ball, issued/used pouch, loot, home return, restored party, retained den and normal native session/region cleanup. The fixture does not set damage, victory, catch, rewards, return or cleanup outcomes.

## Evidence and scope

The canonical artifact remains `Raid-Den-Keeper-Controls-test-evidence`. Its root report/index distinguishes newly observed connected results from all reused original reports. All original PNG bytes are preserved, with scenario, run, fixture commit, exact product identity, dimensions and SHA-256. Partial results and failed launches remain explicitly incomplete.

The prior 22 unit tests, base 46 passes/3 optional skips, four restart passes, 58 optional-world passes and nine disconnected layout captures are reused rather than rerun. The original headless suites have logs/results and no screenshots. The nine old screenshots retain their original disconnected synthetic-demo scope and original capture run. No image is manufactured to represent a headless assertion.

The active running Unyielding preset/datapacks remain unverified. These two new game directories use the provenance-recorded archived 1.0.14 reference solely as a disposable test input. This continuation neither reads nor changes active server settings and does not imply that archived rates/dimensions/tier weights are current. The connected lifecycle does not establish pack balance or repeat natural-generation/protection sampling. Optional dimensions and Open Parties and Claims are covered by the preserved earlier headless evidence, not loaded anew in this connected fixture.

The workflow uploads only original screenshots, structured observations and selected build/game logs. It excludes game worlds, player saves, account/configuration files and asset archives. The final report must cite actual completed run outputs; this document describes the fixture and is not itself a test pass.
