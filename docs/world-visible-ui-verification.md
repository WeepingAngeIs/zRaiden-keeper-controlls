# Keeper administration UI: world visibility

## Observed two-scale result and focused follow-up

[Run 46940652663](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46940652663)
built and ran commit `43397b5e61bb79fec4aad804d716f1c065d1527d`.
The real client/server job passed all 12 client and 9 server checks, with 13
original captures. Its beta.3 JAR is 104,857 bytes, SHA-256
`0a2ec9f7a4bf14d3b3d1490f2bdfe3850a13097bfa99e53d11ed5f35745813c1`.
Fifty-four non-screen archive entries are byte-identical to beta.2. Only the
screen class family and metadata version differ.

The evidence job failed one visual comparison: a native tier-help hover
tooltip extends into the compact scrolled frame's left comparison strip.
The other eight world-margin comparisons matched exactly. All original
captures, including that tooltip, the failed index and the passing runtime
results are retained without editing or relabeling the original run green.

The follow-up workflow downloads that exact existing JAR and compiles only
fixture code. It opens the compact native form, scrolls to the last tier,
moves the actual GLFW pointer outside the panel, and captures that view and
its own unoccluded world reference. It does not repeat Save, Reload, de-op,
normal-scale or gameplay scenarios. It neither suppresses tooltips nor changes
the product. The PNG analysis reuses the original geometry and >=98% within
3 RGB comparison threshold unchanged. These two new captures have their own
run/commit provenance in the final consolidated artifact.

The source contract is `ci/ui-compact-source.json`. The final collector keeps
all 327 previous files byte-identical under `original-ui`, including the
earlier 289-file gameplay batch. No product JAR is rebuilt or uploaded again.

## Audit and scope

The beta.2 administration screen did not meet the new world-visibility request.
Its connected original `live-01-operator-open.png` from
[run 46811853236](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46811853236)
(`fbf85401a553fc10bd70768f10bdaf481aa1de07`) shows a nearly full-viewport panel.
At 960x600, GUI scale 2, the old panel occupies 920x574 pixels and vanilla's
background blur also obscures the narrow margins. The original is retained
inside the unchanged prior evidence, not regenerated.

The adventure/battle controls belong to Raid Dens/Cobblemon. Their compact
native overlays are unchanged; their actual normal-defeat and voluntary-exit
evidence remains in the
[latest prior batch](https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46934184397).
That batch contains 289 original files at
`721b53ea9c751761c668e69ff3705b5c432b2ec0` and is pinned in
`ci/ui-evidence-source.json`.

## Narrow product change

Beta.3 changes only `KeeperSettingsScreen` and the product version:

- A centered panel has a 420-GUI-pixel width cap and generous world margins.
  Its height is bounded relative to the viewport, with scrolling for the body.
- While connected to a world, Keeper skips vanilla's full-screen blur/dim
  background. A local translucent dark panel preserves text contrast.
- Header, body, status, footer and tooltip coordinates follow the panel.
  Narrow toggle widths preserve label room at compact scales. Long subtitles
  truncate within the panel and expose their full text by tooltip.
- Draft validation, permission checks, Save/Reload/Close semantics, native
  generation, raids, reward behavior, integrations and preset bytes are not edited.

The hosted product gate compares beta.3 with the exact previous 104,618-byte
beta.2 archive (SHA-256
`8abc674711bde9e23cfa30077f96070dddbf9dd840705400fd209f3fb0f76a4b`).
Only the screen class family and version field may differ; every other archive
entry must be byte-identical. The old game results retain their original
beta.2 identity and are not described as new beta.3 executions.

## Hosted acceptance path

Only standard `ubuntu-24.04` GitHub-hosted Actions builds and executes this
fixture. Both the dedicated server and rendered client load the exact newly
built product archive, with main source-output directories excluded. The
runtime probe checks Minecraft 1.21.1, NeoForge 21.1.249, Temurin
21.0.13.1+2-LTS, Cobblemon 1.8.4+1.21.1, Raid Dens 0.14.2+1.21.1 and the approved
official Carry On 2.2.6 archive.

The fresh loopback fixture supplies only a static native-block landmark scene,
synthetic player identity and initial OP role. It imports no current or archived
pack preset. Natural generation and ordinary den breaking start disabled; other
native rules retain the same approved disposable defaults.

At **1280x720 / GUI scale 2**, then **960x720 / GUI scale 3**, the actual client:

1. Captures the connected world, enters `/raidkeeper` in native chat and waits
   for the real server snapshot. It does not construct a synthetic settings form.
2. Records panel bounds, visible-control bounds/non-overlap and zero calls to
   vanilla's full-screen background. The render observer never cancels a pass.
3. Uses native wheel and Page Down inputs to reach the last tier row while the
   footer remains visible, then types a fresh End rate with normal input.
4. Clicks Save and verifies a native server acknowledgement, changed revision
   and file hash, with untouched flags, other dimensions and weights preserved.
5. Types a different unsaved draft, clicks Reload, and verifies the saved values
   return without a server-file change. Close returns to the real world.
6. At compact scale, the original form is retained through native de-op; a real
   Save must produce configuration-free permission feedback, preserve the draft
   and leave the server settings unchanged.

Thirteen original PNGs cover both world references, open panels, lower rows,
Save/Reload results, Close and compact permission feedback. The collector also
compares the exposed left/right world strips against each same-size original
world reference. At least 98% of sampled pixels must match within 3 RGB units
per channel. The strips exclude HUD/toast areas and the local panel; this is a
bounded visibility check, not an image rewrite or a substitute for visual review.

## Evidence boundaries

The named canonical artifact remains `Raid-Den-Keeper-Controls-test-evidence`.
It retains all 289 previous files byte for byte, current originals and logs,
exact run/commit/JAR identity, the production-entry comparison and checksums.
The new JAR has one delivery artifact with its filename, size and SHA-256.
An actual pass must come from hosted results, not this specification.

No passing gameplay, generation, restart, voluntary-exit or normal-defeat case
is rerun. A reconnect/cleanup case is deferred because this audit required the
UI fix first. The active Unyielding preset and private custom Carry On remain
unverified and untouched. No TEST/live/PC use, local build, installation, paid
runner, new private input, merge or release is involved. Saved worlds, real
player data, secrets and upstream asset archives are excluded from delivery.
