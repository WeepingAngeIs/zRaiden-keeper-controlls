# Exact beta.3 occupied-den update

The supported native `/crd dens` command updates an existing den. It has no
occupied-location rejection; no new rejection behavior is added. The earlier
explicit replacement matrix in run 46850491235 used beta.2. Exact beta.3 run
47002146473 proved fresh placement, neighbor preservation and usability, but
did not execute an occupied-den update. This isolated continuation closes that
one gap and preserves all 487 files from that canonical batch unchanged.

The original 104857-byte beta.3 archive is reused without rebuilding:
`Raid-Den-Keeper-Controls-1.21.1-neoforge-0.1.0-beta.3.jar`, SHA-256
`0a2ec9f7a4bf14d3b3d1490f2bdfe3850a13097bfa99e53d11ed5f35745813c1`.
Its product commit is `43397b5e61bb79fec4aad804d716f1c065d1527d`, original build
run 46940652663. Minecraft 1.21.1, NeoForge 21.1.249, Java 21.0.13.1+2-LTS,
Cobblemon 1.8.4+1.21.1, Raid Dens 0.14.2+1.21.1 and the existing approved official
Carry On 2.2.6 archive remain pinned. Runtime identity and archive origins are
verified independently on the real dedicated server and rendered no-addon client.

## One ordinary operator update

The approved fresh flat fixture/platform is reused with natural generation and
ordinary breaking disabled. Before tested input, its owned setup seeds exactly
one ordinary Magikarp den from the embedded native boss data. Its initial state
is CONFIG cycle, tier TWO, WATER, ordinary, active, zero clears, reset disabled.
This seed is explicitly a precondition, not another fresh-placement test.

The real OP2 client submits one native ChatScreen command:

```text
/crd dens 8 200 8 boss cobblemonraiddens:aerodactyl NONE false
```

Passive observers record the actual native command and exactly one call to
`RaidDenCommands.createRaidDenFromExisting`, without cancellation or changed
arguments/results. The same block entity object and UUID must survive. Intended
settings become Aerodactyl, NONE cycle, tier FIVE, ROCK and adventure; active,
zero clears and reset-disabled remain unchanged. Original serialized den data
and both settings snapshots are retained.

Within x=0..16, y=199..205, z=0..16, exactly one den block and one den block entity
must remain, with only the target changing. All 2022 neighboring block/entity
snapshots must match, including their SHA-256. At least 100 stable server ticks
are required; observations continue through usability. No whole-world census or
arbitrary command variant is claimed.

After the update passes, the existing owned party/key setup and deop run once.
The ordinary client uses native right-click, first-room choice and R input to
reach a genuine active battle through the updated same-UUID den. Matching client
and server battle UUIDs and sent-out party establish usability. The case ends
there; completed lifecycle, reconnect, generation, UI and fresh-placement cases
are not repeated.

Three original unedited captures show the seeded occupied den, updated den and
native battle. Their run/commit/JAR provenance and hashes accompany server-only
counts/settings observations in the canonical evidence artifact. No private
preset, optional-world or custom Carry On parity is claimed. Only standard free
GitHub-hosted disposable execution is used, with no product change, local game
or build, TEST/live/PC change, install, merge or release.
