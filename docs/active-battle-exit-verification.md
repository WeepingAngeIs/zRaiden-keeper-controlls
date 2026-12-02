# Uncovered native adventure failure path

The selected case is voluntary **Leave during an active battle**, followed by a normal same-den retry and another clean active-battle Leave. Existing run 46856776037 covers the full winning adventure and post-victory Leave; it does not establish active-battle cancellation. Canonical evidence run 46858252110 contains that successful lifecycle and previous manual/client/headless results. All 212 original files are pinned and reused unchanged.

The product remains the original 104,618-byte `Raid-Den-Keeper-Controls-1.21.1-neoforge-0.1.0-beta.2.jar`, SHA-256 `8abc674711bde9e23cfa30077f96070dddbf9dd840705400fd209f3fb0f76a4b`, from product commit `67e6de6a6c2d775ff58e9ab03c45d949f30e9980`. Only the disposable fixture, evidence validator and isolated-branch workflow change.

## Native entry and independent observations

A fresh synthetic platform, native embedded Aerodactyl adventure, legal strong Arceus, two Raidite keys and four ordinary balls are the preconditions. After deop, the real no-addon client hosts through den use, selects a displayed native adventure choice, uses the R challenge binding, and resolves one Calm Mind turn through the native battle controls. Escape minimizes the battle; native Alt and the actual Leave widget invoke the original LeaveRaidPacket handler.

The passive server observer records the packet at entry and return. It never cancels it, teleports, terminates a battle, edits a native outcome, supplies rewards, clears locks, restores a party or repairs inventory. It requires the native session to fail and the client to return to its original home/den, with restored party, unchanged PC and exact remaining key/ball inventory. Battle registry, participant/join queue, host request, reward queue, close queue, region, boss entity and den open/adventure state must stay clean for 100 server ticks.

The remaining initial key then hosts a new native session at the same den, through the same ordinary controls, with a distinct matching client/server battle UUID. A second native active-battle Leave verifies final cleanup without leaving the fixture in a raid. No post-start give/reset/teleport/repair or additional operator access is used. The final owned fixture command only certifies the already observed outcome and terminates the run normally.

## Exact scope

Only standard free `ubuntu-24.04` GitHub-hosted Actions launches the disposable dedicated server and rendered client. The packaged product is physically present on the server and absent from the client. Both independently verify Minecraft 1.21.1, NeoForge 21.1.249, Temurin Java 21.0.13.1+2-LTS, Cobblemon 1.8.4+1.21.1, Raid Dens 0.14.2+1.21.1 and approved official Carry On 2.2.6 by runtime version and pinned archive hash.

The active Unyielding preset remains unverified and is not read, imported or inferred. Fixture controls remain explicitly generation=false, can_break=false, reset_time=3, reset_mode=GAME_TIME; automatic reset is disabled on this den. Retry-after-failure and failed-clear accounting use observed upstream defaults, not a reconstructed pack preset. Custom Carry On is not imported.

Twelve original in-game PNGs are planned, with actual run/commit/JAR context and hashes: initial den; choice, active battle, Leave control, clean return and inventory for each visit; and the first resolved battle turn. They are combined with prior evidence in `Raid-Den-Keeper-Controls-test-evidence`. Missing or failed stages remain failures/gaps. Normal defeat, disconnect and multiplayer failure paths are outside this one selected case. No prior passing runtime job is repeated.
