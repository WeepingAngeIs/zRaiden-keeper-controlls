"""Disposable dedicated-server check. Run only on the bounded public hosted branch."""

import hashlib
import os
from pathlib import Path
import queue
import re
import shutil
import subprocess
import threading
import time
import urllib.request


if (os.environ.get("GITHUB_ACTIONS") != "true"
        or os.environ.get("RUNNER_ENVIRONMENT") != "github-hosted"
        or os.environ.get("RUNNER_OS") != "Linux"
        or os.environ.get("GITHUB_REF") != "refs/heads/test/raid-bloom-dev15"):
    raise SystemExit("This check requires the public GitHub-hosted test branch")

ROOT = Path(os.environ["RUNNER_TEMP"]) / "raidbloom-server"
REPO = Path(os.environ["GITHUB_WORKSPACE"])
GAME = ROOT / "server"
EVIDENCE = ROOT / "evidence"
MODS = GAME / "mods"
JAVA = Path(os.environ["JAVA_HOME"]) / "bin/java"
RAID = REPO / "test-builds/raid-bloom/dev.15/Cobblemon-Raid-Bloom-1.21.1-neoforge-0.1.0-dev.15.jar"
ORIGINS = REPO / "test-builds/origins/review.4/Anyas-True-Origins-1.21.1-0.3.0-standalone.3-integration.review.4-cumulative-private.jar"
RAID_SHA = "60e7d94cdbbccb69073b15b44adf9df7d392a7a87ebe3794f45db0550b600368"
ORIGINS_SHA = "2384d635217bada9dca0d7c2d8915ee0e8bc2bd252544ce0bc5df538fc94ee66"
TYPES = ("normal", "fire", "water", "electric", "grass", "ice", "fighting", "poison",
         "ground", "flying", "psychic", "bug", "rock", "ghost", "dragon", "dark", "steel", "fairy")


def note(message):
    print(message, flush=True)
    with (EVIDENCE / "receipt.txt").open("a", encoding="utf-8") as file:
        file.write(message + "\n")


def check_file(file, algorithm, expected):
    with file.open("rb") as stream:
        actual = hashlib.file_digest(stream, algorithm).hexdigest()
    if actual != expected:
        raise RuntimeError(f"Digest mismatch for {file.name}: {actual}")
    note(f"VERIFIED {file.name} {algorithm}={actual}")


def download(url, file, algorithm, expected):
    for attempt in range(3):
        try:
            with urllib.request.urlopen(url, timeout=180) as response, file.open("wb") as output:
                shutil.copyfileobj(response, output)
            break
        except OSError:
            if attempt == 2:
                raise
            time.sleep(2 ** attempt)
    check_file(file, algorithm, expected)


def prepare():
    EVIDENCE.mkdir(parents=True)
    MODS.mkdir(parents=True)
    note(f"COMMIT {os.environ['GITHUB_SHA']} RUN {os.environ['GITHUB_RUN_ID']}")
    note("TARGET Minecraft 1.21.1 / NeoForge 21.1.249 / Java 21")
    check_file(RAID, "sha256", RAID_SHA)
    shutil.copy2(RAID, MODS / RAID.name)
    if not ORIGINS.is_file():
        raise RuntimeError("Exact Origins Review 4 input is required for combined preflight")
    check_file(ORIGINS, "sha256", ORIGINS_SHA)
    if ORIGINS.stat().st_size != 716267:
        raise RuntimeError("Origins Review 4 byte count mismatch")
    shutil.copy2(ORIGINS, MODS / ORIGINS.name)
    note("MODE exact Origins Review 4 + Raid Bloom dev.15")
    download("https://cdn.modrinth.com/data/MdwFAVRL/versions/xsVHrAsY/Cobblemon-neoforge-1.8.4%2B1.21.1.jar",
             MODS / "Cobblemon-neoforge-1.8.4+1.21.1.jar", "sha512",
             "060579fb8ac67ddd131c9cc9076ef512cda9e66e7a584c7c82326be9ef0cbb69ce6c99ff772aa78f990dc1b771bac02f3bbba68a9c7ff68c557009c64f733d04")
    download("https://mediafilez.forgecdn.net/files/8335/665/kotlinforforge-5.12.0-all.jar",
             MODS / "kotlinforforge-5.12.0-all.jar", "sha512",
             "a72aac9116f556a33494951fa30f6465da37fb58b2fffa1860feb6d5760bce8e636c32a7350c2eae50651c16405740cca0d94ba1b3a1ba5f87fe014dd941a3f8")
    installer = ROOT / "neoforge-21.1.249-installer.jar"
    download("https://maven.neoforged.net/releases/net/neoforged/neoforge/21.1.249/neoforge-21.1.249-installer.jar",
             installer, "sha256", "d88b448eab73cd65bdf1720844a4828262de30a15fc71bd04dd81acc61c5399a")
    with (EVIDENCE / "installer.log").open("wb") as log:
        subprocess.run([str(JAVA), "-jar", str(installer), "--installServer"], cwd=GAME,
                       stdout=log, stderr=subprocess.STDOUT, check=True, timeout=600)
    (GAME / "eula.txt").write_text("eula=true\n", encoding="ascii")
    (GAME / "server.properties").write_text(
        "server-ip=127.0.0.1\nserver-port=25565\nonline-mode=true\n"
        "enable-rcon=false\nenable-query=false\nlevel-name=fixture\nlevel-seed=123\n"
        "level-type=minecraft:flat\ngenerate-structures=false\nview-distance=3\n"
        "simulation-distance=3\nmax-players=1\nmax-tick-time=120000\n", encoding="ascii")


class Server:
    def __init__(self, name):
        self.lines = queue.Queue()
        self.log = (EVIDENCE / f"{name}.log").open("w", encoding="utf-8")
        args = GAME / "libraries/net/neoforged/neoforge/21.1.249/unix_args.txt"
        self.process = subprocess.Popen(
            [str(JAVA), "-Xms1G", "-Xmx5G", "-XX:ActiveProcessorCount=4", f"@{args}", "nogui"],
            cwd=GAME, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
            text=True, encoding="utf-8", errors="replace", bufsize=1)
        self.reader = threading.Thread(target=self.read, daemon=True)
        self.reader.start()

    def read(self):
        for line in self.process.stdout:
            self.log.write(line)
            self.log.flush()
            self.lines.put(line.rstrip())

    def wait(self, pattern, timeout):
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            try:
                line = self.lines.get(timeout=min(1, max(0.01, deadline - time.monotonic())))
            except queue.Empty:
                if self.process.poll() is not None:
                    raise RuntimeError(f"Server exited {self.process.returncode} waiting for {pattern}")
                continue
            if re.search(pattern, line):
                note(f"OBSERVED {line}")
                return line
        raise TimeoutError(f"Missing server evidence: {pattern}")

    def send(self, command):
        note(f"COMMAND {command}")
        self.process.stdin.write(command + "\n")
        self.process.stdin.flush()

    def command(self, command, pattern, timeout=30):
        self.send(command)
        return self.wait(pattern, timeout)

    def stop(self):
        self.send("stop")
        self.process.wait(timeout=120)
        if self.process.returncode != 0:
            raise RuntimeError(f"Nonzero server shutdown: {self.process.returncode}")
        note("SERVER_STOP exit=0")

    def close(self):
        if self.process.poll() is None:
            try:
                self.stop()
            except (OSError, RuntimeError, subprocess.TimeoutExpired):
                self.process.kill()
                self.process.wait(timeout=30)
        self.reader.join(timeout=10)
        self.log.close()


def verify_registry(server, phase):
    server.command("raidbloom verify", r"18 floor definitions and pocket dimension verified\.", 90)
    server.command("execute in raidblooms:raid_pockets run say POCKET_DIMENSION_" + phase,
                   r"\[Server\] POCKET_DIMENSION_" + phase)
    server.command("help trueorigins", r"/trueorigins(?: |$)")


def verify_blocks(server, phase):
    for x, kind in enumerate(TYPES):
        # Fixture positions span two chunks; all are loaded by the same forced area.
        marker = f"BLOOM_{phase}_{kind.upper()}"
        server.command(f"execute if block {x} 80 0 raidblooms:bloom[raid_type={kind}] run say {marker}",
                       r"\[Server\] " + marker)


def run_server(phase, create):
    server = Server(phase)
    try:
        server.wait(r'Done \([0-9.]+s\)! For help, type "help"', 480)
        verify_registry(server, phase)
        if create:
            server.command("forceload add 0 0 17 0", r"(?i)marked.*force loaded|marked.*forceload", 60)
            server.command("fill 0 79 0 17 79 0 minecraft:stone", r"Successfully filled", 60)
            for x, kind in enumerate(TYPES):
                server.command(f"setblock {x} 80 0 raidblooms:bloom[raid_type={kind}]", r"Changed the block", 30)
        verify_blocks(server, phase)
        server.command("save-all flush", r"Saved the game", 120)
        server.stop()
    finally:
        server.close()


def main():
    prepare()
    run_server("FIRST", create=True)
    run_server("RESTART", create=False)
    note("PASS exact combined dedicated startup, Origins command registration, all 18 arena definitions, pocket dimension, all 18 block types, save and restart")
    note("LIMIT no player raid entry, battle, capture, particles, shader, or live server tested")


if __name__ == "__main__":
    main()
