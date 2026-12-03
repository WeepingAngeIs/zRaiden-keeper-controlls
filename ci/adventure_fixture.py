"""Run only the unfinished native manual parity / adventure checks in the hosted runner.

Gradle must already have exited after preparing its native launch scripts. No
product build, prior GameTest, restart suite or disconnected render is run here.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import signal
import subprocess
import time
import uuid


ROOT = Path(__file__).resolve().parents[1]
PRODUCT_SHA = "8abc674711bde9e23cfa30077f96070dddbf9dd840705400fd209f3fb0f76a4b"
RECONNECT_SHA = "0a2ec9f7a4bf14d3b3d1490f2bdfe3850a13097bfa99e53d11ed5f35745813c1"
PLAYER = "KeeperAdventure"


def require(condition: bool, message: str) -> None:
    if not condition:
        raise RuntimeError(message)


def read_json(path: Path) -> dict:
    value = json.loads(path.read_text(encoding="utf-8"))
    require(isinstance(value, dict), f"Expected an object in {path.name}")
    return value


def write_json(path: Path, value: dict) -> None:
    temporary = path.with_suffix(path.suffix + ".tmp")
    temporary.write_text(json.dumps(value, indent=2) + "\n", encoding="utf-8")
    temporary.replace(path)


def inside_root(value: str, label: str) -> Path:
    path = Path(value).resolve()
    require(path.is_relative_to(ROOT) and path != ROOT, f"{label} must stay inside this disposable checkout")
    return path


def stop_group(process: subprocess.Popen | None, graceful_server: bool = False) -> int | None:
    if process is None:
        return None
    if process.poll() is not None:
        return process.returncode
    if graceful_server and process.stdin is not None:
        try:
            process.stdin.write(b"stop\n")
            process.stdin.flush()
            return process.wait(timeout=25)
        except (OSError, subprocess.TimeoutExpired):
            pass
    try:
        os.killpg(process.pid, signal.SIGTERM)
        return process.wait(timeout=10)
    except ProcessLookupError:
        return process.poll()
    except subprocess.TimeoutExpired:
        os.killpg(process.pid, signal.SIGKILL)
        return process.wait(timeout=10)


def seed_fixture(server: Path, client: Path, evidence: Path, continuation: bool, exit_path: bool, defeat_path: bool, reconnect_path: bool = False, manual_spawn: bool = False, occupied_update: bool = False, removal_reconnect: bool = False) -> None:
    # Fresh folders only: never open an existing saved world, profile or user data.
    for directory in (server, client):
        directory.mkdir(parents=True, exist_ok=True)
        require(not any(directory.iterdir()), f"Disposable game directory is not empty: {directory.name}")
    # Explicit controls for this fresh fixture only. No live or archived preset is read.
    controls = {"enable_spawning": False, "can_break": removal_reconnect, "reset_time": 3, "reset_mode": "GAME_TIME"}
    for directory in (server, client):
        target = directory / "config/cobblemonraiddens/common.json5"
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(json.dumps(controls, indent=2) + "\n", encoding="utf-8")
    write_json(evidence / "fixture-source.json", {
        "reference": "Inline disposable controls in ci/adventure_fixture.py; all other values come from the exact native mods",
        "scope": "Fresh synthetic fixture. No live or archived Unyielding config/datapack is imported or inferred. Native generation is disabled for this input test; prior generation evidence is reused.",
        "explicit_startup_controls": controls,
        "manual_evidence_source_run": "46850491235" if continuation else None,
        "scenario": "manual_removal_reconnect" if removal_reconnect else "operator_occupied_update" if occupied_update else "operator_manual_spawn" if manual_spawn else "raid_room_reconnect" if reconnect_path else "normal_defeat" if defeat_path else "active_battle_exit" if exit_path else None,
        "removal_reconnect_setup": "One fixture-seeded idle natural Magikarp den, reset disabled, an undamaged netherite pickaxe and deop before tested input. Ordinary Survival player mines through the native attack binding, then uses PauseScreen Disconnect and same-profile ConnectScreen. Zero den blocks/entities, no natural-den item drop and unchanged 2022 neighbors before logout, for 100 offline ticks and for 100 post-reconnect ticks. No removal command, setter or repair." if removal_reconnect else None,
        "occupied_update_setup": "The owned fixture seeds one ordinary Magikarp/CONFIG den using unchanged native data, with reset disabled. The only tested command is the real OP2 ChatScreen update to Aerodactyl/NONE at the occupied location. Observe same block entity/UUID, exact intended settings and unchanged 2022 neighbors, then ordinary native battle entry. Fresh creation is preconditioning only." if occupied_update else None,
        "manual_spawn_setup": "One native OP2 ChatScreen /crd dens at 8,200,8. Passive native-handler and 17x17x7 neighbor/den-count observations for at least 100 ticks, then existing party/key setup and deop. Ordinary native entry reaches one active battle; no full lifecycle is repeated." if manual_spawn else None,
        "reconnect_setup": "One original native first-room adventure/battle, one key and four balls. Ordinary player uses PauseScreen Disconnect, waits 100 offline ticks, then same-profile ConnectScreen. Observe native home/party/room cleanup for 100 ticks; no post-start commands, forced outcome or repair." if reconnect_path else None,
        "defeat_setup": "A fully healed level-1 Magikarp with Splash, two keys, four balls and a charged native healer before deop. Ordinary combat loss, native post-defeat return, 100 clean ticks, native healer use, same-den reentry and second ordinary loss/return. No outcome, damage, healing, teleport or cleanup setter after setup." if defeat_path else None,
        "exit_setup": "Two keys before deop; one real Calm Mind turn, native active-battle Leave, 100 clean ticks, normal same-den reentry and second active-battle Leave. No post-start fixture mutations." if exit_path else None,
        "setup_changes": "Enable ordinary breaking only in both disposable startup configs, seed one idle natural ordinary den, supply one undamaged netherite pickaxe, then deop. No post-input fixture mutation, raid start, second placement, respawn or repair." if removal_reconnect else "Seed one ordinary Magikarp/CONFIG den from native data before the one tested occupied-den command, then supply the existing legal party/key/balls before deop. No post-input fixture edits to den or neighbors and no fresh-placement test." if occupied_update else "Only create a fresh native Aerodactyl adventure den through the client ChatScreen and supply the owned party/key/balls before deop. Completed manual cases are reused, not executed." if continuation else "Named owned setup commands precondition one exhausted den for reset/timer observations, control the synthetic player OP state and supply a legal strong adventure party, one Raidite key and four ordinary Poke Balls. Bosses, adventure data, weights and native outcomes are unchanged. This is not pack-balance or live-preset evidence.",
        "player": PLAYER,
        "identity_scope": "Synthetic offline loopback-only profile, not real player data.",
        "server_address": "127.0.0.1:25565",
        "carry_archive": "Official verified 2.2.6/2.2.6.13; the separately observed custom live binary is not imported.",
    })
    (server / "eula.txt").write_text("eula=true\n", encoding="utf-8")
    flat = {"biome": "minecraft:plains", "layers": [
        {"block": "minecraft:bedrock", "height": 1},
        {"block": "minecraft:dirt", "height": 2},
        {"block": "minecraft:grass_block", "height": 1}], "lakes": False, "features": False}
    properties = {
        "server-ip": "127.0.0.1", "server-port": "25565", "online-mode": "false",
        "enforce-secure-profile": "false", "enable-rcon": "false", "enable-query": "false",
        "level-name": "world", "level-type": "minecraft:flat", "level-seed": "20261202",
        "generator-settings": json.dumps(flat, separators=(",", ":")),
        "spawn-protection": "0", "view-distance": "4", "simulation-distance": "4",
        "max-players": "2", "op-permission-level": "2", "function-permission-level": "2",
        "gamemode": "survival", "difficulty": "normal", "allow-flight": "true",
        "enable-command-block": "false", "max-tick-time": "120000",
        "motd": "Disposable native adventure fixture", "white-list": "false",
    }
    (server / "server.properties").write_text("".join(f"{key}={value}\n" for key, value in properties.items()), encoding="utf-8")
    offline_id = uuid.UUID(bytes=hashlib.md5(("OfflinePlayer:" + PLAYER).encode()).digest(), version=3)
    (server / "ops.json").write_text(json.dumps([{
        "uuid": str(offline_id), "name": PLAYER, "level": 2, "bypassesPlayerLimit": False,
    }]) + "\n", encoding="utf-8")
    (client / "options.txt").write_text(
        "version:3955\nlang:en_us\nguiScale:2\nrenderDistance:4\nsimulationDistance:4\n"
        "maxFps:30\nenableVsync:false\ngraphicsMode:0\nao:false\nrenderClouds:false\n"
        "pauseOnLostFocus:false\ntutorialStep:none\nskipMultiplayerWarning:true\n"
        "onboardAccessibility:false\nsoundCategory_master:0.0\n", encoding="utf-8")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--launches", type=Path, required=True)
    parser.add_argument("--evidence", type=Path, required=True)
    args = parser.parse_args()
    require(os.environ.get("GITHUB_ACTIONS") == "true", "This runner is restricted to hosted GitHub Actions")
    launch = read_json(args.launches)
    reconnect_path = launch.get("scenario") == "raid_room_reconnect"
    manual_spawn = launch.get("scenario") == "operator_manual_spawn"
    occupied_update = launch.get("scenario") == "operator_occupied_update"
    removal_reconnect = launch.get("scenario") == "manual_removal_reconnect"
    product_sha = RECONNECT_SHA if reconnect_path or manual_spawn or occupied_update or removal_reconnect else PRODUCT_SHA
    require(launch.get("schema_version") == 1 and launch.get("sha256") == product_sha,
            "Launch manifest does not select the original tested product")
    require(launch.get("client_product_absent") is True, "Client must genuinely omit the product")
    require(launch.get("address") == "127.0.0.1:25565" and launch.get("username") == PLAYER,
            "Unexpected connection endpoint or fixture identity")
    require(launch.get("server_max_heap_mib") == 2048 and launch.get("client_max_heap_mib") == 3072,
            "The standard hosted-runner memory limits changed")
    evidence = inside_root(str(args.evidence), "Evidence")
    require(evidence == Path(launch["evidence_directory"]).resolve(), "Evidence directory differs from the launch contract")
    evidence.mkdir(parents=True, exist_ok=True)
    require(not any(evidence.iterdir()), "New connected evidence must start empty")
    server_dir = inside_root(launch["server_directory"], "Server directory")
    client_dir = inside_root(launch["client_directory"], "Client directory")
    server_script = inside_root(launch["server_script"], "Server script")
    client_script = inside_root(launch["client_script"], "Client script")
    require(server_script.is_file() and client_script.is_file(), "Native ModDev launch scripts are missing")
    require(shutil.which("xvfb-run") is not None, "The standard hosted runner lacks xvfb-run")
    continuation = launch.get("manual_evidence_source_run") == "46850491235"
    exit_path = launch.get("scenario") == "active_battle_exit"
    defeat_path = launch.get("scenario") == "normal_defeat"
    if removal_reconnect:
        reuse = read_json(ROOT / "build/removal-reconnect-prior-reuse.json")
        require(continuation and launch.get("mode") == "candidate" and reuse.get("verified") is True
                and reuse.get("source", {}).get("run_id") == "47032445529"
                and reuse.get("jar", {}).get("sha256") == product_sha
                and reuse.get("current_run", {}).get("commit") == os.environ.get("GITHUB_SHA")
                and reuse.get("current_run", {}).get("run_id") == os.environ.get("GITHUB_RUN_ID"),
                "Canonical beta.3 evidence must be verified before this single removal/reconnect case")
    elif occupied_update:
        reuse = read_json(ROOT / "build/occupied-update-prior-reuse.json")
        require(continuation and launch.get("mode") == "candidate" and reuse.get("verified") is True
                and reuse.get("source", {}).get("run_id") == "47002146473"
                and reuse.get("jar", {}).get("sha256") == product_sha
                and reuse.get("current_run", {}).get("commit") == os.environ.get("GITHUB_SHA")
                and reuse.get("current_run", {}).get("run_id") == os.environ.get("GITHUB_RUN_ID"),
                "Canonical beta.3 fresh-placement and all prior evidence must be verified before this occupied update")
    elif manual_spawn:
        reuse = read_json(ROOT / "build/manual-spawn-prior-reuse.json")
        require(continuation and launch.get("mode") == "candidate" and reuse.get("verified") is True
                and reuse.get("source", {}).get("run_id") == "46990888769"
                and reuse.get("jar", {}).get("sha256") == product_sha
                and reuse.get("current_run", {}).get("commit") == os.environ.get("GITHUB_SHA")
                and reuse.get("current_run", {}).get("run_id") == os.environ.get("GITHUB_RUN_ID"),
                "Canonical beta.3 dimension/reconnect/compact evidence must be verified before this one native spawn")
    elif reconnect_path:
        reuse = read_json(ROOT / "build/reconnect-prior-reuse.json")
        require(continuation and launch.get("mode") == "candidate" and reuse.get("verified") is True
                and reuse.get("source", {}).get("run_id") == "46969521642"
                and reuse.get("jar", {}).get("sha256") == product_sha
                and reuse.get("current_run", {}).get("commit") == os.environ.get("GITHUB_SHA")
                and reuse.get("current_run", {}).get("run_id") == os.environ.get("GITHUB_RUN_ID"),
                "Canonical beta.3 evidence must be verified before this one reconnect case")
    elif defeat_path:
        reuse = read_json(ROOT / "build/defeat-prior-reuse.json")
        require(continuation and launch.get("mode") == "candidate" and reuse.get("verified") is True
                and reuse.get("source", {}).get("run_id") == "46867427375"
                and reuse.get("current_run", {}).get("commit") == os.environ.get("GITHUB_SHA")
                and reuse.get("current_run", {}).get("run_id") == os.environ.get("GITHUB_RUN_ID"),
                "Completed canonical evidence must be verified before the uncovered normal-defeat path")
    elif exit_path:
        reuse = read_json(ROOT / "build/exit-prior-reuse.json")
        require(continuation and launch.get("mode") == "candidate" and reuse.get("verified") is True
                and reuse.get("source", {}).get("run_id") == "46858252110"
                and reuse.get("current_run", {}).get("commit") == os.environ.get("GITHUB_SHA")
                and reuse.get("current_run", {}).get("run_id") == os.environ.get("GITHUB_RUN_ID"),
                "Completed canonical evidence must be verified before the new failure path")
    elif continuation:
        reuse = read_json(ROOT / "build/native-manual-reuse.json")
        require(launch.get("mode") == "candidate" and reuse.get("verified") is True
                and reuse.get("manual_parity_equal") is True
                and reuse.get("current_run", {}).get("commit") == os.environ.get("GITHUB_SHA")
                and reuse.get("current_run", {}).get("run_id") == os.environ.get("GITHUB_RUN_ID"),
                "Completed native manual evidence must be verified before continuation")
    seed_fixture(server_dir, client_dir, evidence, continuation, exit_path, defeat_path, reconnect_path, manual_spawn, occupied_update, removal_reconnect)

    server = client = None
    result = {"schema_version": 1, "passed": False, "run_id": os.environ.get("GITHUB_RUN_ID"),
              "commit": os.environ.get("GITHUB_SHA"), "server_address": launch["address"],
              "mode": launch["mode"], "server_product_present": launch["server_product_present"],
              "scenario": launch.get("scenario"),
              "manual_evidence_source_run": launch.get("manual_evidence_source_run"),
              "scope": "Only one active-room native Disconnect/reconnect and cleanup on exact beta.3. All completed scenarios, including compact hover, are reused." if reconnect_path else "Only normal combat defeat, native post-defeat return, native healer use and same-den reentry; completed voluntary exit and all other checks are reused." if defeat_path else "Only the uncovered active-battle voluntary exit and native same-den reentry; all completed checks are reused." if exit_path else "Only the unfinished no-addon native adventure; completed manual and prior green checks are reused." if continuation else "Only unfinished native manual controls parity and (candidate only) the no-addon native fossil adventure. Prior passing scenarios are not executed.",
              "product_sha256": product_sha}
    if manual_spawn:
        result["scope"] = "One native operator manual spawn, bounded neighbor/duplicate observations and ordinary no-addon client usability on exact beta.3. Full raid lifecycle, reconnect, dimension policy and compact UI evidence are reused."
    if occupied_update:
        result["scope"] = "One supported native occupied-den update, intended boss/cycle/derived-settings changes, same block entity/UUID, bounded neighbor/duplicate observations and ordinary no-addon usability on exact beta.3. Every completed case is reused."
    if removal_reconnect:
        result["scope"] = "One ordinary Survival mining removal of an idle breakable natural den followed by native Disconnect and same-profile ConnectScreen. Observe no ghost/duplicate den or neighbor changes before, during and after reconnect. All completed exact beta.3 evidence is reused; no product behavior, private preset, restart or custom Carry On test."
    started = time.monotonic()
    try:
        with (evidence / "server-console.log").open("wb") as server_log, (evidence / "client-console.log").open("wb") as client_log:
            server = subprocess.Popen(["bash", str(server_script)], cwd=server_dir,
                                      stdin=subprocess.PIPE, stdout=server_log, stderr=subprocess.STDOUT,
                                      start_new_session=True)
            deadline = time.monotonic() + 240
            while True:
                require(server.poll() is None, f"Dedicated server exited before readiness: {server.returncode}")
                report = evidence / "server-results.json"
                if report.is_file():
                    require(read_json(report).get("passed") is not False, "Dedicated fixture reported a startup failure")
                state = evidence / "server-state.json"
                if state.is_file() and read_json(state).get("server", {}).get("dedicated") is True:
                    break
                require(time.monotonic() < deadline, "Dedicated-server readiness timed out")
                time.sleep(0.25)
            print("Native dedicated server ready; starting one actual rendered client.", flush=True)
            client = subprocess.Popen(["xvfb-run", "-a", "-s", "-screen 0 1280x1024x24", "bash", str(client_script)],
                                      cwd=client_dir, stdin=subprocess.DEVNULL, stdout=client_log,
                                      stderr=subprocess.STDOUT, start_new_session=True)
            deadline = time.monotonic() + 1560
            last_progress = None
            while client.poll() is None:
                require(server.poll() is None, f"Dedicated server exited while the client was active: {server.returncode}")
                require(time.monotonic() < deadline, "Connected-client execution timed out")
                for name in ("server-results.json", "client-results.json"):
                    path = evidence / name
                    if path.is_file():
                        value = read_json(path)
                        require(value.get("passed") is not False, f"{name} reported failure: {value.get('error')}")
                flow = evidence / "client-flow-progress.json"
                if flow.is_file():
                    observed = read_json(flow)
                    raid = observed.get("observed_raid", {})
                    progress = {"phase": observed.get("phase"), "visit": observed.get("visit"), "choice_clicks": observed.get("choice_clicks"),
                                "battle_inputs": observed.get("battle_inputs"), "instance": raid.get("instance_index"),
                                "native_state": raid.get("native_raid_state"), "completed": raid.get("completed")}
                    if progress != last_progress:
                        print("NATIVE_ADVENTURE_PROGRESS " + json.dumps(progress, sort_keys=True), flush=True)
                        last_progress = progress
                time.sleep(0.25)
            result["client_exit_code"] = client.returncode
            require(client.returncode == 0, f"Rendered client exited with {client.returncode}")
            for name in ("client-results.json", "server-results.json"):
                value = read_json(evidence / name)
                require(value.get("passed") is True, f"The complete {name} did not pass")
                identity = value.get("runtime_identity", {})
                require(identity.get("verified") is True, f"{name} did not verify runtime identity")
                if name == "server-results.json" and launch["server_product_present"]:
                    require(identity.get("packaged_jar", {}).get("sha256") == product_sha,
                            "Server did not load the original product archive")
                else:
                    require(identity.get("keeper_absent") is True and "raidkeeper" not in identity.get("loaded_mods", {}),
                            "No-addon client unexpectedly has Keeper installed")
            result["server_exit_code"] = stop_group(server, graceful_server=True)
            require(result["server_exit_code"] == 0, "Native dedicated-server shutdown did not complete normally")
            result["passed"] = True
            print("Connected client/server verification passed; prior successful jobs were not rerun.", flush=True)
    except BaseException as failure:
        result["error"] = f"{type(failure).__name__}: {failure}"
        print(result["error"], flush=True)
        for name in ("server-console.log", "client-console.log"):
            path = evidence / name
            if path.is_file():
                print(f"Recent {name}:", flush=True)
                print("\n".join(path.read_text(encoding="utf-8", errors="replace").splitlines()[-100:]), flush=True)
        raise
    finally:
        if client is not None and client.poll() is None:
            result["client_cleanup_exit_code"] = stop_group(client)
        if server is not None and server.poll() is None:
            result["server_cleanup_exit_code"] = stop_group(server, graceful_server=True)
        result["elapsed_seconds"] = round(time.monotonic() - started, 3)
        write_json(evidence / "launch-result.json", result)


if __name__ == "__main__":
    main()
