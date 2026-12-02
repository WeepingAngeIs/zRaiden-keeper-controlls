# Hosted no-addon normal-defeat verification

This is an additional disposable-fixture check on the existing
`work/raid-den-keeper-controls` branch. It does not change the production addon,
native raid implementation, runtime pins, or any active server setting. A pass
must come from the actual hosted results, not from this test specification.

## Exact candidate and reused evidence

- Candidate: `Raid-Den-Keeper-Controls-1.21.1-neoforge-0.1.0-beta.2.jar`,
  104,618 bytes, SHA-256
  `8abc674711bde9e23cfa30077f96070dddbf9dd840705400fd209f3fb0f76a4b`.
- Original product commit: `67e6de6a6c2d775ff58e9ab03c45d949f30e9980`;
  [original build](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46536710017).
- Reuse all 249 files from
  [the successful voluntary-exit batch](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46867427375),
  commit `84aae566ffc7533f6a1d9d3ecd43f39d9ab916ad`, artifact `15595544450`.
  `ci/defeat-evidence-source.json` pins its digest and internal manifests.
- Do not execute passed voluntary exit, adventure success, manual parity,
  Carry On, operator screen, generation, headless or restart cases again.

The dedicated fixture loads the exact archive; the rendered client physically
omits Keeper. Both sides must establish Minecraft 1.21.1, NeoForge 21.1.249,
Temurin 21.0.13.1+2-LTS, Cobblemon 1.8.4+1.21.1, Raid Dens 0.14.2+1.21.1 and the
already-approved official Carry On 2.2.6 archive by loaded version and hash.
The private custom Carry On binary and current Unyielding preset are neither
inputs nor inferred replacements.

## User-facing path

1. Initial owned setup creates the same native Aerodactyl adventure den through
   the client ChatScreen, supplies one fully healed legal level-1 Magikarp with
   Splash, two Raidite keys and four Poke Balls, and places a charged native
   Cobblemon healer nearby. The player is then deopped.
2. The ordinary no-addon client uses the native den, adventure-choice widget,
   R binding and Fight/Splash widgets. Native bosses, random choices, AI, damage,
   moves and outcomes are unchanged. The boss must win through combat.
3. A passive observer requires exactly one native `BATTLE_ENDED` event for that
   battle: `VICTORY`, the player in losers, a non-player winner, the entire party
   fainted, and no flee, forfeit or forced stop. A Splash choice may be preempted
   by a faster fatal boss move; executing Splash is not the victory criterion.
4. After the battle ends and at least forty server ticks pass, the client uses
   the native post-battle Leave control. This tests normal return following
   defeat. It does not claim automatic return, and it never leaves an active
   battle in this scenario.
5. Observe 100 consecutive clean server ticks at the original den: restored
   party, unchanged PC and den UUID, zero clears, no rewards, exact inventory,
   no native battle/session/participant/request/reward/close queue, removed
   region and boss, and an unlocked active den. The original party must remain
   naturally fainted until the next step.
6. The ordinary client right-clicks the native healer with an empty hand. Its
   actual user, native healing ticks and restored full party health must be
   observed. No post-start heal command, damage setter or repair is allowed.
7. Use the remaining key and native choice/R controls to establish a different
   native session and battle at the same den. Complete a second combat defeat
   and post-battle return to leave the disposable fixture clean. Inventory must
   contain only the original four balls, with zero rewards or extra clears.

The fixture observes the native failed instance and actual active registries.
It preserves the retired Java session object's actual enum in evidence; it
does not force that object to `FAILED` or treat an otherwise unreferenced enum
as a live lock. Successful new-session/new-battle entry is required separately.

## Source audit and limits

Read-only source audit used Raid Dens 0.14.2 at
[`36d4809c2e15847571ad39dd9e0452621f713989`](https://github.com/necro50n3/cobblemon-raiddens/tree/36d4809c2e15847571ad39dd9e0452621f713989)
and official Cobblemon 1.8.4 at
[`b79dbcca802e10fb7eda89c568a874f7891a2d28`](https://gitlab.com/cable-mc/cobblemon/-/tree/b79dbcca802e10fb7eda89c568a874f7891a2d28).
Relevant entry points are `CobblemonRaidDens.raidFailEvent`,
`RaidInstance.removePlayer`, `RaidUtils.leaveRaid`, `LeaveRaidPacket`,
`PokemonBattle.end`, and native healing-machine block use/ticks. Source audit
guides the observer; runtime evidence remains the acceptance gate.

Fresh disposable controls are `enable_spawning=false`, `can_break=false`,
`reset_time=3`, `reset_mode=GAME_TIME`; the den has automatic reset disabled.
Native `retry_failed_raids=true` and `max_clears_include_fails=false` are observed
defaults, not claims about the actual running pack. The live preset remains
unverified and untouched. Multiplayer, disconnection and arbitrarily delayed
races are outside this bounded test.

## Evidence and execution boundary

The standard `ubuntu-24.04` workflow compiles only the added fixture and loads
the existing production archive in a fresh loopback server and Xvfb-rendered
client. No local build or game launch is used. The collector requires eight
client checks, three server checks, exact identities and fifteen original PNG
captures of den entry, both battles, both defeats, post-defeat controls, both
returns and inventories, plus native healer use/recovery.

The named artifact `Raid-Den-Keeper-Controls-test-evidence` contains the original
captures, JSON observations, logs, current run/commit/JAR provenance, checksum
manifest, and byte-identical prior evidence. Partial observations remain
labelled incomplete if the new path fails. Screenshots are not fabricated or
edited. Headless checks retain logs/results with no screenshot; prior visual
demos retain their original run and limited scope. Saved worlds, real player
data, secrets and asset archives are excluded.
