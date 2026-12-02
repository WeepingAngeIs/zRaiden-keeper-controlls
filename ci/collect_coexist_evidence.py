"""Preserve the prior green batch and add only original no-addon/Carry On evidence."""
from __future__ import annotations

import argparse
from datetime import datetime, timezone
import json
import os
from pathlib import Path

from collect_live_evidence import BLOCKED, copy, digest, read, require, safe_files


ROOT = Path(__file__).resolve().parents[1]
ARTIFACT = "Raid-Den-Keeper-Controls-test-evidence"
CAPTURES = {
    "coexist-01-client-without-keeper.png", "coexist-02-operator-client-guidance.png", "coexist-03-ordinary-command-denied.png",
    "carry-01-ordinary-protected.png", "carry-02-operator-protected.png", "carry-03-native-exclusion.png",
    "carry-04-adventure-protected.png", "carry-05-ordinary-chest-open.png", "carry-06-native-chest-carried.png",
    "carry-07-native-chest-placed.png", "carry-08-preserved-chest-inventory.png",
}
ACTIONS = {"protected_ordinary", "protected_operator", "unprotected_native", "adventure", "chest_open", "chest_pickup", "chest_place", "placed_open"}
CLIENT_CHECKS = {"no_addon_client_join", "no_addon_operator_feedback", "no_addon_ordinary_permission_denied", "independent_server_completion"} | {"client_" + name for name in ACTIONS}
SERVER_CHECKS = {"exact_packaged_server", "no_addon_real_join", "no_addon_operator_command", "no_addon_ordinary_command"} | {"native_client_" + name for name in ACTIONS}
MODS = {"minecraft": "1.21.1", "neoforge": "21.1.249", "cobblemon": "1.8.4+1.21.1", "cobblemonraiddens": "0.14.2+1.21.1", "carryon": "2.2.6"}
CARRY_SHA = "d4f9576b6593db9486a89d35c1d84c31ee89141d99dbae2aa470350ab53c4e09"


def kind(relative):
    if any(part.startswith(".") or part.lower() in BLOCKED for part in relative.parts):
        return None
    if relative.parts[0] == "screenshots" and len(relative.parts) == 2 and relative.name in CAPTURES:
        return "original-in-game-screenshot"
    if relative.name in {"client-results.json", "client-progress.json", "server-results.json", "server-state.json", "fixture-source.json", "launch-result.json", "coexist-launches.json", "packaged-runtime-target.json"}:
        return "result"
    if relative.name.startswith("runtime-identity-") and relative.suffix == ".json":
        return "runtime-identity"
    if relative.name == "dependencies.sha256":
        return "dependency-checksums"
    if relative.name.endswith((".log", ".log.gz")):
        return "log"
    if "crash-reports" in relative.parts and relative.suffix == ".txt":
        return "crash-report"
    return None


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("prior", "new", "output"):
        parser.add_argument(f"--{name}", type=Path, required=True)
    args = parser.parse_args()
    require(os.environ.get("GITHUB_ACTIONS") == "true", "Evidence consolidation is hosted-only")
    current = {"repository": os.environ["GITHUB_REPOSITORY"], "run_id": os.environ["GITHUB_RUN_ID"], "commit": os.environ["GITHUB_SHA"]}
    current["run_url"] = f"https://github.com/{current['repository']}/actions/runs/{current['run_id']}"
    pins = read(ROOT / "ci/coexist-evidence-source.json")
    reuse_path = ROOT / "build/coexist-prior-reuse.json"
    reuse = read(reuse_path)
    require(reuse.get("verified") is True and reuse.get("original_files_unchanged") is True and reuse.get("current_run") == current,
            "The prior green batch was not independently verified for this continuation")
    prior, new, output = args.prior.resolve(), args.new.resolve(), args.output.resolve()
    require(all(source != output and source not in output.parents and output not in source.parents for source in (prior, new)), "Output must be separate")
    require(not output.exists() or not any(output.iterdir()), "Evidence output must be empty")
    output.mkdir(parents=True, exist_ok=True)
    files, warnings = [], []
    validated = {item["path"]: item for item in reuse["validated_files"]}
    for path, relative in safe_files(prior):
        original = validated.get(relative.as_posix())
        require(original and digest(path) == original["sha256"] and path.stat().st_size == original["bytes"], "Prior bytes changed after validation")
        files.append(copy(path, relative, "prior-green", output, "unchanged-prior-evidence"))
    require(len(files) == len(validated) == pins["prior_file_count"], "Prior evidence is incomplete")
    files.append(copy(reuse_path, Path("coexist-prior-reuse.json"), "provenance", output, "reuse-validation"))
    for path, relative in safe_files(new):
        category = kind(relative)
        if category:
            files.append(copy(path, relative, "coexist-client", output, category))

    def report(name, required=True):
        path = output / "coexist-client" / name
        if not path.is_file():
            if required:
                warnings.append(f"Missing {name}; no pass is inferred")
            return {}
        return read(path)

    client, server, launch = report("client-results.json"), report("server-results.json"), report("launch-result.json")
    progress = report("client-progress.json", False)
    identities = {}
    for side, value in (("client", client), ("server", server)):
        if value.get("passed") is not True or any(value.get(key) != current[key] for key in current):
            warnings.append(f"The {side} final result is incomplete, failed or has wrong provenance: {value.get('error', 'no complete result')}")
        identity = value.get("runtime_identity") or {}
        mods = identity.get("loaded_mods") or {}
        matched = identity.get("verified") is True and all(mods.get(key, {}).get("version") == version for key, version in MODS.items()) and mods.get("carryon", {}).get("sha256") == CARRY_SHA
        if side == "client":
            matched = matched and identity.get("keeper_absent") is True and "raidkeeper" not in mods and all(identity.get("absent_resources", {}).values()) and len(identity.get("absent_resources", {})) == 5 and identity.get("java", {}).get("matches_deployed_runtime") is True
        else:
            product = identity.get("packaged_jar") or {}
            matched = matched and all(product.get(key) == expected for key, expected in reuse["jar"].items()) and product.get("origin_matches_expected") is True and product.get("resources_verified") is True and product.get("tests_excluded") is True and identity.get("java", {}).get("matches_deployed_runtime") is True
        identities[side] = {"validated": bool(matched), "runtime_identity": identity}
        if not matched:
            warnings.append(f"Exact {side} runtime / product presence or absence was not established")
        expected = CLIENT_CHECKS if side == "client" else SERVER_CHECKS
        passed = {item.get("check") for item in value.get("checks", []) if item.get("status") == "passed"}
        if passed != expected:
            warnings.append(f"{side} checks differ; missing: {sorted(expected - passed)}")
    if launch.get("passed") is not True or launch.get("client_exit_code") != 0 or launch.get("server_exit_code") != 0 or launch.get("run_id") != current["run_id"] or launch.get("commit") != current["commit"]:
        warnings.append("Hosted launcher did not establish both clean exits with matching provenance")
    state = server.get("final_state") or {}
    player = state.get("player") or {}
    if not (state.get("server", {}).get("dedicated") is True and state.get("server", {}).get("has_fake_players") is False
            and player.get("real_channel") is True and player.get("settings_channel") is False and player.get("fake_player") is False
            and player.get("op_level2") is False and player.get("carrying") is False and player.get("carry_key_pressed") is False
            and client.get("server_connected") is True and client.get("integrated_server") is False and client.get("native_use_inputs") == 8):
        warnings.append("The complete real no-addon client / native input / ordinary-player final state is unestablished")
    if set(server.get("actions", {})) != ACTIONS or not all(value.get("passed") is True for value in server.get("actions", {}).values()):
        warnings.append("All eight native Carry On interaction results were not established")
    scenarios, seen = [], set()
    for scenario in (client if client.get("scenarios") else progress).get("scenarios", []):
        name = scenario.get("screenshot")
        matches = [item for item in files if item["source"] == "coexist-client" and item["kind"] == "original-in-game-screenshot" and Path(item["path"]).name == name]
        valid = (name in CAPTURES and name not in seen and len(matches) == 1 and matches[0]["bytes"] == scenario.get("bytes") and matches[0]["sha256"] == scenario.get("sha256") and scenario.get("client_connected") is True and scenario.get("client_product_present") is False and all(scenario.get(key) == value for key, value in current.items()))
        if valid:
            seen.add(name)
        else:
            warnings.append(f"Capture bytes or provenance could not be established: {name}")
        scenarios.append({**scenario, "path": matches[0]["path"] if len(matches) == 1 else None, "original_file_validated": valid, "tested_server_jar": reuse["jar"], "reused": False})
    if seen != CAPTURES:
        warnings.append(f"Original in-game captures missing: {sorted(CAPTURES - seen)}")
    conclusion = os.environ.get("KEEPER_COEXIST_JOB_CONCLUSION", "unknown")
    if conclusion != "success":
        warnings.append(f"New client workflow job concluded {conclusion}")
    complete = not warnings
    limits = [
        "No live or archived raid preset is used by this new fixture. It starts with only enable_spawning=false/can_break=true, native defaults elsewhere, and named disposable setup changes. The actual current Unyielding preset/datapacks remain unverified and untouched.",
        "The client intentionally has no Keeper addon; the server loads the exact reused beta.2 archive. An ordinary-player negative control uses the same actual connection after native OP revocation, not a simulated/FakePlayer call.",
        "The exact official Carry On 2.2.6 archive is tested. The separately observed custom player-stacking/portal-fix live archive is not imported, published or runtime-certified. Player stacking, entity carrying, portals and arbitrary movement mods are outside this new block-interaction scope.",
        "Ordinary and adventure-marked inactive native crystals are deterministic movement fixtures. Active raid-session movement and a complete raid lifecycle with Keeper absent on the client are not new test claims; the prior genuine connected raid lifecycle remains separately attributed to its original client-with-Keeper run.",
        "Optional dimensions and OPAC are not present in this new connected fixture. Their existing green headless evidence is retained unchanged with logs/results and no screenshots.",
        "Original screenshots are actual rendered frames, not generated illustrations. Hashes/provenance identify each capture; server logs/results establish guard entry, NBT and absence/no-duplication facts that a screenshot alone cannot prove.",
    ]
    index = {"schema_version": 5, "artifact_name": ARTIFACT, "generated_at_utc": datetime.now(timezone.utc).isoformat(), "current_run": current,
             "coexist_job_conclusion": conclusion, "coexist_complete": complete, "jar": {**reuse["jar"], "original_build": reuse["original_build"]},
             "prior": {"preserved_byte_for_byte": True, "file_count": len(validated), "source": pins, "index": "prior-green/index.json", "headless_screenshot_status": "No screenshots; original logs/results preserved", "original_connected_screenshots": 14, "original_disconnected_layout_screenshots": 9},
             "coexist": {"identities": identities, "client_checks": client.get("checks", []), "server_checks": server.get("checks", []), "actions": server.get("actions", {}), "screenshots": scenarios, "client_report": "coexist-client/client-results.json", "server_report": "coexist-client/server-results.json", "launch_report": "coexist-client/launch-result.json"},
             "limitations": limits, "warnings": warnings, "files": files}
    (output / "index.json").write_text(json.dumps(index, indent=2) + "\n")
    lines = [f"# {ARTIFACT}", "", "## No-addon client and Carry On continuation", "", f"Run: {current['run_url']}", "", f"Fixture commit: `{current['commit']}`. Job **{conclusion}**; complete independently validated evidence: **{complete}**.", "",
             "Only the missing native client interactions were executed. The original beta.2 JAR was reused on the server; the real rendered client has no Keeper JAR/classes/resources/channels. No previous headless, settings round-trip, raid lifecycle or visual demo job was rerun.", "",
             "## Exact candidate", "", f"`{reuse['jar']['filename']}` — {reuse['jar']['bytes']:,} bytes.", "", f"SHA-256: `{reuse['jar']['sha256']}`.", "", f"Original build: {reuse['original_build']['run_url']} at `{reuse['original_build']['commit']}`.", "",
             "## Exact runtime", "", "Both actual JVMs: Minecraft 1.21.1, NeoForge 21.1.249, Temurin 21.0.13.1+2-LTS, Cobblemon 1.8.4+1.21.1, Raid Dens 0.14.2+1.21.1, official Carry On 2.2.6. Successful identity assertions and full mod hashes are in index.json and original reports; absent/failed assertions are listed below.", "",
             "## Original new in-game captures", "", "All captures below belong to the new run/commit above. The exact candidate is installed on the disposable server only. Each unedited PNG is accompanied by scope, SHA-256, bytes, dimensions and independent contemporaneous server observations.", "",
             "| Original PNG | Actual scenario | Bytes/provenance verified |", "| --- | --- | --- |"]
    for scenario in scenarios:
        label = f"[{scenario['screenshot']}]({scenario['path']})" if scenario["path"] else str(scenario.get("screenshot"))
        scope = str(scenario.get("scope", "")).replace("|", "\\|").replace("\n", " ")
        lines.append(f"| {label} | {scope} | {scenario['original_file_validated']} |")
    if not scenarios:
        lines += ["", "No new in-game screenshot was captured. Available logs are not screenshot evidence."]
    for side in ("client", "server"):
        lines += ["", f"## {side.capitalize()} observations", "", "| Check | Result | Scope |", "| --- | --- | --- |"]
        for item in (client if side == "client" else server).get("checks", []):
            scope = item.get("scope", "").replace("|", "\\|").replace("\n", " ")
            lines.append(f"| {item.get('check')} | {item.get('status')} | {scope} |")
    lines += ["", "## Prior evidence reused unchanged", "", f"Source: {pins['run_url']} at `{pins['commit']}`; all {pins['prior_file_count']} original files preserved byte for byte.", "",
              "[Prior connected evidence](prior-green/EVIDENCE.md) contains the completed operator screen/permission round trip and genuine client raid lifecycle with its 14 original in-game captures. Its nested prior-green folder preserves the earlier 22 unit, 46 base, four restart and 58 optional-world passes and the nine separately labeled disconnected visual-demo captures. Headless checks have logs/results and **no screenshot**. Original run/commit/JAR labels remain intact.", "",
              "## Limits and remaining gaps", ""]
    lines += [f"- {line}" for line in limits]
    if warnings:
        lines += ["", "## Incomplete or failed evidence", ""] + [f"- {warning}" for warning in warnings]
    lines += ["", "SHA256SUMS covers every bundled file except itself. Only allowlisted original evidence is copied; no player saves, game worlds, private/custom binary, account files, secrets or asset archives are included.", ""]
    (output / "EVIDENCE.md").write_text("\n".join(lines))
    sums = [f"{digest(path)}  {relative.as_posix()}" for path, relative in safe_files(output)]
    (output / "SHA256SUMS").write_text("\n".join(sorted(sums)) + "\n")
    print(json.dumps({"artifact": ARTIFACT, "coexist_complete": complete, "prior_files_preserved": len(validated), "new_original_screenshots": len(scenarios), "warnings": warnings}, indent=2))


if __name__ == "__main__":
    main()
