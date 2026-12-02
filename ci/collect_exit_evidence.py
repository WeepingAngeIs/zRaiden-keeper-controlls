"""Consolidate one new native failure path with byte-identical previous evidence."""
from __future__ import annotations
import argparse
from datetime import datetime, timezone
import json
import os
from pathlib import Path
from collect_live_evidence import BLOCKED, copy, digest, read, require, safe_files
from collect_adventure_evidence import ARTIFACT, MODS, kind
from collect_adventure_continuation import HASHES

ROOT = Path(__file__).resolve().parents[1]
CAPTURES = {"exit-01-native-den-two-keys.png", "exit-04-resolved-turn.png"} | {
    f"exit-{number}-visit-{visit}-{suffix}.png"
    for visit in (1, 2) for number, suffix in (("02", "choice"), ("03", "active-battle"),
                                               ("05", "leave-control"), ("06", "return"), ("07", "no-reward"))}
CLIENT_CHECKS = {"real_turn_before_exit", "same_den_native_reentry", "clean_return_1", "clean_return_2",
                 "no_duplicate_reward_or_stale_lock", "independent_server_completion"}
SERVER_CHECKS = {"exact_runtime", "real_no_addon_connection", "active_battle_exit_and_reentry"}
CLEAN_FLAGS = {"returned_to_original_home", "original_party_restored", "pc_unchanged", "session_absent",
              "participant_and_join_queue_absent", "host_request_absent", "reward_queue_absent", "native_close_queue_consumed",
              "battle_registry_clear", "region_removed", "boss_entity_removed", "same_den_uuid", "den_unlocked",
              "den_active_zero_clears", "inventory_exact", "no_reward_ever_observed", "ordinary_player", "native_session_failed"}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("prior", "new", "output"):
        parser.add_argument("--" + name, type=Path, required=True)
    args = parser.parse_args()
    require(os.environ.get("GITHUB_ACTIONS") == "true", "Consolidation is hosted-only")
    current = {"repository": os.environ["GITHUB_REPOSITORY"], "run_id": os.environ["GITHUB_RUN_ID"], "commit": os.environ["GITHUB_SHA"]}
    current["run_url"] = f"https://github.com/{current['repository']}/actions/runs/{current['run_id']}"
    reuse = read(ROOT / "build/exit-prior-reuse.json")
    require(reuse.get("verified") is True and reuse.get("original_files_unchanged") is True and reuse.get("current_run") == current,
            "Prior evidence must be verified for this exact run")
    prior, new, output = args.prior.resolve(), args.new.resolve(), args.output.resolve()
    require(all(p != output and p not in output.parents and output not in p.parents for p in (prior, new)), "Output must be separate")
    require(not output.exists() or not any(output.iterdir()), "Output must start empty")
    output.mkdir(parents=True, exist_ok=True)
    files, warnings = [], []
    expected = {f["path"]: f for f in reuse["validated_files"]}
    for path, relative in safe_files(prior):
        pin = expected.get(relative.as_posix(), {})
        require(digest(path) == pin.get("sha256") and path.stat().st_size == pin.get("bytes"), "Prior bytes changed after validation")
        files.append(copy(path, relative, "prior-green", output, "unchanged-original-evidence"))
    require(len(files) == len(expected) == 212, "Prior batch is incomplete")
    files.append(copy(ROOT / "build/exit-prior-reuse.json", Path("exit-prior-reuse.json"), "provenance", output, "reuse-validation"))
    for path, relative in safe_files(new):
        if any(p.startswith(".") or p.lower() in BLOCKED for p in relative.parts):
            continue
        category = kind(relative)
        if relative.parts[:2] == ("candidate", "screenshots") and relative.name in CAPTURES:
            category = "original-in-game-screenshot"
        if relative.name in {"client-exit-inputs.json", "client-flow-progress.json"}:
            category = "result"
        if category:
            files.append(copy(path, relative, "exit-client", output, category))

    def report(name, required=True):
        path = output / "exit-client/candidate" / name
        if path.is_file():
            return read(path)
        if required:
            warnings.append(f"Missing {name}; no pass inferred")
        return {}

    client, server, launch, progress = report("client-results.json"), report("server-results.json"), report("launch-result.json"), report("client-progress.json", False)
    identities = {}
    for side, value, checks in (("client", client, CLIENT_CHECKS), ("server", server, SERVER_CHECKS)):
        if not (value.get("passed") is True and value.get("scenario") == "active_battle_exit" and value.get("mode") == "candidate"
                and all(value.get(k) == v for k, v in current.items())):
            warnings.append(f"{side}: incomplete, failed or wrong execution provenance: {value.get('error', 'no final result')}")
        identity = value.get("runtime_identity") or {}; mods = identity.get("loaded_mods") or {}
        valid = identity.get("verified") is True and identity.get("java", {}).get("matches_deployed_runtime") is True
        valid = valid and all(mods.get(k, {}).get("version") == v for k, v in MODS.items()) and all(mods.get(k, {}).get("sha256") == v for k, v in HASHES.items())
        if side == "server":
            jar = identity.get("packaged_jar", {})
            valid = valid and all(jar.get(k) == v for k, v in reuse["jar"].items()) and all(jar.get(k) is True for k in ("origin_matches_expected", "resources_verified", "tests_excluded"))
            if value.get("manual_parity") != {}:
                warnings.append("Completed native manual scenarios were unexpectedly executed")
        else:
            valid = valid and identity.get("keeper_absent") is True and "raidkeeper" not in mods and len(identity.get("absent_resources", {})) == 5 and all(identity.get("absent_resources", {}).values())
            if value.get("native_chat_commands") != ["crd dens 8 200 8 boss cobblemonraiddens:aerodactyl NONE false"] or value.get("fixture_setup_commands") != 3:
                warnings.append("Unexpected native command/setup sequence; only preconditions and final certification are allowed")
        identities[side] = {"validated": bool(valid), "runtime_identity": identity}
        if not valid:
            warnings.append(f"{side}: exact runtime and expected product presence/absence not verified")
        actual = {c.get("check") for c in value.get("checks", []) if c.get("status") == "passed"}
        if actual != checks:
            warnings.append(f"{side}: required checks differ; missing {sorted(checks - actual)}")
    if not (launch.get("passed") is True and launch.get("client_exit_code") == 0 and launch.get("server_exit_code") == 0
            and launch.get("scenario") == "active_battle_exit" and launch.get("run_id") == current["run_id"] and launch.get("commit") == current["commit"]):
        warnings.append("Hosted launcher did not establish both clean exits with this scenario/commit")
    screenshots, seen = [], set()
    for capture in (client if client.get("scenarios") else progress).get("scenarios", []):
        name = capture.get("screenshot"); relative = f"exit-client/candidate/screenshots/{name}"
        matches = [f for f in files if f["path"] == relative and f["kind"] == "original-in-game-screenshot"]
        valid = name in CAPTURES and name not in seen and len(matches) == 1 and all(matches[0][k] == capture.get(k) for k in ("sha256", "bytes"))
        valid = valid and capture.get("client_connected") is True and capture.get("client_product_present") is False and capture.get("server_product_present") is True
        valid = valid and capture.get("server_product_sha256") == reuse["jar"]["sha256"] and capture.get("scenario") == "active_battle_exit" and all(capture.get(k) == v for k, v in current.items())
        if valid:
            seen.add(name)
        else:
            warnings.append(f"Original capture/provenance not validated: {name}")
        screenshots.append({**capture, "path": relative if matches else None, "original_file_validated": bool(valid), "tested_server_jar": reuse["jar"]})
    if seen != CAPTURES:
        warnings.append(f"Missing original captures: {sorted(CAPTURES - seen)}")

    raid = server.get("final_state", {}).get("raid", {}); outcome = raid.get("exit", {}); visits = outcome.get("visits", []); leaves = outcome.get("native_leave_entries", [])
    if not (raid.get("completed") is True and outcome.get("completed") is True and len(visits) == len(leaves) == 2
            and outcome.get("reward_ever_observed") is False and outcome.get("post_start_fixture_mutations") == 0
            and outcome.get("initial_keys") == 2 and outcome.get("retry_failed_raids") is True and outcome.get("max_clears_include_fails") is False
            and all(outcome.get("current_cleanup", {}).get(k) is True for k in CLEAN_FLAGS)):
        warnings.append("Complete native voluntary exit, reward suppression and final cleanup not established")
    battle_ids = set()
    for number, visit in enumerate(visits, 1):
        clean = visit.get("clean_return", {}); battle_ids.add(visit.get("battle_id"))
        inventory = {"cobblemon:poke_ball": 4}
        if number == 1:
            inventory["cobblemonraiddens:raidite"] = 1
        if not (visit.get("visit") == number and visit.get("state") == "FAILED"
                and all(visit.get(k) is True for k in ("new_session_reference", "battle_started", "send_out", "leave_received", "native_handler_returned"))
                and all(clean.get(k) is True for k in CLEAN_FLAGS) and clean.get("stable_server_ticks", 0) >= 100
                and clean.get("inventory") == inventory and (number != 1 or visit.get("max_turn", 0) >= 2)):
            warnings.append(f"Visit {number}: stable native failed-session cleanup, inventory or turn not established")
    if len(battle_ids) != 2 or None in battle_ids:
        warnings.append("Distinct native battles on same-den reentry not established")
    for number, event in enumerate(leaves, 1):
        if not (event.get("visit") == number and event.get("operator") is False and event.get("battle_active_at_entry") is True
                and event.get("native_handler_returned") is True and event.get("raid_state_at_entry") == "IN_PROGRESS"
                and event.get("battle_id") in battle_ids and event.get("dimension_after") == "minecraft:overworld"
                and event.get("home_distance_squared_after", 999) < 4 and (number != 1 or event.get("battle_turn", 0) >= 2)):
            warnings.append(f"Visit {number}: genuine native Leave entry/return not established")
    inputs = report("client-exit-inputs.json")
    actions = inputs.get("inputs", [])
    if not (sum(i.get("input") == "Native Alt / Leave widget" for i in actions) == 2
            and sum(i.get("input") == "Right mouse use on original den" for i in actions) == 2
            and sum(i.get("input") == "Native Fight / Calm Mind widgets" for i in actions) == 1):
        warnings.append("Actual client Leave, retry and one real battle-turn inputs not established")
    conclusion = os.environ.get("KEEPER_EXIT_JOB_CONCLUSION", "unknown")
    if conclusion != "success":
        warnings.append(f"Native hosted job concluded {conclusion}")
    limits = [
        "This new run covers voluntary Leave during an active adventure battle and a second same-den native battle/Leave. Normal defeat, disconnect and multi-player failure paths are not newly certified.",
        "A legal strong party, two keys and four balls are initial disposable setup. After deop, the ordinary client uses native den, adventure choice, R, battle and Leave inputs. No outcome, cleanup, teleport, reward or inventory repair is injected. One Calm Mind turn resolves before the first exit; the second battle is the stale-lock negative control.",
        "No rewards were requested or earned. PC, exact inventories, reward queue, pouch use and native clears are observed; clean return is required for 100 consecutive server ticks after each exit. This finite observation window is not proof against every possible long-delay or multiplayer race.",
        "The exact native defaults retry_failed_raids=true and max_clears_include_fails=false are observed in this fresh fixture. The active Unyielding preset remains unverified, untouched and uninferred. Explicit disposable controls remain generation=false, can_break=false, reset_time=3, reset_mode=GAME_TIME; this den has automatic reset disabled.",
        "Minecraft 1.21.1, NeoForge 21.1.249, Temurin 21.0.13.1+2-LTS, Cobblemon 1.8.4+1.21.1, Raid Dens 0.14.2+1.21.1 and the approved official Carry On 2.2.6 archive are independently checked on both sides. The private/custom Carry On binary is not imported or certified.",
        "All 212 earlier evidence files are reused byte for byte with their original run/commit/scope. This does not rerun the successful adventure, manual parity, Carry On, operator-screen, generation, headless or restart suites. Headless tests have logs/results and no screenshot; earlier separate visual demos retain their real run and limited scope.",
        "Only standard free GitHub-hosted Actions and a fresh loopback disposable fixture are used. Original screenshots and allowlisted logs/reports contain synthetic fixture data; worlds, real player data, private inputs, secrets and asset archives are excluded. No TEST/live/PC changes, deployment, merge, release or new public input.",
    ]
    index = {"schema_version": 9, "artifact_name": ARTIFACT, "generated_at_utc": datetime.now(timezone.utc).isoformat(),
             "current_run": current, "native_execution": current, "exit_job_conclusion": conclusion, "exit_complete": not warnings,
             "jar": {**reuse["jar"], "original_build": reuse["original_build"]},
             "prior": {"source": reuse["source"], "files_preserved": 212, "unchanged": True},
             "native_exit": {"identities": identities, "client_report": client, "server_report": server, "launch_report": launch,
                             "screenshots": screenshots, "inputs": inputs, "outcome": outcome},
             "limitations": limits, "warnings": warnings, "files": files}
    (output / "index.json").write_text(json.dumps(index, indent=2) + "\n")
    lines = ["# Native active-battle voluntary exit and same-den retry", "", f"Actual game run: {current['run_url']}", "",
             f"Fixture commit: `{current['commit']}`. Complete: **{not warnings}**.", "", "## Exact unchanged candidate", "",
             f"`{reuse['jar']['filename']}` — {reuse['jar']['bytes']:,} bytes; SHA-256 `{reuse['jar']['sha256']}`.", "",
             f"Original product build: {reuse['original_build']['run_url']} at `{reuse['original_build']['commit']}`.", "",
             "## Original in-game captures", "", "| Scenario | Original capture | Scope | Verified |", "| --- | --- | --- | --- |"]
    for capture in screenshots:
        label = f"[{capture['screenshot']}]({capture['path']})" if capture.get("path") else capture.get("screenshot")
        scope = capture.get("scope", "").replace("|", "\\|").replace("\n", " ")
        lines.append(f"| {capture.get('screenshot')} | {label} | {scope} | {capture['original_file_validated']} |")
    lines += ["", "## Scope and reused evidence", "", "[Previous consolidated evidence](prior-green/EVIDENCE.md) retains its original provenance.", ""] + ["- " + s for s in limits]
    if warnings:
        lines += ["", "## Incomplete or failed checks", ""] + ["- " + s for s in warnings]
    lines += ["", "Full runtime identities, exact native states, inputs and original capture hashes are in index.json. SHA256SUMS covers every bundled file except itself.", ""]
    (output / "EVIDENCE.md").write_text("\n".join(lines))
    (output / "SHA256SUMS").write_text("\n".join(sorted(f"{digest(path)}  {relative.as_posix()}" for path, relative in safe_files(output))) + "\n")
    print(json.dumps({"artifact": ARTIFACT, "exit_complete": not warnings, "original_screenshots": len(screenshots), "preserved_files": 212, "warnings": warnings}, indent=2))
    if conclusion == "success":
        require(not warnings, "Runtime succeeded but evidence validation found unresolved warnings")


if __name__ == "__main__":
    main()
