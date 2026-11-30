"""Hosted-only continuation of an already successful build and base verification.

This does not build or rerun tests. A source difference, missing original artifact,
failed original job, or identity mismatch stops the continuation. Old reports and
delivery identity files are never rewritten to claim the current commit.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
from urllib.error import URLError
from urllib.request import Request, urlopen
import xml.etree.ElementTree as ET


ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "ci/base-evidence-source.json"
COMPARED_PATHS = (
    "src/main", "src/test", "src/verification", "build.gradle", "settings.gradle",
    "gradle.properties", "gradle/", "gradlew", "gradlew.bat",
    "ci/verify_artifact.py", "docs/preset-provenance.json",
)


def require(condition: bool, message: str) -> None:
    if not condition:
        raise ValueError(message)


def git(*args: str) -> subprocess.CompletedProcess[str]:
    return subprocess.run(["git", *args], cwd=ROOT, text=True, capture_output=True, check=False)


def context() -> tuple[dict, dict]:
    require(os.environ.get("GITHUB_ACTIONS") == "true", "Run this script only in hosted GitHub Actions.")
    source = json.loads(SOURCE.read_text(encoding="utf-8"))
    require(source.get("schema_version") == 1, "Unsupported base-evidence source schema.")
    require(tuple(source.get("compared_paths", ())) == COMPARED_PATHS,
            "The base comparison must retain every required input path.")
    require(source.get("job_conclusion") == "success", "The pinned base job must have succeeded.")
    for field in ("run_id", "source_artifact_id", "jar_artifact_id"):
        require(re.fullmatch(r"[0-9]+", str(source.get(field, ""))) is not None, f"Invalid pinned {field}.")
    require(re.fullmatch(r"[0-9a-f]{40}", source.get("commit", "")) is not None, "Invalid pinned source commit.")
    repository = os.environ.get("GITHUB_REPOSITORY", "")
    require(repository.lower() == source["repository"].lower(), "The pinned build belongs to a different repository.")
    require(source["run_url"] == f"https://github.com/{source['repository']}/actions/runs/{source['run_id']}",
            "Pinned run URL does not match its identity.")
    head = git("rev-parse", "--verify", "HEAD")
    require(head.returncode == 0 and re.fullmatch(r"[0-9a-f]{40}", head.stdout.strip()) is not None,
            "Cannot resolve the continuation commit.")
    current_run = os.environ.get("GITHUB_RUN_ID", "")
    require(re.fullmatch(r"[0-9]+", current_run) is not None, "GITHUB_RUN_ID is missing.")
    current = {"run_id": current_run, "commit": head.stdout.strip(),
               "run_url": f"https://github.com/{repository}/actions/runs/{current_run}"}
    return source, current


def compare_inputs(source: dict) -> None:
    exists = git("cat-file", "-e", source["commit"] + "^{commit}")
    require(exists.returncode == 0, "Pinned build commit is unavailable; checkout full history.")
    difference = git("diff", "--quiet", "--no-ext-diff", source["commit"], "HEAD", "--", *COMPARED_PATHS)
    require(difference.returncode == 0,
            "Production, unit-test, probe, or build inputs differ from the pinned successful run; "
            "reuse is rejected and this continuation does not rebuild automatically.")
    working_tree = git("status", "--porcelain", "--untracked-files=all", "--", *COMPARED_PATHS)
    require(working_tree.returncode == 0 and not working_tree.stdout.strip(),
            "Compared input files are not verifiably clean.")


def plan() -> None:
    source, _ = context()
    compare_inputs(source)
    values = {"reuse": "true", "source_run": source["run_id"], "source_run_url": source["run_url"],
              "source_commit": source["commit"], "source_artifact": source["source_artifact"],
              "source_artifact_id": source["source_artifact_id"], "jar_artifact": source["jar_artifact"],
              "jar_artifact_id": source["jar_artifact_id"], "input_comparison_verified": "true"}
    output = os.environ.get("GITHUB_OUTPUT")
    require(bool(output), "GITHUB_OUTPUT is required.")
    with Path(output).open("a", encoding="utf-8") as stream:
        for name, value in values.items():
            require("\n" not in value and "\r" not in value, "Plan outputs must fit on one line.")
            stream.write(f"{name}={value}\n")
    print(json.dumps(values, indent=2))


def api(source: dict, suffix: str) -> dict:
    token = os.environ.get("GH_TOKEN")
    require(bool(token), "GH_TOKEN is required for original-run verification.")
    request = Request(f"https://api.github.com/repos/{source['repository']}/actions/{suffix}",
                      headers={"Accept": "application/vnd.github+json", "Authorization": f"Bearer {token}",
                               "X-GitHub-Api-Version": "2022-11-28", "User-Agent": "raidkeeper-evidence-continuation"})
    with urlopen(request, timeout=30) as response:
        return json.load(response)


def sha256(path: Path) -> str:
    value = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            value.update(block)
    return value.hexdigest()


def verify(args: argparse.Namespace) -> None:
    source, current = context()
    compare_inputs(source)
    base = Path(args.base_evidence).resolve()
    delivery = Path(args.delivery).resolve()
    require(base.is_dir() and delivery.is_dir(), "Both original artifact downloads are required.")
    destination = base / "build-evidence-provenance.json"
    destination.unlink(missing_ok=True)

    original_run = api(source, f"runs/{source['run_id']}")
    require(original_run.get("head_sha") == source["commit"], "Original workflow run has a different commit.")
    jobs = api(source, f"runs/{source['run_id']}/jobs?filter=latest&per_page=100").get("jobs", [])
    original_jobs = [job for job in jobs if job.get("name") == source["job_name"]]
    require(len(original_jobs) == 1 and original_jobs[0].get("status") == "completed"
            and original_jobs[0].get("conclusion") == "success", "Original base job did not complete successfully.")
    artifacts = api(source, f"runs/{source['run_id']}/artifacts?per_page=100").get("artifacts", [])
    for name_field, id_field in (("source_artifact", "source_artifact_id"), ("jar_artifact", "jar_artifact_id")):
        matches = [artifact for artifact in artifacts if str(artifact.get("id")) == source[id_field]]
        require(len(matches) == 1 and matches[0].get("name") == source[name_field]
                and matches[0].get("expired") is False, "An original artifact is missing, expired, or has a different identity.")

    jar = source["jar"]
    require(re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._+-]*\.jar", jar.get("filename", "")) is not None,
            "Invalid product filename.")
    products = list(delivery.glob("*.jar"))
    product = delivery / jar["filename"]
    require(len(products) == 1 and products[0] == product and product.is_file() and not product.is_symlink(),
            "Delivery must contain only the pinned production JAR.")
    require(product.stat().st_size == jar["bytes"] and sha256(product) == jar["sha256"],
            "Downloaded production JAR differs from the already-tested archive.")
    require((delivery / "commit.txt").read_text(encoding="utf-8").strip() == source["commit"],
            "Original delivery commit was changed.")
    require((delivery / "run.txt").read_text(encoding="utf-8").strip() == source["run_url"],
            "Original delivery run was changed.")
    sums = (delivery / "SHA256SUMS").read_text(encoding="utf-8").splitlines()
    require(len(sums) == 1 and sums[0].split() == [jar["sha256"], jar["filename"]],
            "Original delivery checksum manifest differs from the pinned JAR.")

    reports = []
    for filename, phase in (("integration.json", "persist-write"), ("restart.json", "persist-read")):
        matches = [path for path in base.rglob(filename) if path.is_file() and not path.is_symlink()]
        require(len(matches) == 1, f"Exactly one original {filename} is required.")
        path = matches[0]
        report = json.loads(path.read_text(encoding="utf-8"))
        require(report.get("status") == "passed" and report.get("phase") == phase,
                f"Original {phase} report did not pass.")
        runtime = report.get("runtime_identity", {})
        loaded_jar = runtime.get("packaged_jar", {})
        require(runtime.get("verified") is True and all(loaded_jar.get(key) == jar[key]
                for key in ("filename", "bytes", "sha256")), f"Original {phase} did not verify this production JAR.")
        require(all(loaded_jar.get(key) is True for key in
                    ("origin_matches_expected", "resources_verified", "tests_excluded")),
                f"Original {phase} did not establish packaged code/resource origin.")
        reports.append({"path": path.relative_to(base).as_posix(), "phase": phase,
                        "status": "passed", "sha256": sha256(path)})
    unit_reports = list(base.rglob("TEST-*.xml"))
    require(bool(unit_reports), "Original unit-test reports are missing.")
    unit_count = 0
    for path in unit_reports:
        require(not path.is_symlink(), "Original unit report cannot be a symbolic link.")
        suite = ET.parse(path).getroot()
        require(suite.tag == "testsuite" and int(suite.get("failures", "-1")) == 0
                and int(suite.get("errors", "-1")) == 0, "An original unit-test suite did not pass.")
        unit_count += int(suite.get("tests", "0"))
    require(unit_count > 0, "Original unit-test reports contain no tests.")

    provenance = {"schema_version": 1, "repository": source["repository"], "run_id": source["run_id"],
                  "run_url": source["run_url"], "commit": source["commit"], "job_name": source["job_name"],
                  "job_conclusion": "success", "reused": True, "input_comparison_verified": True,
                  "source_artifact": source["source_artifact"], "source_artifact_id": source["source_artifact_id"],
                  "original_artifact_ids": {"build_evidence": source["source_artifact_id"],
                                            "test_jar": source["jar_artifact_id"]},
                  "compared_paths": list(COMPARED_PATHS), "jar": jar, "validated_reports": reports,
                  "validated_unit_tests": unit_count, "scope": source["scope"],
                  "current_run_id": current["run_id"], "current_run_url": current["run_url"],
                  "current_commit": current["commit"]}
    temporary = destination.with_suffix(".json.tmp")
    temporary.write_text(json.dumps(provenance, indent=2) + "\n", encoding="utf-8")
    temporary.replace(destination)
    print(json.dumps(provenance, indent=2))


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("plan", help="Require unchanged inputs and publish original artifact identities.")
    record = commands.add_parser("verify", help="Verify original successful evidence and add a provenance sidecar.")
    record.add_argument("--delivery", required=True)
    record.add_argument("--base-evidence", required=True)
    args = parser.parse_args()
    if args.command == "plan":
        plan()
    else:
        verify(args)


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, KeyError, TypeError, URLError, ET.ParseError) as error:
        print(f"Base evidence reuse error: {error}", file=sys.stderr)
        sys.exit(1)
