"""Minimal dedicated coexistence check using the manifest's exact mandatory Raid Dens dependencies."""
import importlib.util
from pathlib import Path
import os

# Share the established hosted-only server setup, input validation and lifecycle.
spec = importlib.util.spec_from_file_location(
    "raidbloom_preflight", Path(__file__).with_name("server-preflight.py"))
baseline = importlib.util.module_from_spec(spec)
spec.loader.exec_module(baseline)

# Unyielding 1.0.15 manifest: corresponding CurseForge project and file IDs.
DEPS = (
    (1349231, 10110130, "cobblemonraiddens-neoforge-0.14.5-1.21.1.jar",
     "727ef6f46f9fa468f5c817c67163826516c92b84f2eb4ebd3128a928b82d2992"),
    (1717490, 10107731, "asymmetricbattles-neoforge-1.5.5-1.21.1.jar",
     "9a369734efb8cb1326ea9ca3ddfbca7a5134cc1415ac341a86f9fe07be3d42c7"),
    (388172, 8893490, "geckolib-neoforge-1.21.1-4.9.3.jar",
     "20a1995e4074f387ff549e2c57ea79dd7d41ee83c6afb9dd6a6e840e592d1c47"),
)
FIXTURE = (
    (0, "raidblooms:bloom[raid_type=fire]"),
    (1, "raidblooms:bloom[raid_type=fairy]"),
    (3, "cobblemonraiddens:raid_crystal_block[raid_type=fire,is_active=false]"),
    (4, "cobblemonraiddens:raid_crystal_block[raid_type=fairy,is_active=false]"),
    (5, "cobblemonraiddens:raidite_ore"),
    (6, "cobblemonraiddens:deepslate_raidite_ore"),
)


def check_flags():
    for key in ("JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS"):
        if "raidblooms.devPortals" in os.environ.get(key, ""):
            raise RuntimeError(f"Developer portal property unexpectedly present in {key}")


def prepare():
    check_flags()
    baseline.prepare()
    baseline.note("MODE Unyielding 1.0.15 minimum mandatory Raid Dens dependency subset")
    for project, file_id, filename, sha in DEPS:
        url = f"https://edge.forgecdn.net/files/{file_id // 1000}/{file_id % 1000}/{filename}"
        baseline.download(url, baseline.MODS / filename, "sha256", sha)
        baseline.note(f"MANIFEST_PIN project={project} file={file_id} name={filename}")
    jars = sorted(path.name for path in baseline.MODS.glob("*.jar"))
    expected = sorted([baseline.RAID.name, baseline.ORIGINS.name,
                       "Cobblemon-neoforge-1.8.4+1.21.1.jar",
                       "kotlinforforge-5.12.0-all.jar"] + [dep[2] for dep in DEPS])
    if jars != expected:
        raise RuntimeError(f"Unexpected fixture JAR list: {jars}")
    baseline.note("MOD_INPUTS " + ", ".join(jars))
    baseline.note("DEVELOPER_PORTAL_PROPERTY_ABSENT no operator/player grants; legacy NeoOrigins absent")


def coexistence(phase, create):
    server = baseline.Server(phase)
    try:
        server.wait(r'Done \([0-9.]+s\)! For help, type "help"', 480)
        baseline.verify_registry(server, phase)
        server.command("execute in cobblemonraiddens:raid_dimension run say RAID_DENS_DIMENSION_" + phase,
                       r"\[Server\] RAID_DENS_DIMENSION_" + phase)
        if create:
            # Load only the disposable registry/persistence fixture for the console.
            server.command("forceload add 0 0", r"(?i)marked.*force loaded|marked.*forceload", 60)
            server.command("fill 0 79 0 6 79 0 minecraft:stone", r"Successfully filled", 60)
            for x, block in FIXTURE:
                server.command(f"setblock {x} 80 0 {block}", r"Changed the block")
        for x, block in FIXTURE:
            marker = f"COEXIST_{phase}_{x}"
            server.command(f"execute if block {x} 80 0 {block} run say {marker}",
                           r"\[Server\] " + marker)
        server.command("save-all flush", r"Saved the game", 120)
        server.stop()
    finally:
        server.close()
    # Report actual runtime loading messages when present, alongside the full archived log.
    for line in (baseline.EVIDENCE / f"{phase}.log").read_text(encoding="utf-8").splitlines():
        if any(name in line.lower() for name in (
                "asymmetric battles", "asymmetricbattles", "cobblemon raid dens",
                "cobblemonraiddens", "geckolib")):
            if len(line) <= 600 and ("mod file" in line.lower() or "loading" in line.lower()
                                    or "initializ" in line.lower() or "version" in line.lower()
                                    or " (asymmetricbattles)" in line.lower()
                                    or " (cobblemonraiddens)" in line.lower()
                                    or " (geckolib)" in line.lower()):
                baseline.note("RUNTIME " + line)


def main():
    prepare()
    coexistence("FIRST", create=True)
    coexistence("RESTART", create=False)
    baseline.note("PASS exact pair with pinned mandatory Raid Dens dependencies: dedicated startup, "
                  "both dimensions, distinct raid block registries, Origins command and persistence")
    baseline.note("LIMIT registry fixture only; known ordinary dedicated Raid Bloom portal denial unresolved; "
                  "no player battle, full modpack, optional integrations or live server tested")


if __name__ == "__main__":
    main()
