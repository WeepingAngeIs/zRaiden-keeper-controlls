"""Consolidate unchanged prior evidence and original connected-client observations.

This does not launch Minecraft or rerun any test. It preserves source bytes and
keeps old headless/disconnected capture provenance distinct from this live run.
"""
from __future__ import annotations

import argparse
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import shutil


ROOT = Path(__file__).resolve().parents[1]
ARTIFACT = "Raid-Den-Keeper-Controls-test-evidence"
BLOCKED = {"world", "worlds", "saves", "playerdata", "advancements", "stats", "region", "poi",
           "entities", "config", "configs", "accounts", "auth", "credentials", "session", "sessions", "secrets", "tokens"}
RESULTS = {"client-results.json", "client-progress.json", "server-results.json", "server-state.json",
           "fixture-source.json", "launch-result.json", "live-launches.json", "packaged-runtime-target.json"}
CAPTURES = {
    "live-01-operator-open.png", "live-02-operator-saved.png", "live-03-operator-reloaded.png",
    "live-04-ordinary-save-denied.png", "live-05-ordinary-reload-denied.png", "live-06-ordinary-command-denied.png",
    "raid-01-native-den-before-host.png", "raid-02-native-host-and-teleport.png", "raid-03-native-battle-actions.png",
    "raid-04-native-thunderbolt-selection.png", "raid-05-native-victory-reward-prompt.png",
    "raid-06-native-issued-reward-inventory.png", "raid-07-native-return-to-den.png", "raid-08-native-pouch-loot-inventory.png",
}
REQUIRED_CHECKS = {
    "real_rendered_client_join", "settings_sequence_completed", "server_independent_completion",
    "live_settings_operator_open", "live_settings_save_roundtrip", "live_settings_reload_roundtrip",
    "live_settings_nonop_save_denied", "live_settings_nonop_reload_denied", "live_settings_nonop_command_denied",
    "connected_native_raid_host", "connected_native_battle_transport", "connected_native_battle_action",
    "connected_native_raid_victory", "connected_native_catch_reward", "connected_native_raid_return",
    "connected_native_pouch_loot", "connected_native_raid_cleanup",
}
EXPECTED_MODS = {"minecraft": "1.21.1", "neoforge": "21.1.249", "cobblemon": "1.8.4+1.21.1",
                 "cobblemonraiddens": "0.14.2+1.21.1", "carryon": "2.2.6", "raidkeeper": "0.1.0-beta.2"}
CARRY_SHA = "d4f9576b6593db9486a89d35c1d84c31ee89141d99dbae2aa470350ab53c4e09"


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def read(path):
    value = json.loads(path.read_text(encoding="utf-8"))
    require(isinstance(value, dict), f"Expected an object: {path.name}")
    return value


def safe_files(source):
    if not source.is_dir():
        return
    for folder, directories, names in os.walk(source, followlinks=False):
        for name in directories + names:
            path = Path(folder) / name
            require(not path.is_symlink(), "Evidence must not contain symbolic links")
            require(not any(char in name for char in "\r\n\\"), "Unsafe evidence filename")
        directories.sort()
        for name in sorted(names):
            path = Path(folder) / name
            if path.is_file():
                yield path, path.relative_to(source)


def copy(path, relative, label, output, kind):
    target = output / label / relative
    target.parent.mkdir(parents=True, exist_ok=True)
    expected = digest(path)
    shutil.copyfile(path, target)
    require(digest(target) == expected, f"Evidence bytes changed while copying {relative}")
    return {"path": target.relative_to(output).as_posix(), "source": label, "kind": kind,
            "bytes": target.stat().st_size, "sha256": expected}


def live_kind(relative):
    if any(part.startswith(".") or part.lower() in BLOCKED for part in relative.parts):
        return None
    if relative.name in RESULTS:
        return "result"
    if relative.name.startswith("runtime-identity-") and relative.suffix == ".json":
        return "runtime-identity"
    if relative.name == "dependencies.sha256":
        return "dependency-checksums"
    if relative.parts[0] == "screenshots" and relative.name in CAPTURES and len(relative.parts) == 2:
        return "screenshot"
    if relative.name.endswith((".log", ".log.gz")):
        return "log"
    if "crash-reports" in relative.parts and relative.suffix == ".txt":
        return "crash-report"
    return None


def cell(value):
    return str(value).replace("|", "\\|").replace("\n", " ").replace("\r", " ")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("prior", "live", "delivery", "output"):
        parser.add_argument(f"--{name}", type=Path, required=True)
    args = parser.parse_args()
    require(os.environ.get("GITHUB_ACTIONS") == "true", "Evidence consolidation is hosted-only")
    current = {"repository": os.environ["GITHUB_REPOSITORY"], "run_id": os.environ["GITHUB_RUN_ID"],
               "commit": os.environ["GITHUB_SHA"]}
    current["run_url"] = f"https://github.com/{current['repository']}/actions/runs/{current['run_id']}"
    pins = read(ROOT / "ci/live-evidence-source.json")
    reuse_path = ROOT / "build/prior-evidence-reuse.json"
    reuse = read(reuse_path)
    require(reuse.get("verified") is True and reuse.get("original_files_unchanged") is True,
            "Prior evidence was not independently validated")
    require(reuse.get("current_run") == current, "Reuse validation belongs to a different continuation")
    require(reuse.get("jar") == pins["jar"], "Reuse validation selected a different product")
    prior, live, delivery, output = (getattr(args, key).resolve() for key in ("prior", "live", "delivery", "output"))
    require(all(source != output and source not in output.parents and output not in source.parents
                for source in (prior, live, delivery)), "Evidence output must be separate from its inputs")
    require(not output.exists() or (output.is_dir() and not any(output.iterdir())), "Evidence output must be new or empty")
    jar = delivery / pins["jar"]["filename"]
    require(jar.is_file() and not jar.is_symlink() and digest(jar) == pins["jar"]["sha256"]
            and jar.stat().st_size == pins["jar"]["bytes"], "Delivery JAR identity changed")
    require(digest(prior / "index.json") == pins["prior_index_sha256"]
            and digest(prior / "SHA256SUMS") == pins["prior_checksums_sha256"], "Prior canonical index or manifest changed")
    output.mkdir(parents=True, exist_ok=True)
    warnings, files = [], []
    # The planner has already validated every original file against the pinned
    # original manifest. Copy all of those original bytes including its index.
    validated = {item["path"]: item for item in reuse["validated_files"]}
    for path, relative in safe_files(prior):
        key = relative.as_posix()
        require(key in validated, f"Prior evidence contains an unvalidated file: {key}")
        require(digest(path) == validated[key]["sha256"] and path.stat().st_size == validated[key]["bytes"],
                f"Prior evidence changed after validation: {key}")
        files.append(copy(path, relative, "prior-green", output, "unchanged-prior-evidence"))
    require(len([item for item in files if item["source"] == "prior-green"]) == len(validated),
            "Validated prior evidence files are missing")
    files.append(copy(reuse_path, Path("prior-evidence-reuse.json"), "provenance", output, "reuse-validation"))
    for path, relative in safe_files(live):
        kind = live_kind(relative)
        if kind:
            files.append(copy(path, relative, "connected-client", output, kind))

    def observation(name, required=True):
        matches = [item for item in files if item["source"] == "connected-client" and Path(item["path"]).name == name]
        if len(matches) != 1:
            if required:
                warnings.append(f"Expected one {name}; found {len(matches)}.")
            return {}, None
        try:
            return read(output / matches[0]["path"]), matches[0]["path"]
        except (OSError, ValueError, RuntimeError) as failure:
            warnings.append(f"Cannot read {name}: {failure}")
            return {}, matches[0]["path"]

    client, client_path = observation("client-results.json")
    server, server_path = observation("server-results.json")
    launch, launch_path = observation("launch-result.json")
    progress, progress_path = observation("client-progress.json", False)
    final_state = server.get("final_state", {})
    report = client if client.get("scenarios") else progress
    for name, value in (("client", client), ("server", server)):
        if not value:
            continue
        if any(value.get(key) != current[key] for key in current):
            warnings.append(f"The {name} report has a different run or commit.")
        if value.get("passed") is not True:
            warnings.append(f"The {name} did not complete successfully: {value.get('error', 'no successful final result')}")
    if launch.get("passed") is not True:
        warnings.append(f"The connected launcher did not complete successfully: {launch.get('error', 'missing result')}")
    if launch and (str(launch.get("run_id")) != current["run_id"] or launch.get("commit") != current["commit"]):
        warnings.append("The launcher report has different provenance.")

    identities = {}
    for name, value in (("client", client), ("server", server)):
        identity = value.get("runtime_identity") or {}
        product = identity.get("packaged_jar") or {}
        mods = identity.get("loaded_mods") or {}
        matches = (identity.get("verified") is True
                   and all(product.get(key) == pins["jar"][key] for key in ("filename", "bytes", "sha256"))
                   and product.get("origin_matches_expected") is True
                   and product.get("resources_verified") is True and product.get("tests_excluded") is True
                   and all(mods.get(key, {}).get("version") == version for key, version in EXPECTED_MODS.items())
                   and mods.get("carryon", {}).get("sha256") == CARRY_SHA
                   and identity.get("java", {}).get("matches_deployed_runtime") is True)
        identities[name] = {"validated": matches, "runtime_identity": identity}
        if not matches:
            warnings.append(f"The {name} did not establish the exact product/class/resource/dependency/JVM identity.")
    checks = client.get("checks", [])
    passed_checks = {item.get("check") for item in checks if item.get("status") == "passed"}
    missing_checks = sorted(REQUIRED_CHECKS - passed_checks)
    if missing_checks:
        warnings.append("Missing connected checks: " + ", ".join(missing_checks))
    actual_connection = (client.get("world_opened") is True and client.get("server_connected") is True
                         and client.get("integrated_server") is False and client.get("synthetic_settings") is False
                         and final_state.get("server", {}).get("dedicated") is True
                         and final_state.get("server", {}).get("has_fake_players") is False
                         and final_state.get("player", {}).get("fake_player") is False
                         and final_state.get("player", {}).get("real_channel") is True)
    if not actual_connection:
        warnings.append("The complete real-client/dedicated-server connection requirements are not established.")
    if final_state.get("raid", {}).get("completed") is not True:
        warnings.append("The genuine connected native raid lifecycle did not establish all completion observations.")
    if server.get("allowed_permission_checks", 0) < 2 or server.get("denied_permission_checks", 0) < 2:
        warnings.append("Both authorized and denied production permission checks were not established.")

    scenarios, seen = [], set()
    for scenario in report.get("scenarios", []):
        name = scenario.get("screenshot")
        matches = [item for item in files if item["source"] == "connected-client"
                   and item["kind"] == "screenshot" and Path(item["path"]).name == name]
        valid = (name in CAPTURES and name not in seen and len(matches) == 1
                 and matches[0]["sha256"] == scenario.get("sha256") and matches[0]["bytes"] == scenario.get("bytes")
                 and scenario.get("client_connected") is True)
        if not valid:
            warnings.append(f"Original connected PNG is absent or inconsistent: {name}")
        else:
            seen.add(name)
        scenarios.append({**scenario, "original_file_validated": valid,
                          "path": matches[0]["path"] if len(matches) == 1 else None,
                          "capture": current, "tested_jar": pins["jar"], "reused": False})
    if seen != CAPTURES:
        warnings.append("Missing original connected captures: " + ", ".join(sorted(CAPTURES - seen)))
    conclusion = os.environ.get("KEEPER_LIVE_JOB_CONCLUSION", "unknown")
    if conclusion != "success":
        warnings.append(f"The connected-client workflow job concluded {conclusion}.")
    complete = (not warnings and client.get("passed") is True and server.get("passed") is True
                and launch.get("passed") is True and conclusion == "success")
    limitations = [
        "The active Unyielding raid config/datapacks remain unverified. Both new game directories use only the explicitly identified archived 1.0.14 reference; no active server settings are read or changed.",
        "The ordinary-player negative control is the same actual connection after native OP revocation, including attempts from the previously opened form; it is not a second login account.",
        "Screen Reload refreshes the authoritative snapshot and discards the draft. It does not perform Minecraft /reload or a restart; prior green restart evidence is reused.",
        "The native Magikarp den and strong ordinary Pikachu party are deterministic disposable setup. This lifecycle does not sample pack balance or natural generation; prior passing generation/protection checks remain separately attributed.",
        "The new connected fixture loads the official verified Carry On 2.2.6 archive. It does not execute the separately observed custom live Carry On binary.",
        "Optional dimensions and Open Parties and Claims are not loaded in this connected run. Their prior successful headless evidence is reused with its original provenance.",
    ]
    index = {"schema_version": 4, "artifact_name": ARTIFACT, "generated_at_utc": datetime.now(timezone.utc).isoformat(),
             "current_run": current, "connected_job_conclusion": conclusion, "connected_complete": complete,
             "jar": {**pins["jar"], "original_build": pins["original_build"], "source_artifact": pins["artifacts"]["delivery"]},
             "prior": {"preserved_byte_for_byte": True, "path": "prior-green/index.json", "reuse": reuse,
                       "headless_screenshot_status": "No screenshots; original logs/results are retained.",
                       "disconnected_capture_scope": "Nine original rendered synthetic settings layouts, no world or server connection; not proof of the connected scenarios."},
             "connected": {"client_report": client_path, "server_report": server_path, "launch_report": launch_path,
                           "partial_report": progress_path, "identities": identities, "actual_connection_established": actual_connection,
                           "client_checks": checks, "server_checks": server.get("checks", []),
                           "raid": final_state.get("raid", {}), "screenshots": scenarios},
             "limitations": limitations, "warnings": warnings, "files": files}
    (output / "index.json").write_text(json.dumps(index, indent=2) + "\n", encoding="utf-8")
    lines = [f"# {ARTIFACT}", "", "## Connected-client continuation", "",
             f"Run: {current['run_url']}  ", f"Fixture commit: `{current['commit']}`  ",
             f"Job conclusion: **{conclusion}**; complete validated connected evidence: **{complete}**.", "",
             "The actual rendered client and dedicated server use the unchanged previously built production JAR. Only fixture code was compiled for this continuation. Missing or failed observations are not passes.", "",
             "## Exact tested JAR", "", f"`{pins['jar']['filename']}` — {pins['jar']['bytes']:,} bytes.  ",
             f"SHA-256: `{pins['jar']['sha256']}`  ",
             f"Original build: {pins['original_build']['run_url']} at `{pins['original_build']['commit']}`.", "",
             "| Runtime | Client established | Server established |", "| --- | --- | --- |"]
    for mod, expected in EXPECTED_MODS.items():
        values = [identities[side]["runtime_identity"].get("loaded_mods", {}).get(mod, {}).get("version", "unestablished") for side in ("client", "server")]
        lines.append(f"| {mod} (target {expected}) | {cell(values[0])} | {cell(values[1])} |")
    for side in ("client", "server"):
        java = identities[side]["runtime_identity"].get("java", {})
        lines += ["", f"{side.capitalize()} JVM: `{cell(java.get('runtime_version', 'unestablished'))}`; full runtime identity validated: **{identities[side]['validated']}**."]
    lines += ["", "## Original connected in-game screenshots", "",
              "Every linked PNG is an unedited capture from the real connected client in the continuation run above, using the exact JAR above. Each record includes its capture scope, byte count, SHA-256, framebuffer and observed server state in index.json.", "",
              "| Original capture | Actual scope | Bytes verified |", "| --- | --- | --- |"]
    for scenario in scenarios:
        link = f"[{scenario['screenshot']}]({scenario['path']})" if scenario["path"] else cell(scenario.get("screenshot"))
        lines.append(f"| {link} | {cell(scenario.get('scope'))} | {scenario['original_file_validated']} |")
    if not scenarios:
        lines += ["", "No connected screenshot was captured. Available diagnostics do not substitute for an in-game screenshot."]
    for title, records in (("Connected client checks", checks), ("Independent dedicated-server checks", server.get("checks", []))):
        lines += ["", f"## {title}", "", "| Check | Result | Actual scope |", "| --- | --- | --- |"]
        for check in records:
            lines.append(f"| {cell(check.get('check'))} | {cell(check.get('status'))} | {cell(check.get('scope'))} |")
    lines += ["", "## Prior green evidence reused without rerunning", "",
              f"Canonical source: {pins['run_url']} at `{pins['commit']}`. [Original full evidence](prior-green/EVIDENCE.md), [original index](prior-green/index.json), and [current reuse validation](provenance/prior-evidence-reuse.json).", "",
              "The original bytes and original run/commit labels are preserved. The 22 unit tests, base 46 passes/3 optional skips, four restart passes, and 58 optional-world passes were not executed again. Those headless checks have **logs/results and no screenshots**.", "",
              f"The nine old disconnected layout screenshots retain their original {pins['original_capture']['run_url']} / `{pins['original_capture']['commit']}` provenance. They are a separate synthetic visual demo, not proof of the new connected tests.", "",
              "## Scope and remaining gaps", ""]
    lines += [f"- {item}" for item in limitations]
    if warnings:
        lines += ["", "## Failed or missing evidence", ""] + [f"- {cell(item)}" for item in warnings]
    lines += ["", "## File integrity", "",
              "SHA256SUMS covers all bundled files except itself. index.json identifies every copied file and each original screenshot. Only allowlisted diagnostics and original captures are included; game worlds, player saves, account files, configuration directories and asset archives are excluded.", ""]
    (output / "EVIDENCE.md").write_text("\n".join(lines), encoding="utf-8")
    manifest = [f"{digest(path)}  {relative.as_posix()}" for path, relative in safe_files(output)]
    (output / "SHA256SUMS").write_text("\n".join(sorted(manifest)) + "\n", encoding="utf-8")
    print(json.dumps({"artifact": ARTIFACT, "connected_complete": complete, "original_connected_captures": len(scenarios),
                      "prior_preserved": True, "warnings": warnings}, indent=2))


if __name__ == "__main__":
    main()
