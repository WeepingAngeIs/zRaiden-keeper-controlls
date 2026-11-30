"""Hosted-only visual capture planning and honest original-capture provenance.

This script does not render, build, download, or alter screenshots. This
continuation requires all production, visual-fixture, build and specified
runtime/render inputs to match the pinned successful capture; otherwise planning
fails without scheduling another render. Both entry points reject local execution.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import struct
import subprocess
import sys


ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "ci/visual-evidence-source.json"
REQUIRED_SCENARIO_COUNT = 9
COMPARED_PATHS = (
    "src/main", "src/visualtest", "src/verification", "build.gradle", "settings.gradle",
    "gradle.properties", "gradle/",
)
WORKFLOW_PATH = ".github/workflows/hosted-verification.yml"
WORKFLOW_SCALARS = (
    "env.KEEPER_JDK_URL",
    "env.KEEPER_JDK_SHA256",
    "jobs.visual-layout.env.LIBGL_ALWAYS_SOFTWARE",
)
CONCLUSIONS = ("success", "failure", "cancelled", "skipped", "timed_out", "action_required", "neutral", "unknown")


def require(condition: bool, message: str) -> None:
    if not condition:
        raise ValueError(message)


def git(*args: str) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        ["git", *args], cwd=ROOT, text=True, capture_output=True, check=False,
    )


def context() -> tuple[dict, str, str]:
    require(os.environ.get("GITHUB_ACTIONS") == "true", "Run this script only in hosted GitHub Actions.")
    source = json.loads(SOURCE.read_text(encoding="utf-8"))
    require(source.get("schema_version") == 1, "Unsupported visual capture source schema.")
    require(tuple(source.get("compared_paths", ())) == COMPARED_PATHS, "The capture comparison must retain every required input path.")
    require(source.get("workflow_path") == WORKFLOW_PATH
            and tuple(source.get("compared_workflow_scalars", ())) == WORKFLOW_SCALARS,
            "The capture comparison must retain every required workflow runtime/render scalar.")
    require(source.get("job_conclusion") == "success", "The pinned capture job must have succeeded.")
    require(type(source.get("scenario_count")) is int and source["scenario_count"] > 0,
            "Pinned screen capture count is missing or invalid.")
    require(re.fullmatch(r"[0-9a-f]{40}", source.get("commit", "")) is not None, "Invalid pinned capture commit.")
    require(re.fullmatch(r"[0-9]+", str(source.get("run_id", ""))) is not None, "Invalid pinned capture run ID.")
    require(re.fullmatch(r"[1-9][0-9]*", str(source.get("source_artifact_id", ""))) is not None,
            "Invalid pinned screen artifact ID.")
    repository = os.environ.get("GITHUB_REPOSITORY", "")
    require(repository.lower() == source["repository"].lower(), "Capture provenance belongs to a different repository.")
    expected_url = f"https://github.com/{source['repository']}/actions/runs/{source['run_id']}"
    require(source.get("run_url") == expected_url, "Pinned capture run URL does not match its identity.")
    run_id = os.environ.get("GITHUB_RUN_ID", "")
    require(re.fullmatch(r"[0-9]+", run_id) is not None, "GITHUB_RUN_ID is missing or invalid.")
    head = git("rev-parse", "--verify", "HEAD")
    require(head.returncode == 0, "Could not resolve the current checkout commit.")
    commit = head.stdout.strip()
    require(re.fullmatch(r"[0-9a-f]{40}", commit) is not None, "Current checkout has an invalid commit ID.")
    return source, run_id, commit


def workflow_inputs(text: str) -> dict[str, str]:
    """Read only the existing literal YAML env scalars, rejecting ambiguous syntax.

    This deliberately is not a general YAML loader. An unknown shape, duplicate or
    override, expression, alias, or multiline value blocks continuation reuse.
    """
    lines = text.splitlines()

    def block(parent: list[str], key: str, indent: int) -> list[str]:
        occurrence = re.compile(r"^ {" + str(indent) + r"}(?:" + re.escape(key) + r"|'"
                                + re.escape(key) + r"'|\"" + re.escape(key) + r"\")\s*:")
        require(sum(bool(occurrence.match(line)) for line in parent) == 1,
                f"Workflow mapping {key} is missing or duplicated.")
        pattern = re.compile(r"^ {" + str(indent) + r"}" + re.escape(key) + r":\s*(?:#.*)?$")
        starts = [index for index, line in enumerate(parent) if pattern.fullmatch(line)]
        require(len(starts) == 1, f"Expected one block mapping for workflow key {key}.")
        start = starts[0] + 1
        end = start
        while end < len(parent):
            line = parent[end]
            if line.strip() and not line.lstrip().startswith("#"):
                require(not line.startswith("\t"), "Tab-indented workflow mappings cannot be compared safely.")
                if len(line) - len(line.lstrip(" ")) <= indent:
                    break
            end += 1
        return parent[start:end]

    def scalar(parent: list[str], key: str, indent: int) -> str:
        # A second declaration anywhere could override the value at job/step scope.
        occurrence = re.compile(r"(?<![A-Za-z0-9_-])(?:" + re.escape(key) + r"|'" + re.escape(key)
                                + r"'|\"" + re.escape(key) + r"\")\s*:")
        require(sum(len(list(occurrence.finditer(line))) for line in lines
                    if not line.lstrip().startswith("#")) == 1,
                f"Workflow scalar {key} is missing, duplicated, or overridden.")
        pattern = re.compile(r"^ {" + str(indent) + r"}" + re.escape(key) + r":\s*(.*?)\s*$")
        values = [match.group(1) for line in parent if (match := pattern.fullmatch(line))]
        require(len(values) == 1, f"Workflow scalar {key} is not in its required mapping.")
        literal = re.fullmatch(
            r"(?:'(?P<single>(?:[^']|'')*)'|\"(?P<double>(?:[^\"\\]|\\.)*)\"|"
            r"(?P<plain>[A-Za-z0-9:/._%+?=&-]+))(?:[ \t]+#.*)?", values[0],
        )
        require(literal is not None, f"Workflow scalar {key} must be a simple literal value.")
        if literal.group("single") is not None:
            value = literal.group("single").replace("''", "'")
        elif literal.group("double") is not None:
            value = json.loads('"' + literal.group("double") + '"')
        else:
            value = literal.group("plain")
        require(isinstance(value, str) and value and "${{" not in value
                and "\n" not in value and "\r" not in value,
                f"Workflow scalar {key} is not a nonempty fixed value.")
        return value

    environment = block(lines, "env", 0)
    visual = block(block(lines, "jobs", 0), "visual-layout", 2)
    visual_environment = block(visual, "env", 4)
    values = {
        WORKFLOW_SCALARS[0]: scalar(environment, "KEEPER_JDK_URL", 2),
        WORKFLOW_SCALARS[1]: scalar(environment, "KEEPER_JDK_SHA256", 2),
        WORKFLOW_SCALARS[2]: scalar(visual_environment, "LIBGL_ALWAYS_SOFTWARE", 6),
    }
    require(values[WORKFLOW_SCALARS[0]].startswith("https://"), "The pinned JDK URL must use HTTPS.")
    require(re.fullmatch(r"[0-9a-f]{64}", values[WORKFLOW_SCALARS[1]]) is not None,
            "The workflow JDK SHA-256 is invalid.")
    return values


def compare_inputs(source: dict) -> tuple[bool, str]:
    if source["scenario_count"] != REQUIRED_SCENARIO_COUNT:
        return False, f"The current visual fixture requires {REQUIRED_SCENARIO_COUNT} scenarios; the pinned capture has {source['scenario_count']}."
    exists = git("cat-file", "-e", source["commit"] + "^{commit}")
    if exists.returncode != 0:
        return False, "Pinned capture commit is unavailable; full history is required."
    difference = git("diff", "--quiet", "--no-ext-diff", source["commit"], "HEAD", "--", *COMPARED_PATHS)
    if difference.returncode == 1:
        return False, "Production, visual-fixture, or build inputs changed since the pinned capture."
    if difference.returncode != 0:
        return False, "The capture input comparison failed."
    pinned_workflow = git("show", source["commit"] + ":" + WORKFLOW_PATH)
    current_workflow = git("show", "HEAD:" + WORKFLOW_PATH)
    if pinned_workflow.returncode != 0 or current_workflow.returncode != 0:
        return False, "A workflow revision is unavailable; runtime/render inputs cannot be verified."
    try:
        if workflow_inputs(pinned_workflow.stdout) != workflow_inputs(current_workflow.stdout):
            return False, "The JDK URL, JDK checksum, or software-rendering setting changed."
    except (ValueError, KeyError, TypeError) as error:
        return False, f"Workflow runtime/render inputs cannot be compared safely ({error})."
    working_tree = git("status", "--porcelain", "--untracked-files=all", "--", *COMPARED_PATHS, WORKFLOW_PATH)
    if working_tree.returncode != 0 or working_tree.stdout.strip():
        return False, "The capture input working tree is not verifiably clean."
    return True, "Production, visual-fixture, verification, and build inputs plus the JDK and software-rendering scalars match the successful pinned capture."


def plan() -> None:
    source, run_id, commit = context()
    unchanged, reason = compare_inputs(source)
    require(unchanged, "This continuation may only reuse the successful original captures. " + reason)
    capture_run = str(source["run_id"]) if unchanged else run_id
    values = {
        "reuse": str(unchanged).lower(),
        "capture_run": capture_run,
        "capture_commit": source["commit"] if unchanged else commit,
        "capture_run_url": f"https://github.com/{source['repository']}/actions/runs/{capture_run}",
        "source_artifact": source["source_artifact"],
        "source_artifact_id": str(source["source_artifact_id"]),
        "ui_paths_unchanged": str(unchanged).lower(),
        "reason": reason,
    }
    output = os.environ.get("GITHUB_OUTPUT")
    require(bool(output), "GITHUB_OUTPUT is required to publish the capture plan.")
    with Path(output).open("a", encoding="utf-8") as stream:
        for name, value in values.items():
            require("\n" not in value and "\r" not in value, "Capture output must fit on one line.")
            stream.write(f"{name}={value}\n")
    print(json.dumps(values, indent=2))


def verify_capture(capture_dir: Path, scenario_count: int) -> None:
    report = json.loads((capture_dir / "visual-fixtures-result.json").read_text(encoding="utf-8"))
    require(report.get("passed") is True, "The visual fixture report did not pass.")
    require(report.get("worldOpened") is False and report.get("serverConnected") is False,
            "Visual evidence must come from a disconnected client without an open world.")
    require(type(report.get("networkActionsInvoked")) is int and report["networkActionsInvoked"] == 0,
            "Visual fixtures must not invoke network actions.")
    scenarios = report.get("scenarios")
    require(isinstance(scenarios, list) and len(scenarios) == scenario_count,
            f"Expected {scenario_count} successful visual scenarios.")
    screenshots = (capture_dir / "screenshots").resolve()
    seen = set()
    for scenario in scenarios:
        require(isinstance(scenario, dict), "A visual scenario is not an object.")
        filename = scenario.get("screenshot", "")
        require(isinstance(filename, str) and re.fullmatch(r"[A-Za-z0-9_-][A-Za-z0-9._-]*\.png", filename) is not None,
                "Invalid screenshot filename in the visual report.")
        require(filename not in seen, "The visual report repeats a screenshot.")
        seen.add(filename)
        screenshot = (screenshots / filename).resolve()
        require(screenshot.parent == screenshots and screenshot.is_file(), f"Missing screenshot: {filename}")
        with screenshot.open("rb") as stream:
            header = stream.read(33)
        require(len(header) == 33 and header[:8] == b"\x89PNG\r\n\x1a\n"
                and header[8:16] == b"\x00\x00\x00\rIHDR" and screenshot.stat().st_size > 33,
                f"Invalid or truncated PNG: {filename}")
        width, height = struct.unpack(">II", header[16:24])
        require(width > 0 and height > 0, f"Empty PNG dimensions: {filename}")
        require(width == scenario.get("actualFramebufferWidth") and height == scenario.get("actualFramebufferHeight"),
                f"PNG dimensions differ from the recorded framebuffer: {filename}")


def provenance(args: argparse.Namespace) -> None:
    source, run_id, commit = context()
    unchanged, reason = compare_inputs(source)
    reused = args.reused == "true"
    capture_dir = Path(args.capture_dir)
    capture_dir.mkdir(parents=True, exist_ok=True)
    original_provenance = capture_dir / "capture-provenance.json"
    reuse_metadata = capture_dir / "capture-reuse.json"
    destination = reuse_metadata if reused else original_provenance
    # On reuse, remove only a stale current-run sidecar. The original artifact's
    # capture provenance, fixture report, runtime reports and PNGs remain untouched.
    destination.unlink(missing_ok=True)
    if not reused:
        reuse_metadata.unlink(missing_ok=True)
    require(not reused or unchanged, "Cannot reuse captures after a production, fixture, or build input change.")
    require(not reused or args.job_conclusion == "success", "A failed reuse/download job cannot promote its captures to successful evidence.")
    original_bytes = None
    if reused:
        original_bytes = original_provenance.read_bytes()
        original = json.loads(original_bytes)
        require(str(original.get("run_id")) == str(source["run_id"])
                and original.get("run_url") == source["run_url"]
                and original.get("commit") == source["commit"]
                and original.get("source_artifact") == source["source_artifact"],
                "Original capture provenance does not match the pinned run, commit and artifact.")
        require(original.get("reused") is False and original.get("job_conclusion") == "success"
                and original.get("capture_validated") is True
                and original.get("required_scenario_count") == REQUIRED_SCENARIO_COUNT,
                "The original provenance must describe a validated successful fresh capture with all required scenarios.")
    conclusion = source["job_conclusion"] if reused else args.job_conclusion
    validated = False
    if conclusion == "success":
        verify_capture(capture_dir, REQUIRED_SCENARIO_COUNT)
        validated = True
    capture_run = str(source["run_id"]) if reused else run_id
    result = {
        "run_id": capture_run,
        "run_url": f"https://github.com/{source['repository']}/actions/runs/{capture_run}",
        "commit": source["commit"] if reused else commit,
        "reused": reused,
        "job_conclusion": conclusion,
        "ui_paths_unchanged": unchanged,
        "source_artifact": source["source_artifact"],
        "capture_validated": validated,
        "required_scenario_count": REQUIRED_SCENARIO_COUNT,
        "comparison_reason": reason,
    }
    if reused:
        result.update({
            "source_artifact_id": str(source["source_artifact_id"]),
            "verification_run_id": run_id,
            "verification_run_url": f"https://github.com/{source['repository']}/actions/runs/{run_id}",
            "verification_commit": commit,
            "original_provenance": original_provenance.name,
            "original_provenance_sha256": hashlib.sha256(original_bytes).hexdigest(),
            "original_report_sha256": hashlib.sha256((capture_dir / "visual-fixtures-result.json").read_bytes()).hexdigest(),
        })
    temporary = destination.with_suffix(".json.tmp")
    temporary.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    temporary.replace(destination)
    print(json.dumps(result, indent=2))


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("plan", help="Require unchanged inputs and publish the pinned capture reuse plan.")
    record = commands.add_parser("provenance", help="Verify successful captures and record their original run and commit.")
    record.add_argument("--capture-dir", required=True)
    record.add_argument("--reused", choices=("true", "false"), required=True)
    record.add_argument("--job-conclusion", choices=CONCLUSIONS, required=True)
    args = parser.parse_args()
    if args.command == "plan":
        plan()
    else:
        provenance(args)


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, KeyError, TypeError) as error:
        print(f"Visual capture evidence error: {error}", file=sys.stderr)
        sys.exit(1)
