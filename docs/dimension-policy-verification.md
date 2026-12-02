# Exact beta.3 natural dimension-policy boundary

## Reconciliation

The canonical evidence in run 46975429196 closes beta.3 reconnect cleanup and
preserves the compact tooltip pass from 46969521642. Neither runs natural
generation. Original beta.3 UI run 46940652663 proves dimension-setting Save and
Reload, while generation stays disabled. Earlier direct-feature and fresh-chunk
generation reports identify the beta.2 archive, SHA-256
`8abc674711bde9e23cfa30077f96070dddbf9dd840705400fd209f3fb0f76a4b`.
The product comparison shows unchanged gameplay entries, but those old reports
are not relabeled as exact beta.3 runtime evidence.

This continuation therefore closes only one missing packaged generation case.
It reuses all 449 files from the latest canonical batch without replaying the
compact, reconnect, headless matrix, permission, raid or Carry On tests.

## Unchanged candidate and approved fixture

`Raid-Den-Keeper-Controls-1.21.1-neoforge-0.1.0-beta.3.jar`, 104857 bytes,
SHA-256 `0a2ec9f7a4bf14d3b3d1490f2bdfe3850a13097bfa99e53d11ed5f35745813c1`.
Original product commit `43397b5e61bb79fec4aad804d716f1c065d1527d`, build
46940652663, delivery artifact 15639792205. The JAR is reused, not rebuilt.

The existing GameTest source set loads that archive and proves its loaded class
origins/resources. Only test fixtures compile on standard free `ubuntu-24.04`
GitHub-hosted Actions. Minecraft 1.21.1, NeoForge 21.1.249, Java 21 / Temurin
21.0.13.1+2-LTS, Cobblemon 1.8.4+1.21.1 and Raid Dens 0.14.2+1.21.1 remain pinned.
Other approved base dependencies are unchanged. No optional-world flag is used.

The already-supported `raidkeeper_tests:noise_probe` dimension retains vanilla
Overworld noise/biomes and the native Raid Dens biome attachments. This is a
synthetic dimension, not a new product dimension, actual Overworld, End, Aether
or Eternal Starlight parity. No second generator is registered.

## One allow/deny boundary, with a positive control

The fresh disposable game folder is seeded only from the inline synthetic
controls in `ci/dimension_fixture.py`. No archived or private pack preset is read.
The production Keeper apply path enables generation in both modes, retains
unrelated controls/weights and changes only this namespaced dimension's rate:

1. **Rate 1:** request native FULL chunks in a previously absent region. Require
   at least one real native crystal block entity within the bounded 64-chunk
   search. This is the positive control.
2. **Rate 0:** request 16 fresh FULL chunks in another previously absent region
   of the same dimension. Require zero crystals and nonzero actual native feature
   calls that meet every prerequisite before the dimension check, then return
   false without reaching the upstream random-rate check.

The existing read-only native terrain admission and unloaded-footprint checks
precede both modes. Test-only passive feature observers record entry, reaching
the first `getRandom` invocation, and native return. They neither call RNG nor
place blocks, change results, alter biome attachments or supply a second
generation path. No direct `Feature.place` or `PlacedFeature.place` call is used
by this phase. Real positive-control den block entities must remain after the
policy changes, distinguishing future generation from existing dens.

The report must contain exactly nine scoped checks; other matrix branches are
not executed. Only a completed hosted report and collector establish success.

## Evidence scope

This is **headless** and has **no new screenshot**. Original logs, runtime
identities, per-attempt native observations and synthetic input provenance are
consolidated into `Raid-Den-Keeper-Controls-test-evidence` alongside all unchanged
prior files. Previous rendered screenshots retain their original run, candidate
and scenario; they are not proof of this new headless case. No separate visual
demo is launched.

The check does not establish live/private preset correctness, natural density,
all dimension policies, optional-world generation, Carry On parity, claims,
restart or UI behavior. Worlds, player data, secrets, configuration dumps and
upstream JAR/assets are excluded from the evidence artifact. No TEST/live/PC
changes, installation, merge or release is performed.
