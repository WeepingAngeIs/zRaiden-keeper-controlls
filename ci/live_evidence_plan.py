"""Validate immutable prior evidence before running only the missing live-client checks.

Hosted invocation::

    python3 ci/live_evidence_plan.py verify \
        --prior build/prior-green-evidence --delivery build/verified-product

The downloaded evidence, screenshots, reports and delivery identity files are read
only. Current validation is recorded separately in build/prior-evidence-reuse.json.
This command does not build, launch Minecraft, rerun tests, or create screenshots.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import re
import stat
import struct
import subprocess
import sys
from urllib.error import URLError
from urllib.request import Request, urlopen
import xml.etree.ElementTree as ET


ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "ci/live-evidence-source.json"
DESTINATION = ROOT / "build/prior-evidence-reuse.json"
COMPARED_PATHS = (
    "src/main", "src/test", "src/verification", "gradle.properties", "settings.gradle",
    "gradle/", "gradlew", "gradlew.bat", "ci/verify_artifact.py", "docs/preset-provenance.json",
)
INDEX_JOBS = {"build", "optional-dimensions", "visual-layout"}
API_JOBS = INDEX_JOBS | {"evidence-batch"}
HEADLESS_PHASES = {("build", "persist-write"), ("build", "persist-read"), ("optional-dimensions", "full")}
RUNTIME_PHASES = HEADLESS_PHASES | {("visual", "visual")}


def require(condition: bool, message: str) -> None:
    if not condition:
        raise ValueError(message)


def unique_keys(pairs: list[tuple]) -> dict:
    result = {}
    for key, value in pairs:
        require(key not in result, f"Duplicate JSON key: {key}")
        result[key] = value
    return result


def read_json(path: Path) -> dict:
    require(path.is_file() and not path.is_symlink(), f"Missing regular JSON file: {path.name}")
    require(path.stat().st_size <= 32 * 1024 * 1024, f"JSON file exceeds the evidence limit: {path.name}")
    value = json.loads(path.read_text(encoding="utf-8"), object_pairs_hook=unique_keys)
    require(isinstance(value, dict), f"Expected a JSON object: {path.name}")
    return value


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def git(*args: str) -> str:
    result = subprocess.run(["git", *args], cwd=ROOT, text=True, capture_output=True, check=False)
    require(result.returncode == 0, f"Git evidence comparison failed: {' '.join(args[:3])}")
    return result.stdout


def identity(source: dict) -> dict:
    return {key: source[key] for key in ("repository", "run_id", "run_url", "commit")}


def same_origin(actual: dict, expected: dict) -> bool:
    return isinstance(actual, dict) and all(actual.get(key) == expected[key] for key in ("run_id", "run_url", "commit"))


def context() -> tuple[dict, dict]:
    require(os.environ.get("GITHUB_ACTIONS") == "true"
            and os.environ.get("RUNNER_ENVIRONMENT") == "github-hosted"
            and os.environ.get("RUNNER_OS") == "Linux",
            "Run this verifier only on a Linux GitHub-hosted Actions runner.")
    source = read_json(SOURCE)
    require(source.get("schema_version") == 1, "Unsupported live-evidence pin schema.")
    require(tuple(source.get("compared_paths", ())) == COMPARED_PATHS, "Required production comparison paths changed.")
    repository = os.environ.get("GITHUB_REPOSITORY", "")
    require(repository.lower() == source["repository"].lower(), "The pinned evidence belongs to a different repository.")
    for original in (source, source["original_build"], source["original_capture"]):
        require(re.fullmatch(r"[0-9]+", original["run_id"]) is not None
                and re.fullmatch(r"[0-9a-f]{40}", original["commit"]) is not None,
                "Pinned run/commit identity is invalid.")
        require(original["run_url"] == f"https://github.com/{source['repository']}/actions/runs/{original['run_id']}",
                "Pinned run URL differs from its repository/run identity.")
    for value in (source["prior_index_sha256"], source["prior_checksums_sha256"], source["jar"]["sha256"]):
        require(re.fullmatch(r"[0-9a-f]{64}", value) is not None, "A pinned SHA-256 is malformed.")
    head = git("rev-parse", "--verify", "HEAD").strip()
    require(re.fullmatch(r"[0-9a-f]{40}", head) is not None and os.environ.get("GITHUB_SHA") == head,
            "Checked-out HEAD does not match this Actions run's commit.")
    run_id = os.environ.get("GITHUB_RUN_ID", "")
    require(re.fullmatch(r"[0-9]+", run_id) is not None, "Current Actions run ID is missing.")
    current = {"repository": source["repository"], "run_id": run_id, "commit": head,
               "run_url": f"https://github.com/{source['repository']}/actions/runs/{run_id}"}
    return source, current


def runtime_dependencies(text: str, source: dict) -> list[dict]:
    """Recognize the existing literal dependency DSL; unknown forms fail closed."""
    blocks = re.findall(r"(?ms)^dependencies \{\n(.*?)^\}", text)
    require(len(blocks) == 1, "Expected one explicit Gradle dependencies block.")
    result, optional, guards = [], False, 0
    for raw in blocks[0].splitlines():
        line = raw.strip()
        if not line or line.startswith("//"):
            continue
        if line == source["optional_condition"]:
            require(not optional, "Nested optional dependency guards are unsupported.")
            optional, guards = True, guards + 1
            continue
        if line == "}":
            require(optional, "Unrecognized dependency block closure.")
            optional = False
            continue
        require("{" not in line and "}" not in line, "An unrecognized conditional dependency declaration was added.")
        declaration = re.fullmatch(r"(implementation|runtimeOnly)\s+(['\"])([A-Za-z0-9_.:+-]+)\2", line)
        if declaration:
            result.append({"configuration": declaration.group(1), "coordinate": declaration.group(3),
                           "optional_dimensions": optional})
        else:
            require(re.search(r"\b(?:implementation|runtimeOnly)\b", line) is None,
                    "Production runtime dependencies must remain explicit pinned string declarations.")
    require(guards == 1 and not optional, "The native optional-dimensions dependency guard changed.")
    occurrences = re.findall(r"(?m)^\s*(?:implementation|runtimeOnly)\b[^\n]*", text)
    require(len(occurrences) == len(result), "A production dependency declaration moved outside the pinned block.")
    require(result == source["runtime_dependencies"], "Pinned runtime dependencies or their optional conditions changed.")
    require(re.findall(r"id 'net\.neoforged\.moddev' version '([^']+)'", text) == [source["moddev_version"]],
            "The ModDev plugin version changed.")
    require(re.findall(r"(?m)^\s+version\s*=\s*'([^']+)'\s*$", text) == [source["neoforge_version"]],
            "The NeoForge runtime version changed.")
    require(re.findall(r"toolchain\.languageVersion\s*=\s*JavaLanguageVersion\.of\((\d+)\)", text)
            == [source["java_language_version"]], "The Java language/toolchain version changed.")
    return result


def compare_inputs(source: dict) -> list[dict]:
    git("cat-file", "-e", source["commit"] + "^{commit}")
    difference = git("diff", "--name-only", "--no-ext-diff", source["commit"], "HEAD", "--", *COMPARED_PATHS)
    require(not difference.strip(), "Production, unit-test, probe or protected build inputs changed; prior evidence cannot be reused.")
    clean_paths = (*COMPARED_PATHS, "build.gradle", "ci/live_evidence_plan.py", "ci/live-evidence-source.json")
    require(not git("status", "--porcelain", "--untracked-files=all", "--", *clean_paths).strip(),
            "Compared source files are not a clean committed checkout.")
    original = runtime_dependencies(git("show", source["commit"] + ":build.gradle"), source)
    current = runtime_dependencies(git("show", "HEAD:build.gradle"), source)
    require(original == current, "Production dependency declarations differ from the original successful run.")
    return current


def api(source: dict, suffix: str) -> dict:
    token = os.environ.get("GH_TOKEN")
    require(bool(token), "GH_TOKEN is required to verify the original GitHub run and artifacts.")
    request = Request(f"https://api.github.com/repos/{source['repository']}/actions/{suffix}", headers={
        "Accept": "application/vnd.github+json", "Authorization": f"Bearer {token}",
        "X-GitHub-Api-Version": "2022-11-28", "User-Agent": "raidkeeper-live-evidence-verifier",
    })
    with urlopen(request, timeout=30) as response:
        value = json.load(response, object_pairs_hook=unique_keys)
    require(isinstance(value, dict), "GitHub returned an unexpected metadata document.")
    return value


def verify_remote(source: dict) -> tuple[dict, list[dict]]:
    run = api(source, f"runs/{source['run_id']}")
    require(str(run.get("id")) == source["run_id"] and run.get("head_sha") == source["commit"]
            and run.get("html_url") == source["run_url"] and run.get("status") == "completed"
            and run.get("conclusion") == "success", "The pinned canonical run is not the original completed successful run.")
    response = api(source, f"runs/{source['run_id']}/jobs?filter=latest&per_page=100")
    jobs = response.get("jobs", [])
    require(response.get("total_count") == len(jobs) and len(jobs) == len(API_JOBS)
            and {job.get("name") for job in jobs} == API_JOBS,
            "Original job metadata is incomplete or has an unexpected job set.")
    require(all(job.get("status") == "completed" and job.get("conclusion") == "success" for job in jobs),
            "An original canonical workflow job did not succeed.")
    artifacts = {}
    for role, pin in source["artifacts"].items():
        require(re.fullmatch(r"[0-9]+", pin["id"]) is not None, "Pinned artifact ID is malformed.")
        artifact = api(source, f"artifacts/{pin['id']}")
        origin = artifact.get("workflow_run", {})
        require(str(artifact.get("id")) == pin["id"] and artifact.get("name") == pin["name"]
                and artifact.get("expired") is False and artifact.get("digest") == pin["digest"]
                and str(origin.get("id")) == source["run_id"] and origin.get("head_sha") == source["commit"],
                f"Original {role} artifact is missing, expired or has different provenance.")
        artifacts[role] = {**pin, "expired": False, "run_id": source["run_id"], "commit": source["commit"]}
    return artifacts, [{"name": job["name"], "id": str(job["id"]), "conclusion": "success"} for job in jobs]


def input_directory(value: str) -> Path:
    supplied = Path(os.path.abspath(ROOT / value))
    require(supplied.is_relative_to(ROOT), "Evidence downloads must be inside the checkout.")
    cursor = ROOT
    for part in supplied.relative_to(ROOT).parts:
        cursor /= part
        require(not cursor.is_symlink(), "Evidence paths cannot contain symbolic links.")
    require(supplied.is_dir(), f"Downloaded evidence directory is missing: {supplied.name}")
    return supplied.resolve(strict=True)


def safe_relative(name: str) -> PurePosixPath:
    require(isinstance(name, str) and bool(name) and "\\" not in name
            and all(ord(character) >= 32 for character in name), "Unsafe evidence filename.")
    path = PurePosixPath(name)
    require(not path.is_absolute() and path.as_posix() == name
            and all(part not in {"", ".", ".."} for part in name.split("/")), "Evidence path escapes or ambiguously addresses its download.")
    return path


def inventory(directory: Path) -> dict[str, Path]:
    result = {}
    for folder, directories, names in os.walk(directory, followlinks=False):
        for name in directories + names:
            path = Path(folder) / name
            require(not path.is_symlink(), "Downloaded evidence contains a symbolic link.")
        for name in names:
            path = Path(folder) / name
            require(stat.S_ISREG(path.lstat().st_mode), "Downloaded evidence contains a nonregular file.")
            relative = path.relative_to(directory).as_posix()
            safe_relative(relative)
            result[relative] = path
    return result


def verify_manifest(prior: Path, source: dict) -> dict[str, dict]:
    files = inventory(prior)
    require("SHA256SUMS" in files and "index.json" in files, "The canonical evidence manifest/index is missing.")
    require(sha256(files["SHA256SUMS"]) == source["prior_checksums_sha256"], "The original checksum manifest changed.")
    require(sha256(files["index.json"]) == source["prior_index_sha256"], "The original evidence index changed.")
    declared = {}
    for line in files["SHA256SUMS"].read_text(encoding="utf-8").splitlines():
        match = re.fullmatch(r"([0-9a-f]{64})  (.+)", line)
        require(match is not None, "An original checksum line is malformed.")
        checksum, name = match.groups()
        safe_relative(name)
        require(name != "SHA256SUMS" and name not in declared, "Duplicate or self-referential evidence checksum.")
        declared[name] = checksum
    require(set(files) == set(declared) | {"SHA256SUMS"}, "Missing or unmanifested files exist in the canonical evidence download.")
    result = {}
    for name, expected in declared.items():
        require(sha256(files[name]) == expected, f"Original evidence bytes changed: {name}")
        result[name] = {"path": name, "bytes": files[name].stat().st_size, "sha256": expected}
    result["SHA256SUMS"] = {"path": "SHA256SUMS", "bytes": files["SHA256SUMS"].stat().st_size,
                            "sha256": source["prior_checksums_sha256"]}
    return result


def verify_delivery(delivery: Path, source: dict) -> list[dict]:
    files, jar = inventory(delivery), source["jar"]
    require(re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._+-]*\.jar", jar["filename"]) is not None, "Invalid pinned JAR filename.")
    require(set(files) == {jar["filename"], "SHA256SUMS", "commit.txt", "run.txt"}, "The original delivery file set changed.")
    require(files[jar["filename"]].stat().st_size == jar["bytes"] and sha256(files[jar["filename"]]) == jar["sha256"],
            "The supplied JAR differs from the original tested production archive.")
    original = source["original_build"]
    for name, value in (("commit.txt", original["commit"]), ("run.txt", original["run_url"]),
                        ("SHA256SUMS", f"{jar['sha256']}  {jar['filename']}")):
        require(files[name].read_bytes() == (value + "\n").encode("utf-8"), f"Original delivery {name} bytes changed.")
    return [{"path": name, "bytes": path.stat().st_size, "sha256": sha256(path)} for name, path in sorted(files.items())]


def runtime_identity(value: dict, source: dict, label: str) -> None:
    require(isinstance(value, dict) and value.get("schema_version") == 1 and value.get("verified") is True
            and value.get("validation_errors") == [] and not value.get("error"), f"Unverified original runtime: {label}")
    packaged = value.get("packaged_jar", {})
    require(all(packaged.get(key) == expected for key, expected in source["jar"].items())
            and packaged.get("expected_sha256") == source["jar"]["sha256"]
            and all(packaged.get(key) is True for key in ("origin_matches_expected", "resources_verified", "tests_excluded")),
            f"Original runtime does not establish the pinned packaged product: {label}")
    require(value.get("class_origins") and all(item.get("origin_matches_expected") is True for item in value["class_origins"]),
            f"Original class origins were not verified: {label}")
    require(value.get("resources") and all(item.get("matches_packaged_bytes") is True for item in value["resources"]),
            f"Original resource bytes were not verified: {label}")
    require(value.get("java", {}).get("matches_deployed_runtime") is True, f"Original Java identity was not verified: {label}")


def evidence_json(prior: Path, name: str, files: dict) -> dict:
    safe_relative(name)
    require(name in files, f"Referenced evidence is absent from the verified manifest: {name}")
    return read_json(prior / name)


def verify_index(prior: Path, source: dict, files: dict) -> tuple[dict, list[dict], list[dict]]:
    index = evidence_json(prior, "index.json", files)
    require(index.get("schema_version") == 3 and index.get("artifact_name") == source["artifacts"]["evidence"]["name"]
            and index.get("warnings") == [], "Original canonical index is incomplete or contains warnings.")
    require(index.get("current_run") == identity(source), "Original canonical evidence identity was relabelled.")
    jobs = index.get("jobs", {})
    require(set(jobs) == INDEX_JOBS and all(job.get("conclusion") == "success" and same_origin(job, source) for job in jobs.values()),
            "Original indexed job conclusions are not all successful.")
    indexed = index.get("files", [])
    require(len(indexed) == source["indexed_file_count"] and len({item["path"] for item in indexed}) == len(indexed),
            "The original indexed evidence file count changed.")
    require({item["path"] for item in indexed} == set(files) - {"index.json", "EVIDENCE.md", "SHA256SUMS"},
            "Indexed files and the verified checksum manifest disagree.")
    for item in indexed:
        require(all(item.get(key) == files[item["path"]][key] for key in ("bytes", "sha256")), "Indexed file identity differs from its bytes.")
    delivered = index.get("jar_delivery", {})
    require(delivered.get("available") is True and delivered.get("source_provenance_validated") is True
            and delivered.get("commit") == source["original_build"]["commit"]
            and delivered.get("run_url") == source["original_build"]["run_url"]
            and len(delivered.get("jars", [])) == 1
            and all(delivered["jars"][0].get(key) == expected for key, expected in source["jar"].items())
            and delivered["jars"][0].get("declared_checksum_matches") is True, "Canonical delivery identity differs from the original JAR.")
    base = index.get("base_evidence_source", {})
    require(base.get("validated") is True and same_origin(base.get("identity"), source["original_build"]),
            "Original base/restart report provenance was not retained.")
    provenance = evidence_json(prior, base["provenance_path"], files)
    require(provenance == base.get("provenance") and same_origin(provenance, source["original_build"])
            and provenance.get("current_run_id") == source["run_id"]
            and provenance.get("current_commit") == source["commit"], "Original build reuse provenance changed.")
    headless, seen = [], set()
    for report in index.get("headless_reports", []):
        key = (report["job"], report["phase"])
        require(key in HEADLESS_PHASES and key not in seen and report.get("status") == "passed" and not report.get("error"),
                "An original server report is missing, duplicated or not successful.")
        seen.add(key)
        require(same_origin(report.get("job_identity"), source["original_build"] if key[0] == "build" else source),
                "An original server report was attributed to a different run.")
        require(report.get("checks") and all(check.get("status") in {"passed", "skipped"} for check in report["checks"]),
                "An original server assertion failed or has an unknown status.")
        runtime_identity(report.get("runtime_identity"), source, f"{key[0]}/{key[1]}")
        require(report.get("report_paths"), "Original server report paths are missing.")
        for name in report["report_paths"]:
            actual = evidence_json(prior, name, files)
            require(all(actual.get(field) == report.get(field) for field in ("status", "phase", "checks", "runtime_identity")),
                    "A raw server report differs from the canonical index.")
            headless.append({**files[name], "job": key[0], "phase": key[1], "status": "passed"})
    require(seen == HEADLESS_PHASES, "Base, restart and optional-world reports are all required.")
    runtimes, seen = [], set()
    for item in index.get("runtime_identity_documents", []):
        actual = evidence_json(prior, item["path"], files)
        require(actual == item.get("document"), "A raw runtime identity differs from the canonical index.")
        value = actual.get("runtime_identity", actual)
        key = (item["source"], value.get("phase"))
        require(key in RUNTIME_PHASES and key not in seen, "Unexpected or repeated original runtime identity.")
        seen.add(key)
        runtime_identity(value, source, item["path"])
        runtimes.append({**files[item["path"]], "source": key[0], "phase": key[1], "verified": True})
    require(seen == RUNTIME_PHASES, "All four original runtime identity documents are required.")
    return index, headless, runtimes


def verify_visual(prior: Path, source: dict, files: dict, index: dict) -> list[dict]:
    visual, origin = index["visual"], source["original_capture"]
    require(visual.get("validated_complete_capture_set") is True and visual.get("required_scenario_count") == origin["scenario_count"],
            "The original nine-capture set was not validated.")
    report = evidence_json(prior, visual["report_path"], files)
    provenance = evidence_json(prior, visual["provenance_path"], files)
    reuse = evidence_json(prior, visual["reuse_provenance_path"], files)
    require(same_origin(provenance, origin) and provenance.get("reused") is False
            and provenance.get("job_conclusion") == "success" and provenance.get("capture_validated") is True
            and provenance.get("required_scenario_count") == origin["scenario_count"]
            and provenance == visual.get("original_capture_provenance"), "Original capture provenance was rewritten or is invalid.")
    require(same_origin(reuse, origin) and reuse.get("reused") is True and reuse.get("capture_validated") is True
            and reuse.get("source_artifact_id") == origin["source_artifact_id"]
            and reuse.get("verification_run_id") == source["run_id"] and reuse.get("verification_commit") == source["commit"]
            and reuse.get("original_provenance_sha256") == files[visual["provenance_path"]]["sha256"]
            and reuse.get("original_report_sha256") == files[visual["report_path"]]["sha256"]
            and reuse == visual.get("reuse_provenance") and visual.get("capture") == {**provenance, **reuse},
            "The canonical capture reuse chain is invalid.")
    require(report.get("passed") is True and report.get("fixtureOnly") is True and report.get("syntheticSettings") is True
            and report.get("worldOpened") is False and report.get("serverConnected") is False
            and type(report.get("networkActionsInvoked")) is int and report["networkActionsInvoked"] == 0,
            "The original visual report lost its successful disconnected-fixture scope.")
    runtime_identity(report.get("runtime_identity"), source, "original visual report")
    require(report.get("runtime_identity") == visual.get("runtime_identity"), "Original visual runtime identity differs from its index.")
    scenarios, indexed = report.get("scenarios", []), visual.get("scenarios", [])
    require(len(scenarios) == len(indexed) == origin["scenario_count"], "Exactly nine original visual scenarios are required.")
    validated, seen = [], set()
    for scenario, entry in zip(scenarios, indexed, strict=True):
        require(all(entry.get(key) == value for key, value in scenario.items()), "A visual scenario differs from its raw report.")
        filename = scenario.get("screenshot", "")
        require(re.fullmatch(r"[A-Za-z0-9_-][A-Za-z0-9._-]*\.png", filename) is not None, "Unsafe original screenshot filename.")
        name = "visual/screenshots/" + filename
        require(name not in seen and name in files and entry.get("screenshot_path") == name
                and entry.get("screenshot_sha256") == files[name]["sha256"], "Original screenshot identity is missing or ambiguous.")
        seen.add(name)
        with (prior / name).open("rb") as stream:
            header = stream.read(33)
        require(len(header) == 33 and header[:16] == b"\x89PNG\r\n\x1a\n\x00\x00\x00\rIHDR", "An original screenshot is not a valid PNG header.")
        width, height = struct.unpack(">II", header[16:24])
        require(width == scenario.get("actualFramebufferWidth") and height == scenario.get("actualFramebufferHeight")
                and width > 0 and height > 0, "Original screenshot dimensions differ from their report.")
        validated.append({**files[name], "name": scenario["name"], "width": width, "height": height, "capture": origin})
    require(seen == {item["path"] for item in index["files"] if item["kind"] == "screenshot"},
            "Unexpected or missing PNGs exist in the canonical screenshot set.")
    return validated


def verify_units(prior: Path, source: dict, files: dict, index: dict) -> int:
    count = 0
    suites = index.get("junit_suites", [])
    require(bool(suites), "Original JUnit reports are missing.")
    for suite in suites:
        name = suite["report_path"]
        safe_relative(name)
        require(name in files and same_origin(suite.get("job_identity"), source["original_build"]), "Original unit-test provenance changed.")
        root = ET.parse(prior / name).getroot()
        require(root.tag == "testsuite" and all(int(root.get(key, "-1")) == 0 for key in ("failures", "errors", "skipped"))
                and all(case.get("status") == "passed" for case in suite.get("cases", [])), "An original unit-test suite did not pass.")
        tests = int(root.get("tests", "0"))
        require(tests == len(root.findall("testcase")) == len(suite["cases"]), "Original JUnit case counts disagree.")
        count += tests
    require(count == source["unit_test_count"], "The original passing unit-test count changed.")
    return count


def verify(args: argparse.Namespace) -> None:
    source, current = context()
    dependencies = compare_inputs(source)
    prior, delivery = input_directory(args.prior), input_directory(args.delivery)
    require(prior != delivery and prior not in delivery.parents and delivery not in prior.parents,
            "The prior bundle and delivery must be separate downloads.")
    require(DESTINATION.parent.resolve().is_relative_to(ROOT) and not DESTINATION.is_symlink()
            and not DESTINATION.is_relative_to(prior) and not DESTINATION.is_relative_to(delivery),
            "The reuse sidecar must be separate from every original artifact.")
    DESTINATION.unlink(missing_ok=True)
    artifacts, jobs = verify_remote(source)
    files = verify_manifest(prior, source)
    delivery_files = verify_delivery(delivery, source)
    index, headless, runtimes = verify_index(prior, source, files)
    screenshots = verify_visual(prior, source, files, index)
    units = verify_units(prior, source, files, index)
    result = {
        "schema_version": 1, "verified": True, "reused": True, "repository": source["repository"],
        "current_run": current, "original_run": identity(source), "original_build": source["original_build"],
        "original_capture": source["original_capture"], "artifacts": artifacts, "original_jobs": jobs,
        "jar": source["jar"], "prior_index_sha256": source["prior_index_sha256"],
        "prior_checksums_sha256": source["prior_checksums_sha256"], "input_comparison_verified": True,
        "compared_paths": list(COMPARED_PATHS), "runtime_dependencies": dependencies,
        "validated_headless_reports": headless, "validated_runtime_documents": runtimes,
        "validated_visual_scenarios": screenshots, "validated_unit_tests": units,
        "validated_files": [files[name] for name in sorted(files)], "delivery_identity_files": delivery_files,
        "original_files_unchanged": True,
        "scope": "Original successful evidence and archive validated without rebuilding, rerunning tests or recapturing images. Original provenance remains unchanged. New connected-client outcomes are recorded separately.",
    }
    DESTINATION.parent.mkdir(parents=True, exist_ok=True)
    temporary = DESTINATION.with_suffix(".json.tmp")
    require(not temporary.is_symlink(), "Reuse sidecar temporary path cannot be a symbolic link.")
    temporary.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    temporary.replace(DESTINATION)
    print(json.dumps({"verified": True, "original_run": source["run_url"], "jar": source["jar"],
                      "validated_files": len(files), "original_screenshots": len(screenshots),
                      "sidecar": DESTINATION.relative_to(ROOT).as_posix()}, indent=2))


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    record = commands.add_parser("verify", help="Verify pinned existing evidence and write a separate reuse record.")
    record.add_argument("--prior", required=True)
    record.add_argument("--delivery", required=True)
    args = parser.parse_args()
    verify(args)


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, KeyError, TypeError, AttributeError, URLError, ET.ParseError) as error:
        print(f"Live evidence reuse error: {error}", file=sys.stderr)
        sys.exit(1)
