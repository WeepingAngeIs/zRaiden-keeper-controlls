# Isolated active-room reconnect on beta.3

This is the next uncovered case after the successful compact tooltip check in
[run 46969521642](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46969521642).
That run and all 420 files in its canonical evidence artifact are reused byte for
byte. No UI, headless, ordinary raid, completed adventure, manual parity, defeat
or voluntary Leave matrix is scheduled again. This document describes the new
fixture contract; only the new run's original results establish a pass.

## Exact candidate and inputs

The existing product is downloaded from build 46940652663, artifact 15639792205:

- `Raid-Den-Keeper-Controls-1.21.1-neoforge-0.1.0-beta.3.jar`
- 104857 bytes
- SHA-256 `0a2ec9f7a4bf14d3b3d1490f2bdfe3850a13097bfa99e53d11ed5f35745813c1`
- Product commit `43397b5e61bb79fec4aad804d716f1c065d1527d`

It is not rebuilt. Only test fixtures compile. The dedicated server loads this
exact archive and validates module/class origins and packaged resources. The
actual client omits Keeper and proves that absence. Both sides independently
verify Minecraft 1.21.1, NeoForge 21.1.249, Java 21 / Temurin 21.0.13.1+2-LTS,
Cobblemon 1.8.4+1.21.1, Raid Dens 0.14.2+1.21.1 and the already approved official
Carry On 2.2.6 archive. All existing supporting dependency pins are retained.

This uses only the authorized branch, standard `ubuntu-24.04` GitHub-hosted
runner, a fresh loopback dedicated server and private Xvfb rendered client. The
synthetic offline profile, disposable config and initial party are the existing
approved fixture. No private preset, live data, custom Carry On, personal PC,
TEST or live installation is involved.

## Native path and independent evidence

The client uses the native `/crd dens` entry to create the embedded Aerodactyl
adventure, then drops OP permissions before gameplay. Initial setup supplies one
legal strong party, one entry key and four ordinary Poke Balls. A normal den
right-click, native adventure choice and R challenge start one first-room battle.
Client and server must report the same active battle UUID and actual send-out.

The client minimizes the battle through Escape and opens the vanilla pause menu.
It clicks the actual Disconnect widget, waits at least 100 server ticks with the
player absent, then uses native ConnectScreen to reconnect the same profile. It
does not terminate a process, inject a packet, use the previously tested Leave
widget, force an outcome or issue a repair/reset/teleport command.

The exact upstream source audit points to native logout cleanup:
`RaidJoinHelper.onPlayerDisconnect` invokes `RaidUtils.leaveRaid`; Raid Dens also
handles Cobblemon's server logout event. Its `ServerPlayerMixin` writes the saved
home position/dimension when saving a player in the raid dimension. The expected
solo-room outcome is cleanup and home return, not continuation of the old battle.
The fixture must observe this outcome rather than implement it.

Passive native login/logout events establish one disconnect and one new
connection of the same ordinary profile. Independent server observations retain
the active battle, the offline cleanup state, and at least 100 stable clean ticks
after reconnect. Required final state includes the original home, den UUID and
party; unlocked active den with zero clears; no live session, participant, join,
host, reward or close queue; no battle registry entry or region; removal of the
tracked original room Pokemon including the boss and sent-out party; unchanged
PC; one consumed entry key, four unused balls, zero pouches/uses/loot.

No gameplay state is repaired after initial setup. A native failure remains a
failure with its original diagnostics. This is one deliberate solo disconnect;
it does not certify abrupt network loss, multiple players, server restart,
every adventure node or another reentry raid.

## Evidence artifact

`Raid-Den-Keeper-Controls-test-evidence` consolidates unchanged prior bytes under
`prior-green/` and new observations under `reconnect-client/`. Original rendered
PNGs show the active battle, actual Disconnect control, disconnected menu,
post-reconnect original den, and inventory. Each records its actual run, commit,
candidate hash and independently observed server state. Offline server checks
have JSON/log evidence and **no in-game screenshot**; the disconnected-menu image
is not presented as proof of server cleanup. Nothing is retouched.

The batch excludes worlds, player storage, config dumps, credentials and upstream
mod archives/assets. `index.json`, `EVIDENCE.md` and `SHA256SUMS` distinguish
successful execution from partial evidence, and retain earlier candidate/run
scope. The unchanged 98% compact world-visibility gate stays in its original
passed evidence; it is neither altered nor rerun.
