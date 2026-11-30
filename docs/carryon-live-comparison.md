# Carry On: supplied custom binary and official test fixture

The current server log names `carryon-neoforge-1.21.1-2.2.6.13-player-stacking-portal-fix.jar` while its embedded mod version is `2.2.6`. The official NeoForge publication also reports mod version `2.2.6`, with filename `carryon-neoforge-1.21.1-2.2.6.13.jar`. Matching the embedded version alone does **not** establish identical bytes.

| Identity | Supplied custom binary | Official hosted fixture |
| --- | --- | --- |
| Filename | `carryon-neoforge-1.21.1-2.2.6.13-player-stacking-portal-fix.jar` | `carryon-neoforge-1.21.1-2.2.6.13.jar` |
| Bytes | 362,487 | 361,486 |
| SHA-256 | `18a976e8f23fa36db651a09234734b2d0c918fc401bfa449804d2b2d4a9ecf64` | `d4f9576b6593db9486a89d35c1d84c31ee89141d99dbae2aa470350ab53c4e09` |
| Embedded mod ID / version | `carryon` / `2.2.6` | `carryon` / `2.2.6` |
| Provenance | Previously supplied Library artifact with this exact filename, created 2026-10-04 09:29:34 UTC; downloaded read-only for static comparison | [CurseForge project 274259, file 8512888](https://www.curseforge.com/minecraft/mc-mods/carry-on/files/8512888), coordinate `curse.maven:carry-on-274259:8512888`; [official Modrinth version PV8oLZ1q](https://modrinth.com/mod/carry-on/version/PV8oLZ1q) |

The Library copy matches the filename shown by the supplied current log. No hash from the running server was supplied, so this does not independently establish that the running server's bytes equal that copy. The Library metadata did not identify the custom patch's original source commit or hosted build run, and targeted repository searches did not locate one. No custom third-party binary, original class bytes, signed download URL or live log is published in this repository.

## Static comparison

Comparing uncompressed archive entries against the official fixture found:

- Added: `tschipp/carryon/common/carry/StalePlayerCarryFix.class`.
- Changed: `tschipp/carryon/CarryOnCommon.class` and `tschipp/carryon/common/carry/PickupHandler.class`.
- Removed: none.
- All other entries, including `META-INF/MANIFEST.MF` and `META-INF/neoforge.mods.toml`, were byte-identical.

Read-only Java disassembly of the exact method used by Keeper's optional pickup guard found identical instructions and member references, with constant-pool indices normalized:

```text
tschipp.carryon.common.carry.PickupHandler.tryPickUpBlock
(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/Level;Ljava/util/function/BiFunction;)Z
```

The changed instructions in `PickupHandler` are in entity/player pickup: the call to `Player.ejectPassengers()` is replaced by stack-pop/no-op instructions. The block-pickup method above is unchanged. This supports the same target signature and early server guard for that supplied custom copy; it is a **static compatibility finding**, not a runtime result.

## Hosted test scope

Hosted integration uses the official, pinned Carry On fixture. Its real server block-pickup handler is exercised with a protected crystal and an ordinary chest control, with an observation point verifying that the protection guard returns before native copying begins. The evidence records the loaded fixture version, filename and hash.

The custom player-stacking/portal-fix binary is **not runtime-tested** in this batch. Neither this static comparison nor the official server-handler test proves client keybind behavior, player stacking, portal handling, or every interaction of the custom binary with the full live pack. No local build, mod execution or test was used for this comparison.
