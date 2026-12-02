"""Recover immutable hosted evidence without passing a failed visual check.

Artifact integrity/provenance analysis only: no compilation, Java/Minecraft
launch, gameplay tests, or screenshot creation/editing.
"""
import argparse
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import shutil
import tomllib
import zipfile

from live_evidence_plan import ROOT, COMPARED_PATHS, api, git, inventory, read_json, require, safe_relative, sha256
from collect_adventure_evidence import MODS
from collect_adventure_continuation import HASHES
from collect_ui_evidence import png_rgb, margins


def verified_files(directory, expected):
    actual = inventory(directory)
    require(set(actual) == set(expected), "Evidence inventory differs")
    for name, path in actual.items():
        require(sha256(path) == expected[name], "Original bytes differ: " + name)
    return actual


def remote_sources(pins):
    verified, runs = {}, {}
    for role, pin in pins["sources"].items():
        run_id = pin["run_id"]
        if run_id not in runs:
            run = api(pins, f"runs/{run_id}")
            jobs = api(pins, f"runs/{run_id}/jobs?filter=latest&per_page=100")
            require(run.get("head_sha") == pin["commit"] and run.get("status") == "completed"
                    and run.get("conclusion") == "failure" and run.get("head_branch") == pins["branch"],
                    "Original completed run identity differs")
            require(jobs.get("total_count") == len(jobs.get("jobs", []))
                    and {j["name"]: j["conclusion"] for j in jobs["jobs"]} == pin["jobs"]
                    and all(j["status"] == "completed" for j in jobs["jobs"]),
                    "Original job outcomes differ")
            runs[run_id] = {"run_id": run_id, "commit": pin["commit"], "url": run["html_url"],
                           "conclusion": run["conclusion"],
                           "jobs": [{"id": str(j["id"]), "name": j["name"], "conclusion": j["conclusion"]}
                                    for j in jobs["jobs"]]}
        artifact = api(pins, f"artifacts/{pin['artifact_id']}")
        origin = artifact.get("workflow_run", {})
        require(str(artifact.get("id")) == pin["artifact_id"] and artifact.get("name") == pin["artifact_name"]
                and artifact.get("size_in_bytes") == pin["zip_bytes"]
                and artifact.get("digest") == "sha256:" + pin["zip_sha256"]
                and artifact.get("expired") is False and str(origin.get("id")) == run_id
                and origin.get("head_sha") == pin["commit"], "Original artifact metadata differs: " + role)
        verified[role] = {"run": runs[run_id], "artifact": pin}
    return verified


def check_runtime(report, pin, jar, repository):
    require(report.get("passed") is True and report.get("scenario") == "compact_scroll_unhovered"
            and report.get("repository") == repository and report.get("run_id") == pin["run_id"]
            and report.get("commit") == pin["commit"] and report.get("product_sha256") == jar["sha256"],
            "Original runtime report identity differs")
    identity = report["runtime_identity"]
    java, mods, archive = identity["java"], identity["loaded_mods"], identity["packaged_jar"]
    require(identity.get("verified") is True and java.get("runtime_version") == "21.0.13.1+2-LTS"
            and java.get("specification_version") == "21" and java.get("matches_deployed_runtime") is True
            and all(mods.get(k, {}).get("version") == v
                    for k, v in {**MODS, "raidkeeper": "0.1.0-beta.3"}.items())
            and all(mods.get(k, {}).get("sha256") == v for k, v in HASHES.items())
            and all(archive.get(k) == v for k, v in jar.items())
            and all(archive.get(k) is True for k in ("origin_matches_expected", "resources_verified", "tests_excluded")),
            "Exact original packaged runtime differs")
    return {"validated": True, "java": java,
            "mods": {k: {"version": v["version"], "sha256": v.get("sha256")} for k, v in mods.items()},
            "packaged_jar": archive}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("source", "raw", "earlier", "delivery", "output"):
        parser.add_argument("--" + name, type=Path, required=True)
    args = parser.parse_args()
    require(os.environ.get("GITHUB_ACTIONS") == "true" and os.environ.get("RUNNER_ENVIRONMENT") == "github-hosted"
            and os.environ.get("RUNNER_OS") == "Linux", "Standard hosted evidence analysis only")
    pins = read_json(ROOT / "ci/ui-evidence-recovery-source.json")
    require(os.environ.get("GITHUB_REPOSITORY") == pins["repository"]
            and os.environ.get("GITHUB_REF") == "refs/heads/" + pins["branch"],
            "Only the existing authorized repository and branch")
    current = {"repository": pins["repository"], "run_id": os.environ["GITHUB_RUN_ID"], "commit": os.environ["GITHUB_SHA"]}
    current["run_url"] = f"https://github.com/{pins['repository']}/actions/runs/{current['run_id']}"
    require(git("rev-parse", "HEAD").strip() == current["commit"], "Checkout identity differs")
    require(not git("diff", "--name-only", pins["source_commit"], "HEAD", "--", "src", "build.gradle",
                    *COMPARED_PATHS, "ci/collect_ui_evidence.py", "ci/collect_ui_compact_evidence.py").strip(),
            "Product, runtime, fixture or original analysis changed")
    sources = remote_sources(pins)
    source, raw, earlier, delivery, output = (
        getattr(args, name).resolve() for name in ("source", "raw", "earlier", "delivery", "output"))
    require(all(p != output and p not in output.parents and output not in p.parents
                for p in (source, raw, earlier, delivery)), "Separate evidence destination required")
    require(not output.exists() or not any(output.iterdir()), "Evidence destination must start empty")
    pin = pins["sources"]["source"]
    require(sha256(source / "index.json") == pin["index_sha256"]
            and sha256(source / "SHA256SUMS") == pin["checksums_sha256"], "Original source index or manifest differs")
    expected = {}
    for line in (source / "SHA256SUMS").read_text().splitlines():
        digest, name = line.split("  ", 1)
        safe_relative(name)
        require(name not in expected and len(digest) == 64, "Invalid original manifest")
        expected[name] = digest
    expected["SHA256SUMS"] = pin["checksums_sha256"]
    original_files = verified_files(source, expected)
    require(len(original_files) == pin["file_count"] == 351, "Original batch incomplete")
    require(len(inventory(source / "original-ui")) == 327, "Earlier batch incomplete")
    raw_files = {}
    for role, directory in (("raw", raw), ("earlier", earlier)):
        items = pins["sources"][role]["files"]
        raw_files[role] = verified_files(directory, {x["path"]: x["sha256"] for x in items})
        require(len(items) == len(raw_files[role]) == 20
                and all(raw_files[role][x["path"]].stat().st_size == x["bytes"] for x in items),
                "Original capture artifact incomplete")
    require(set(raw_files["raw"]) == set(inventory(source / "compact-visual"))
            and all(sha256(path) == sha256(source / "compact-visual" / name) for name, path in raw_files["raw"].items()),
            "Consolidation did not preserve the raw capture artifact")

    jar = pins["jar"]
    archive = delivery / jar["filename"]
    require(archive.stat().st_size == jar["bytes"] and sha256(archive) == jar["sha256"], "Existing product archive differs")
    with zipfile.ZipFile(archive) as product:
        metadata = tomllib.loads(product.read("META-INF/neoforge.mods.toml").decode())
    ranges = {d["modId"]: d["versionRange"] for d in metadata["dependencies"]["raidkeeper"]}
    require(ranges == {"minecraft": "[1.21.1]", "neoforge": "[21.1.249]", "cobblemon": "[1.8.4+1.21.1]",
                       "cobblemonraiddens": "[0.14.2+1.21.1]", "cloth_config": "[15.0.140,16)"},
            "Packaged dependency ranges differ")
    require(read_json(delivery / "build-identity.json") == read_json(source / "original-ui/product/build-identity.json"),
            "Original build identity differs")
    identities, captures = {}, []
    for role, directory in (("raw", raw), ("earlier", earlier)):
        origin = pins["sources"][role]
        identities[role] = {}
        for side in ("client", "server"):
            report = read_json(directory / f"{side}-results.json")
            identities[role][side] = check_runtime(report, origin, jar, pins["repository"])
        client = read_json(directory / "client-results.json")
        require({c["screenshot"] for c in client["scenarios"]} == {
            "ui-08-compact-clear-world.png", "ui-09-compact-clear-scrolled.png"}, "Unexpected original capture set")
        for capture in client["scenarios"]:
            path = directory / "screenshots" / capture["screenshot"]
            require(sha256(path) == capture["sha256"] and path.stat().st_size == capture["bytes"]
                    and capture.get("run_id") == origin["run_id"] and capture.get("commit") == origin["commit"]
                    and capture.get("product_sha256") == jar["sha256"] and capture.get("client_connected") is True,
                    "Original screenshot provenance differs")
            prefix = "source-46947390411/compact-visual" if role == "raw" else "source-46946663801"
            captures.append({k: capture[k] for k in ("screenshot", "run_id", "commit", "sha256", "bytes")}
                            | {"path": prefix + "/screenshots/" + capture["screenshot"], "tested_jar": jar,
                               "original_bytes_preserved": True,
                               "tooltip_free_scrolled_view": False})

    index = read_json(source / "index.json")
    require(index["jar"] == jar and index.get("ui_complete") is False and index.get("compact_visual_complete") is False
            and index.get("compact_job_conclusion") == "success" and len(index.get("warnings", [])) == 1,
            "Original result scope differs")
    client = read_json(raw / "client-results.json")
    observation = client["settings"]["compact_visual"]["observation"]
    require(observation.get("pointer_x") == observation.get("pointer_y") == 4.0, "Original GLFW observation differs")
    capture = next(c for c in client["scenarios"] if c["screenshot"].endswith("scrolled.png"))
    failure = None
    try:
        margins(png_rgb(raw / "screenshots/ui-08-compact-clear-world.png"),
                png_rgb(raw / "screenshots/ui-09-compact-clear-scrolled.png"), capture)
    except RuntimeError as error:
        failure = str(error)
    require(failure is not None and index["warnings"] == ["Focused exposed-world comparison: " + failure],
            "Original failed visual comparison was not reproduced from its bytes")
    require(sha256(raw / "screenshots/ui-09-compact-clear-scrolled.png") ==
            sha256(earlier / "screenshots/ui-09-compact-clear-scrolled.png") ==
            sha256(source / "original-ui/ui-client/screenshots/ui-03-compact-scrolled.png"),
            "Original tooltip frame byte identity differs")
    original_ui = read_json(source / "original-ui/index.json")
    require(len(original_ui["ui"]["outside_world_comparisons"]) == 8
            and all(c["passed"] is True for c in original_ui["ui"]["outside_world_comparisons"]),
            "Prior passing visual comparisons differ")

    output.mkdir(parents=True, exist_ok=True)
    files = []
    for prefix, entries in (("source-46947390411", original_files), ("source-46946663801", raw_files["earlier"])):
        for name, path in sorted(entries.items()):
            target = output / prefix / name
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(path, target)
            require(sha256(target) == sha256(path), "Evidence copy changed bytes")
            files.append({"path": target.relative_to(output).as_posix(), "bytes": target.stat().st_size,
                          "sha256": sha256(target), "kind": "unchanged-original-evidence"})
    limitations = [
        "This run verifies and reconstructs evidence only. No Java/Minecraft launch, compilation, UI or gameplay test, new screenshot, product rebuild or additional JAR delivery.",
        "Both original compact-visual jobs passed their recorded assertions. Their original scrolled PNGs visibly retain the tier-help tooltip and are byte-identical to the original hovered frame from run 46940652663. Their GLFW (4,4) check is insufficient evidence of the rendered screen's hover state. The precise native input cause was not established.",
        "Consolidation preserved all 20 raw files correctly. It failed the unchanged >=98% exposed-world gate: the left strip matched only 84.74326599326599%. The failure remains unresolved; assembly success does not certify the tooltip-free scenario or complete UI acceptance.",
        "The misleading original clear/unhovered names and report assertions are retained as historical bytes, not adopted as conclusions. No tooltip-free scrolled capture exists in either downloaded follow-up artifact. No screenshot is edited, masked, renamed or attributed to this recovery run.",
        "The 327-file earlier UI batch and its 289-file gameplay batch remain unchanged inside the 351-file source. Prior gameplay retains its actual beta.2 JAR/run scope; all 54 non-screen product entries were byte-identical in beta.3. No previous passing case is repeated.",
        "Reconnect/cleanup is deferred because the requested evidence-close condition remains unmet. Current/private Unyielding preset and custom Carry On parity remain unverified; neither input is imported or inferred.",
        "Only existing approved artifact bytes and metadata are used. Standard free GitHub-hosted evidence assembly, no TEST/live/PC changes, installation, paid runner, new private input, merge or release. No worlds, real player data, secrets or upstream asset archives are added.",
    ]
    result = {"schema_version": 13, "artifact_name": "Raid-Den-Keeper-Controls-test-evidence",
              "generated_at_utc": datetime.now(timezone.utc).isoformat(), "current_run": current,
              "execution_scope": "evidence_reconstruction_only", "evidence_reconstructed": True,
              "ui_complete": False, "compact_visual_complete": False, "reconnect_eligible": False,
              "new_game_executions": 0, "new_screenshots": 0, "jar": jar, "dependency_ranges": ranges,
              "source_metadata": sources, "runtime_identities": identities, "original_screenshots": captures,
              "source_files_preserved": 351, "earlier_followup_files_preserved": 20,
              "raw_files_preserved_without_assembly_changes": 20, "prior_passing_world_comparisons": 8,
              "original_visual_failure": failure, "unhovered_assertion_supported": False,
              "warnings": ["Required tooltip-free compact scrolled original is unavailable; visual acceptance remains incomplete."],
              "limitations": limitations, "files": files}
    (output / "index.json").write_text(json.dumps(result, indent=2) + "\n")
    lines = ["# Keeper evidence reconstruction", "",
             "**Evidence assembly is complete; compact visual acceptance remains unresolved.**", "",
             f"Evidence-only recovery: {current['run_url']} at `{current['commit']}`.", "",
             "This run did not launch Minecraft, rebuild a JAR, rerun tests or capture images.", "",
             f"Candidate: `{jar['filename']}`, **{jar['bytes']} bytes**, SHA-256 `{jar['sha256']}`.", "",
             "Original build: https://github.com/WeepingAngeIs/zRaiden-keeper-controlls/actions/runs/46940652663",
             "at `43397b5e61bb79fec4aad804d716f1c065d1527d`; delivery artifact `15639792205`.", "",
             "## Why the original consolidation failed", "",
             "The raw capture and consolidated capture are identical. The compact scrolled image still contains the tier-help tooltip. The unchanged left-margin comparison matches 84.74326599326599%, below its 98% requirement. Both original client jobs checked the GLFW cursor at (4,4), but that alone did not establish an unhovered rendered screen. The exact native input cause is unverified.", "",
             "All original reports, including their unsupported unhovered assertion, remain unchanged below. This index corrects the interpretation without changing the historical records or passing the failed gate.", "",
             "## Original in-game captures", "",
             "| Scenario | Actual capture run | Original file |", "| --- | --- | --- |",
             "| Normal settings, previously passed | 46940652663 | [Original](source-46947390411/original-ui/ui-client/screenshots/ui-02-normal-settings.png) |",
             "| Compact settings, previously passed | 46940652663 | [Original](source-46947390411/original-ui/ui-client/screenshots/ui-02-compact-settings.png) |",
             "| Compact world reference | 46947390411 | [Original](source-46947390411/compact-visual/screenshots/ui-08-compact-clear-world.png) |",
             "| Compact scrolled, tooltip still visible; unresolved | 46947390411 | [Original](source-46947390411/compact-visual/screenshots/ui-09-compact-clear-scrolled.png) |",
             "| Earlier compact scrolled, identical tooltip; unresolved | 46946663801 | [Original](source-46946663801/screenshots/ui-09-compact-clear-scrolled.png) |", "",
             "## Scope and remaining gaps", ""]
    lines += ["- " + limit for limit in limitations]
    lines += ["", "Exact client/server runtime identities and source job/artifact pins are in index.json. Both ran Minecraft 1.21.1, NeoForge 21.1.249, Temurin 21.0.13.1+2-LTS, Cobblemon 1.8.4+1.21.1, Raid Dens 0.14.2+1.21.1 and the approved official Carry On 2.2.6 archive; this does not establish custom Carry On parity.", "",
              "The original 351 files plus the earlier follow-up's 20 files are unchanged. SHA256SUMS covers every bundled file except itself. Earlier headless checks retain logs/results and have no screenshots; separate visual demos keep their original limited scope.", ""]
    (output / "EVIDENCE.md").write_text("\n".join(lines))
    (output / "SHA256SUMS").write_text("\n".join(
        f"{sha256(path)}  {name}" for name, path in sorted(inventory(output).items())) + "\n")
    print(json.dumps({"evidence_reconstructed": True, "ui_complete": False, "source_files_preserved": 351,
                      "earlier_followup_files_preserved": 20, "new_game_executions": 0, "new_screenshots": 0,
                      "jar": jar, "unresolved": result["warnings"]}, indent=2))
    print("::warning::Evidence recovered; the original tooltip-free visual check remains unresolved. No game tests ran.")
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        Path(os.environ["GITHUB_STEP_SUMMARY"]).write_text("\n".join(lines))


if __name__ == "__main__":
    main()
