"""Run only the missing connected-client checks in the disposable hosted runner.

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
PRODUCT_SHA = os.environ.get("KEEPER_PACKAGED_SHA256")
PLAYER = "KeeperClient"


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


def seed_fixture(server: Path, client: Path, evidence: Path) -> None:
    # Fresh folders only: never open an existing saved world, profile or user data.
    for directory in (server, client):
        directory.mkdir(parents=True, exist_ok=True)
        require(not any(directory.iterdir()), f"Disposable game directory is not empty: {directory.name}")
    controls = {"enable_spawning": False, "can_break": False, "reset_time": 3, "reset_mode": "GAME_TIME"}
    if os.getenv("KEEPER_PROVIDER_PORT") == "0.14.5":
        controls.update(dimension_spawn_rate={"minecraft:overworld": 1},
                        dimension_tier_weights={"minecraft:overworld": [0, 1, 0, 0, 0, 0, 0]})
    for directory in (server, client):
        target=directory/"config/cobblemonraiddens/common.json5"
        target.parent.mkdir(parents=True,exist_ok=True)
        target.write_text(json.dumps(controls,indent=2)+"\n")
    write_json(evidence/"fixture-source.json", {
        "scope": "Fresh disposable UI landmark fixture; no live or archived Unyielding settings imported or inferred.",
        "explicit_startup_controls": controls,
        "scene": "Native stone platform, red/cyan pillars and gold beam; prepared once before product input; static daylight/weather only.",
        "input_scope": "Actual chat, widgets, wheel/Page Down, text keys and native window/GUI resize. No settings snapshots or packets fabricated.",
        "player": PLAYER, "server_address": "127.0.0.1:25565",
        "identity_scope": "Synthetic offline loopback profile, not real player data.",
        "carry_archive": "Already-approved official Carry On 2.2.6; no custom/private archive."
    })
    (server / "eula.txt").write_text("eula=true\n", encoding="utf-8")
    flat = {"biome": "minecraft:plains", "layers": [
        {"block": "minecraft:bedrock", "height": 1},
        {"block": "minecraft:dirt", "height": 2},
        {"block": "minecraft:grass_block", "height": 1}], "lakes": False, "features": False}
    properties = {
        "server-ip": "127.0.0.1", "server-port": "25565", "online-mode": "false",
        "enforce-secure-profile": "false", "enable-rcon": "false", "enable-query": "false",
        "level-name": "world", "level-type": "minecraft:flat", "level-seed": "20261130",
        "generator-settings": json.dumps(flat, separators=(",", ":")),
        "spawn-protection": "0", "view-distance": "4", "simulation-distance": "4",
        "max-players": "2", "op-permission-level": "2", "function-permission-level": "2",
        "gamemode": "survival", "difficulty": "normal", "allow-flight": "true",
        "enable-command-block": "false", "max-tick-time": "120000",
        "motd": "Disposable Raid Keeper connected fixture", "white-list": "false",
    }
    (server / "server.properties").write_text("".join(f"{key}={value}\n" for key, value in properties.items()), encoding="utf-8")
    offline_id = uuid.UUID(bytes=hashlib.md5(("OfflinePlayer:" + PLAYER).encode()).digest(), version=3)
    (server / "ops.json").write_text(json.dumps([{
        "uuid": str(offline_id), "name": PLAYER, "level": 2, "bypassesPlayerLimit": False,
    }]) + "\n", encoding="utf-8")
    (client / "options.txt").write_text(
        "version:3955\nlang:en_us\nguiScale:2\nrenderDistance:4\nsimulationDistance:5\n"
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
    require(launch.get("schema_version") == 1 and launch.get("sha256") == PRODUCT_SHA,
            "Launch manifest must match the exact new hosted candidate")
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
    visual=launch.get("scenario")=="compact_scroll_unhovered"
    port = launch.get("scenario") == "provider_0145"
    if port:
        manifest = read_json(inside_root(launch["packaged_manifest"], "Manifest"))
        jar = inside_root(manifest["jar_path"], "Candidate")
        require(os.environ.get("KEEPER_PROVIDER_PORT") == "0.14.5"
                and jar.name == "Raid-Den-Keeper-Controls-1.21.1-neoforge-0.1.0-beta.4.jar"
                and manifest["sha256"] == PRODUCT_SHA == hashlib.sha256(jar.read_bytes()).hexdigest(),
                "Provider port requires the new packaged beta.4 archive")
    else:
        reuse=read_json(ROOT/("build/ui-compact-reuse.json" if visual else "build/ui-prior-reuse.json"))
        require(reuse.get("verified") is True and reuse.get("source",{}).get("run_id")==("46940652663" if visual else "46934184397"), "Previous evidence must be verified without rerunning it")
        product=read_json(ROOT/"build/ui-product/build-identity.json")
        require(product.get("jar",{}).get("sha256")==PRODUCT_SHA and product.get("gameplay_entries_unchanged") is True, "New product was not independently compared with the original archive")
        require(launch.get("scenario") in ("world_visible_settings","compact_scroll_unhovered"), "Unexpected fixture scope")
    seed_fixture(server_dir, client_dir, evidence)

    server = client = None
    result = {"schema_version": 1, "passed": False, "run_id": os.environ.get("GITHUB_RUN_ID"),
              "commit": os.environ.get("GITHUB_SHA"), "server_address": launch["address"],
              "scenario": launch["scenario"],
              "scope": "Beta.4 connected Save, Reload and native /crd dens on 0.14.5." if port else "Only compact scrolling with the native pointer outside the panel; original successful UI and gameplay scenarios are not executed again." if visual else "Only the changed Keeper UI at normal and compact sizes, native input/persistence and compact permission feedback. Prior gameplay tests are preserved without execution.",
              "product_sha256": PRODUCT_SHA}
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
            native_client = ["bash", str(ROOT/"ci/ui_native_client.sh"), str(client_script),
                             str(ROOT/"ci/KeeperNativePointer.java"), str(evidence)] if visual else ["bash", str(client_script)]
            client = subprocess.Popen(["xvfb-run", "-a", "-s", "-screen 0 1440x1024x24", *native_client],
                                      cwd=client_dir, stdin=subprocess.DEVNULL, stdout=client_log,
                                      stderr=subprocess.STDOUT, start_new_session=True)
            deadline = time.monotonic() + 780
            while client.poll() is None:
                require(server.poll() is None, f"Dedicated server exited while the client was active: {server.returncode}")
                require(time.monotonic() < deadline, "Connected-client execution timed out")
                for name in ("server-results.json", "client-results.json"):
                    path = evidence / name
                    if path.is_file():
                        value = read_json(path)
                        require(value.get("passed") is not False, f"{name} reported failure: {value.get('error')}")
                time.sleep(0.25)
            result["client_exit_code"] = client.returncode
            require(client.returncode == 0, f"Rendered client exited with {client.returncode}")
            for name in ("client-results.json", "server-results.json"):
                value = read_json(evidence / name)
                require(value.get("passed") is True, f"The complete {name} did not pass")
                identity = value.get("runtime_identity", {})
                require(identity.get("verified") is True
                        and identity.get("packaged_jar", {}).get("sha256") == PRODUCT_SHA,
                        f"{name} did not verify the exact production JAR at runtime")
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
                lines = path.read_text(encoding="utf-8", errors="replace").splitlines()
                diagnostics = [line[:850] for line in lines
                               if any(key in line for key in ("ERROR", "Exception", "Caused by", "FATAL", "raidkeeper.", "Mixin apply", "mixin failed", "Missing or unsupported"))
                               and not any(key in line.lower() for key in ("token", "authlib", "session", "uuid", "secret", "password", "http", "launch arguments"))]
                print("\n".join(diagnostics[-65:]), flush=True)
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
