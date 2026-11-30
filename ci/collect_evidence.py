"""Consolidate existing hosted evidence without running Minecraft or making captures.

Hosted invocation (all input directories are downloaded Actions artifacts)::

    python3 ci/collect_evidence.py --build-evidence incoming/build \
        --optional-evidence incoming/optional --visual-evidence incoming/visual \
        --delivery incoming/jar --output build/test-evidence \
        --build-conclusion success --optional-conclusion success \
        --visual-conclusion success

Current identity defaults to GITHUB_REPOSITORY, GITHUB_RUN_ID and GITHUB_SHA;
--repository, --run-id and --commit override those values. Conclusions are the
current workflow's needs.<job>.result values, never inferred from old reports.
The visual folder supplies capture-provenance.json with run_id, run_url, commit,
reused, job_conclusion, ui_paths_unchanged, source_artifact and capture_validated.
That original
capture identity remains distinct from the current run when screenshots are reused.

The output must be new or empty. Only allowlisted evidence files are copied;
worlds, player data, configuration, options and authentication files are excluded.
JAR bytes remain in the separate delivery artifact; their exact identity is indexed.
Runtime identities are copied from the actual job reports, including the original
visual report when captures are reused. The collector compares reported product
JAR filename/size/hash against the delivery artifact; it never invents class origins.
"""

import argparse
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import shutil
import xml.etree.ElementTree as ET


ARTIFACT_NAME = "Raid-Den-Keeper-Controls-test-evidence"
REQUIRED_VISUAL_SCENARIOS = 9
VISUAL_SCOPE = (
    "Visual demo only: actual Minecraft renders of the production settings screen "
    "using disconnected synthetic snapshots. No world, server connection or network "
    "actions; these captures do not establish permissions, persistence, generation, "
    "den protection, client/server round trips or raid behavior."
)
BLOCKED_PARTS = {
    "world", "worlds", "saves", "playerdata", "advancements", "stats", "region",
    "poi", "entities", "config", "configs", "auth", "accounts", "credentials",
    "session", "sessions", "secrets", "tokens", "options", "binary",
}
BLOCKED_FILES = {
    "options.txt", "optionsof.txt", "servers.dat", "usercache.json", "ops.json",
    "whitelist.json", "banned-players.json", "banned-ips.json", "server.properties",
    "eula.txt", "launcher_accounts.json", "launcher_profiles.json", "session.json",
    "credentials.json", "auth.json", "tokens.json",
}
RESULT_NAMES = {
    "visual-fixtures-result.json", "capture-provenance.json", "integration.json",
    "restart.json", "optional-dimensions.json", "raidkeeper-gametest-results.json",
    "dependencies.sha256",
}
REPORT_EXTENSIONS = {".json", ".xml", ".html", ".css", ".js", ".png", ".svg", ".txt", ".sha256"}


def digest(path):
    result = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            result.update(block)
    return result.hexdigest()


def evidence_kind(relative):
    parts = [part.lower() for part in relative.parts]
    if any(part.startswith(".") or part in BLOCKED_PARTS for part in parts):
        return None
    if relative.name.lower() in BLOCKED_FILES:
        return None
    if relative.name.lower().split(".", 1)[0] in BLOCKED_PARTS:
        return None
    if relative.name in RESULT_NAMES:
        return "result" if relative.suffix == ".json" else "dependency-checksums"
    if relative.name.startswith("runtime-identity-") and relative.suffix.lower() == ".json":
        return "runtime-identity"
    if "screenshots" in parts and relative.suffix.lower() == ".png":
        return "screenshot"
    if relative.name.endswith((".log", ".log.gz")):
        return "log"
    if "crash-reports" in parts and relative.suffix.lower() == ".txt":
        return "crash-report"
    if any(part in {"reports", "test-results", "runtime-evidence"} for part in parts):
        if relative.suffix.lower() in REPORT_EXTENSIONS:
            return "report"
    return None


def collect(source, label, output, warnings):
    files = []
    if not source.is_dir():
        warnings.append(f"{label}: downloaded evidence directory is absent.")
        return files
    for folder, directories, names in os.walk(source, followlinks=False):
        directories[:] = sorted(name for name in directories
                                if not name.startswith(".") and name.lower() not in BLOCKED_PARTS
                                and not (Path(folder) / name).is_symlink())
        for name in sorted(names):
            path = Path(folder) / name
            relative = path.relative_to(source)
            kind = evidence_kind(relative)
            if not kind or path.is_symlink() or not path.is_file():
                continue
            if any(character in relative.as_posix() for character in "\n\r\\"):
                warnings.append(f"{label}: skipped a filename unsuitable for a checksum manifest.")
                continue
            target = output / label / relative
            target.parent.mkdir(parents=True, exist_ok=True)
            original_hash = digest(path)
            shutil.copyfile(path, target)
            if digest(target) != original_hash:
                raise RuntimeError(f"Copied evidence differs from its source: {label}/{relative}")
            files.append({"path": target.relative_to(output).as_posix(), "source": label,
                          "kind": kind, "bytes": target.stat().st_size, "sha256": original_hash})
    return files


def read_json(path, warnings):
    try:
        value = json.loads(path.read_text(encoding="utf-8"))
        if not isinstance(value, dict):
            raise ValueError("expected a JSON object")
        return value
    except (OSError, ValueError) as error:
        warnings.append(f"Cannot read {path.name}: {error}")
        return None


def unique_named(files, source, name, warnings):
    matches = [item for item in files if item["source"] == source and Path(item["path"]).name == name]
    if len(matches) != 1:
        warnings.append(f"{source}: expected one {name}, found {len(matches)}.")
        return None
    return matches[0]["path"]


def visual_index(files, output, warnings):
    report_path = unique_named(files, "visual", "visual-fixtures-result.json", warnings)
    provenance_path = unique_named(files, "visual", "capture-provenance.json", warnings)
    report = read_json(output / report_path, warnings) if report_path else None
    provenance = read_json(output / provenance_path, warnings) if provenance_path else None
    capture = provenance or {}
    for field in ("run_id", "run_url", "commit", "reused", "job_conclusion", "ui_paths_unchanged", "source_artifact", "capture_validated"):
        if field not in capture:
            warnings.append(f"Visual capture provenance is missing {field}; it is not inferred from this run.")
    scenarios = []
    for scenario in (report or {}).get("scenarios", []):
        item = dict(scenario)
        matches = [entry for entry in files if entry["source"] == "visual"
                   and entry["kind"] == "screenshot"
                   and Path(entry["path"]).name == scenario.get("screenshot")]
        item["screenshot_path"] = matches[0]["path"] if len(matches) == 1 else None
        item["screenshot_sha256"] = matches[0]["sha256"] if len(matches) == 1 else None
        item["capture"] = capture
        item["scope"] = VISUAL_SCOPE
        if item["screenshot_path"] is None:
            warnings.append(f"Visual scenario {scenario.get('name', 'unknown')} has no uniquely matching PNG.")
        scenarios.append(item)
    validated = (capture.get("capture_validated") is True and (report or {}).get("passed") is True
                 and (report or {}).get("fixtureOnly") is True and (report or {}).get("syntheticSettings") is True
                 and (report or {}).get("worldOpened") is False and (report or {}).get("serverConnected") is False
                 and (report or {}).get("networkActionsInvoked") == 0
                 and len(scenarios) == REQUIRED_VISUAL_SCENARIOS and all(item["screenshot_path"] for item in scenarios))
    if not validated:
        warnings.append("The visual gallery is not a validated complete capture set; inspect its original report and provenance.")
    return {"scope": VISUAL_SCOPE, "report_path": report_path,
            "provenance_path": provenance_path, "capture": capture,
            "validated_complete_capture_set": validated,
            "required_scenario_count": REQUIRED_VISUAL_SCENARIOS,
            "reported_passed": (report or {}).get("passed"),
            "reported_fixture_only": (report or {}).get("fixtureOnly"),
            "reported_synthetic_settings": (report or {}).get("syntheticSettings"),
            "reported_world_opened": (report or {}).get("worldOpened"),
            "reported_server_connected": (report or {}).get("serverConnected"),
            "reported_network_actions": (report or {}).get("networkActionsInvoked"),
            "reported_close_restored_parent": (report or {}).get("closeRestoredParent"),
            "runtime_identity": (report or {}).get("runtime_identity"),
            "scenarios": scenarios}


def headless_index(files, output, jobs, warnings):
    reports, seen = [], {}
    for item in files:
        if item["source"] not in {"build", "optional-dimensions"} or not item["path"].endswith(".json"):
            continue
        value = read_json(output / item["path"], warnings)
        if not value or not isinstance(value.get("checks"), list):
            continue
        key = (item["source"], item["sha256"])
        if key in seen:
            seen[key]["report_paths"].append(item["path"])
            continue
        report = {"job": item["source"], "job_identity": jobs[item["source"]],
                  "report_paths": [item["path"]], "status": value.get("status", "unknown"),
                  "phase": value.get("phase", "unknown"), "checks": value["checks"],
                  "limitations": value.get("limitations", []), "error": value.get("error"),
                  "reported_versions": {key: value[key] for key in
                                        ("minecraft", "neoforge", "cobblemon", "raidDens") if key in value},
                  "runtime_identity": value.get("runtime_identity"),
                  "scope": "Headless server assertions and logs; no screenshot was captured for these checks."}
        reports.append(report)
        seen[key] = report
    return reports


def runtime_documents(files, output, warnings):
    documents = []
    for item in files:
        if item["kind"] != "runtime-identity":
            continue
        value = read_json(output / item["path"], warnings)
        documents.append({"source": item["source"], "path": item["path"],
                          "sha256": item["sha256"], "document": value})
    return documents


def compare_runtime(identity, delivery, label, warnings):
    comparison = {"reported_verified": None, "delivery_jar_matches_runtime": None,
                  "matched_delivery_filename": None}
    if not isinstance(identity, dict):
        warnings.append(f"{label}: no runtime identity object was recorded; packaged production origin is unestablished.")
        return comparison
    comparison["reported_verified"] = identity.get("verified")
    if identity.get("verified") is not True:
        warnings.append(f"{label}: the runtime probe did not report successful identity verification.")
    if identity.get("schema_version") != 1:
        warnings.append(f"{label}: runtime identity schema is not 1; original fields are retained without interpretation.")
        return comparison
    packaged = identity.get("packaged_jar")
    if not isinstance(packaged, dict):
        warnings.append(f"{label}: the runtime report has no packaged-JAR identity.")
        return comparison
    for flag in ("origin_matches_expected", "resources_verified", "tests_excluded"):
        if packaged.get(flag) is not True:
            warnings.append(f"{label}: packaged-JAR {flag} was not recorded as true.")
    if not delivery.get("available"):
        return comparison
    expected = [jar for jar in delivery.get("jars", [])
                if jar["filename"] == packaged.get("filename")
                and jar["bytes"] == packaged.get("bytes") and jar["sha256"] == packaged.get("sha256")]
    comparison["delivery_jar_matches_runtime"] = len(expected) == 1
    if len(expected) == 1:
        comparison["matched_delivery_filename"] = expected[0]["filename"]
    else:
        warnings.append(f"{label}: reported runtime product JAR does not uniquely match delivery filename, size and SHA-256.")
    return comparison


def junit_index(files, output, warnings):
    suites = []
    for item in files:
        if item["source"] != "build" or not Path(item["path"]).name.startswith("TEST-") or not item["path"].endswith(".xml"):
            continue
        try:
            root = ET.parse(output / item["path"]).getroot()
            cases = []
            for case in root.iter("testcase"):
                status = "passed"
                for marker in ("skipped", "failure", "error"):
                    if case.find(marker) is not None:
                        status = marker
                cases.append({"name": case.get("name"), "class": case.get("classname"), "status": status})
            suites.append({"report_path": item["path"], "name": root.get("name"),
                           "reported_counts": dict(root.attrib), "cases": cases})
        except (OSError, ET.ParseError) as error:
            warnings.append(f"Cannot parse JUnit report {item['path']}: {error}")
    return suites


def jar_index(delivery, current_commit, warnings):
    if delivery is None or not delivery.is_dir():
        return {"available": False, "note": "No exact-JAR delivery folder was available to this collector."}
    def identity_file(name):
        path = delivery / name
        return path.read_text(encoding="utf-8").strip() if path.is_file() and not path.is_symlink() else None
    declared = {}
    for line in (identity_file("SHA256SUMS") or "").splitlines():
        fields = line.split(maxsplit=1)
        if len(fields) == 2:
            declared[Path(fields[1].lstrip("*")).name] = fields[0]
    jars = []
    for path in sorted(delivery.glob("*.jar")):
        if path.is_symlink() or not path.is_file():
            continue
        actual = digest(path)
        matches = actual == declared[path.name] if path.name in declared else None
        if matches is False:
            warnings.append(f"Delivery checksum mismatch: {path.name}.")
        jars.append({"filename": path.name, "bytes": path.stat().st_size, "sha256": actual,
                     "declared_sha256": declared.get(path.name), "declared_checksum_matches": matches})
    commit = identity_file("commit.txt")
    if commit and current_commit != "unknown" and commit != current_commit:
        warnings.append("The exact-JAR delivery commit differs from the current server run commit.")
    return {"available": bool(jars), "artifact": "Raid-Den-Keeper-Controls-test-jar",
            "commit": commit, "run_url": identity_file("run.txt"), "jars": jars,
            "note": "JAR bytes are in the separate named delivery artifact; this bundle records their exact identity."}


def cell(value):
    if value is None:
        return "unknown"
    return str(value).replace("|", "\\|").replace("\r", " ").replace("\n", " ")


def runtime_markdown(identity, comparison):
    lines = ["", "#### Recorded runtime identity", ""]
    if not isinstance(identity, dict):
        return lines + ["No runtime identity object was recorded. The product JAR's loaded origin and exact runtime versions are unestablished for this report."]
    lines += [f"Runtime probe reported verified: **{cell(identity.get('verified'))}**. "
              f"Collector comparison of product filename, bytes and SHA-256 with the exact delivery JAR: "
              f"**{cell(comparison.get('delivery_jar_matches_runtime'))}**.", "",
              "The runtime probe records loaded class/resource origins. The collector preserves those observations and compares the reported product identity with the downloaded delivery bytes; it does not execute the JAR."]
    errors = identity.get("validation_errors")
    if errors:
        lines += ["", f"Reported identity validation errors: {cell(errors)}"]
    if identity.get("error"):
        lines += ["", f"Reported runtime probe error: {cell(identity['error'])}"]
    for title, key in (("Packaged production JAR", "packaged_jar"), ("Java runtime", "java")):
        value = identity.get(key)
        if isinstance(value, dict):
            lines += ["", f"**{title}**", "", "| Recorded field | Value |", "| --- | --- |"]
            lines += [f"| {cell(field)} | `{cell(recorded)}` |" for field, recorded in value.items()]
    mods = identity.get("loaded_mods")
    expected = identity.get("expected_versions")
    if isinstance(mods, dict):
        lines += ["", "**Loaded mods**", "",
                  "| Mod ID | Recorded version | Expected version | Recorded artifact | Bytes | SHA-256 | Packaged file |",
                  "| --- | --- | --- | --- | ---: | --- | --- |"]
        for mod_id, mod in mods.items():
            if not isinstance(mod, dict):
                continue
            expected_version = expected.get(mod_id) if isinstance(expected, dict) else None
            lines.append(f"| `{cell(mod_id)}` | {cell(mod.get('version'))} | {cell(expected_version)} | "
                         f"`{cell(mod.get('file'))}` | {cell(mod.get('bytes'))} | `{cell(mod.get('sha256'))}` | "
                         f"{cell(mod.get('packaged_file'))} |")
    origins = identity.get("class_origins")
    if isinstance(origins, list):
        lines += ["", "**Production class origins**", "",
                  "| Class | Code source | Resolved archive | Matches expected origin |",
                  "| --- | --- | --- | --- |"]
        for origin in origins:
            if isinstance(origin, dict):
                lines.append(f"| `{cell(origin.get('class'))}` | `{cell(origin.get('code_source'))}` | "
                             f"`{cell(origin.get('resolved_archive'))}` | "
                             f"{cell(origin.get('origin_matches_expected'))} |")
    resources = identity.get("resources")
    if isinstance(resources, list):
        lines += ["", "**Production resource origins**", "",
                  "| Resource | Source URI | SHA-256 | Matches packaged bytes |", "| --- | --- | --- | --- |"]
        for resource in resources:
            if isinstance(resource, dict):
                lines.append(f"| `{cell(resource.get('path'))}` | `{cell(resource.get('source_uri'))}` | "
                             f"`{cell(resource.get('sha256'))}` | {cell(resource.get('matches_packaged_bytes'))} |")
    lines += ["", "All runtime identity fields, including pinned dependency hashes and validation details, are preserved in index.json and the original result documents."]
    return lines


def markdown(index):
    current, visual = index["current_run"], index["visual"]
    capture = visual["capture"]
    lines = [f"# {ARTIFACT_NAME}", "", "## Evidence identity", "",
             f"Current server/build run: {current['run_url']}  ",
             f"Current server/build commit: `{current['commit']}`", "",
             "| Current job | Workflow conclusion |", "| --- | --- |"]
    for name, job in index["jobs"].items():
        lines.append(f"| {name} | {cell(job['conclusion'])} |")
    lines += ["", "A workflow conclusion and an individual assertion are separate facts. Missing, failed or skipped evidence is not a pass.",
              "", "## Original screen captures", "", VISUAL_SCOPE, "",
              f"Original capture run: {cell(capture.get('run_url'))}  ",
              f"Original capture commit: `{cell(capture.get('commit'))}`  ",
              f"Reused: **{cell(capture.get('reused'))}**; original job conclusion: **{cell(capture.get('job_conclusion'))}**; UI paths unchanged: **{cell(capture.get('ui_paths_unchanged'))}**.  ",
              f"Source artifact: `{cell(capture.get('source_artifact'))}`; visual report passed: **{cell(visual['reported_passed'])}**.  ",
              f"Validated complete capture set: **{cell(visual['validated_complete_capture_set'])}**.  ",
              f"Capture comparison: {cell(capture.get('comparison_reason'))}", "",
              "PNG bytes are copied unchanged. Each scenario below belongs to the original capture run and commit above, also recorded per scenario in index.json.", "",
              "| Scenario / original PNG | Selected dimension | Actual framebuffer / GUI | Requested / effective scale | View | Fixture details |",
              "| --- | --- | --- | --- | --- | --- |"]
    for scenario in visual["scenarios"]:
        name = cell(scenario.get("name"))
        link = f"[{name}]({scenario['screenshot_path']})" if scenario["screenshot_path"] else f"{name} — PNG missing"
        detail = "Absent optional dimension" if scenario.get("optionalDimensionAbsent") else "Synthetic present dimension"
        if scenario.get("syntheticErrorAndRestartWarning"):
            detail += "; synthetic error and restart warning"
        if scenario.get("nativeOverworldEntriesOmitted"):
            detail += "; raw Overworld entries omitted; native 1-in-256 rate and read-only default weights"
        lines.append(f"| {link} | `{cell(scenario.get('dimension'))}` | "
                     f"{cell(scenario.get('actualFramebufferWidth'))}×{cell(scenario.get('actualFramebufferHeight'))} / "
                     f"{cell(scenario.get('guiWidth'))}×{cell(scenario.get('guiHeight'))} | "
                     f"{cell(scenario.get('requestedGuiScale'))} / {cell(scenario.get('effectiveGuiScale'))} | "
                     f"{cell(scenario.get('view'))} | {detail} |")
    lines += runtime_markdown(visual.get("runtime_identity"), visual["runtime_identity_comparison"])
    lines += ["", "## Headless server checks", "",
              "These checks have logs and structured results, **no screenshots**. Each report below belongs to the current server run and commit, not the earlier visual capture."]
    if not index["headless_reports"]:
        lines += ["", "No structured headless result was available. Inspect the job conclusions and any copied logs; runtime success is unestablished."]
    for report in index["headless_reports"]:
        links = ", ".join(f"[result]({path})" for path in report["report_paths"])
        lines += ["", f"### {report['job']} / {cell(report['phase'])}", "",
                  f"Reported status: **{cell(report['status'])}**. Original report: {links}.", "",
                  "| Check | Recorded status | Actual scope |", "| --- | --- | --- |"]
        for check in report["checks"]:
            lines.append(f"| {cell(check.get('check'))} | {cell(check.get('status'))} | {cell(check.get('scope'))} |")
        if report["error"]:
            lines += ["", f"Reported error: {cell(report['error'])}"]
        if report["limitations"]:
            lines += ["", "Reported limitations:", ""] + [f"- {cell(limit)}" for limit in report["limitations"]]
        if report["reported_versions"]:
            lines += ["", f"Top-level version fields from this result: {cell(report['reported_versions'])}."]
        lines += runtime_markdown(report.get("runtime_identity"), report["runtime_identity_comparison"])
    if index["runtime_identity_documents"]:
        lines += ["", "## Original runtime identity documents", "",
                  "These are unchanged probe records from each downloaded job. Visual records belong to the original capture run and commit above, including when reused.", "",
                  "| Source job | Raw identity record | Reported verified | Exact delivery JAR matches |",
                  "| --- | --- | --- | --- |"]
        for item in index["runtime_identity_documents"]:
            comparison = item["runtime_identity_comparison"]
            lines.append(f"| {cell(item['source'])} | [{item['path']}]({item['path']}) | "
                         f"{cell(comparison.get('reported_verified'))} | {cell(comparison.get('delivery_jar_matches_runtime'))} |")
    lines += ["", "## Unit-test reports", "",
              "Unit tests are headless and have no screenshots. The tables reproduce JUnit outcomes; they do not establish Minecraft runtime behavior."]
    for suite in index["junit_suites"]:
        lines += ["", f"### {cell(suite['name'])}", "", f"[Original JUnit XML]({suite['report_path']})", "",
                  "| Test | Recorded status |", "| --- | --- |"]
        lines += [f"| {cell(case['name'])} | {cell(case['status'])} |" for case in suite["cases"]]
    lines += ["", "## Exact test JAR", "", index["jar_delivery"]["note"]]
    delivery = index["jar_delivery"]
    if delivery["available"]:
        lines += ["", f"Delivery run: {cell(delivery.get('run_url'))}  ",
                  f"Delivery commit: `{cell(delivery.get('commit'))}`", "",
                  "| Filename | Bytes | SHA-256 | Delivery checksum matches |", "| --- | ---: | --- | --- |"]
        lines += [f"| `{jar['filename']}` | {jar['bytes']} | `{jar['sha256']}` | {cell(jar['declared_checksum_matches'])} |"
                  for jar in delivery["jars"]]
    logs = [item for item in index["files"] if item["kind"] in {"log", "crash-report"}]
    lines += ["", "## Logs and file integrity", "",
              "index.json lists every copied file with its source job, byte count and SHA-256. SHA256SUMS covers every copied file plus EVIDENCE.md and index.json; the checksum manifest excludes itself.", ""]
    lines += [f"- [{item['path']}]({item['path']})" for item in logs]
    if index["warnings"]:
        lines += ["", "## Missing or inconsistent evidence", ""]
        lines += [f"- {cell(warning)}" for warning in index["warnings"]]
    return "\n".join(lines) + "\n"


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    for name in ("build-evidence", "optional-evidence", "visual-evidence", "output"):
        parser.add_argument(f"--{name}", type=Path, required=True)
    parser.add_argument("--delivery", type=Path)
    for name, variable in (("repository", "GITHUB_REPOSITORY"), ("run-id", "GITHUB_RUN_ID"), ("commit", "GITHUB_SHA")):
        parser.add_argument(f"--{name}", default=os.environ.get(variable, "unknown"))
    for name in ("build", "optional", "visual"):
        parser.add_argument(f"--{name}-conclusion", default="unknown")
    args = parser.parse_args()
    output = args.output.resolve()
    sources = {"build": args.build_evidence.resolve(), "optional-dimensions": args.optional_evidence.resolve(),
               "visual": args.visual_evidence.resolve()}
    if any(source == output or source in output.parents or output in source.parents for source in sources.values()):
        parser.error("Output must be separate from every input evidence directory.")
    if output.exists() and (not output.is_dir() or any(output.iterdir())):
        parser.error("Output must be new or empty; existing evidence will not be deleted.")
    output.mkdir(parents=True, exist_ok=True)
    warnings, files = [], []
    for label, source in sources.items():
        files.extend(collect(source, label, output, warnings))
    current = {"repository": args.repository, "run_id": args.run_id, "commit": args.commit,
               "run_url": f"https://github.com/{args.repository}/actions/runs/{args.run_id}"}
    jobs = {"build": {"conclusion": args.build_conclusion, **current},
            "optional-dimensions": {"conclusion": args.optional_conclusion, **current},
            "visual-layout": {"conclusion": args.visual_conclusion, **current}}
    index = {"schema_version": 2, "artifact_name": ARTIFACT_NAME,
             "generated_at_utc": datetime.now(timezone.utc).isoformat(), "current_run": current, "jobs": jobs,
             "visual": visual_index(files, output, warnings),
             "headless_reports": headless_index(files, output, jobs, warnings),
             "runtime_identity_documents": runtime_documents(files, output, warnings),
             "junit_suites": junit_index(files, output, warnings),
             "jar_delivery": jar_index(args.delivery, args.commit, warnings),
             "files": files, "warnings": warnings}
    visual = index["visual"]
    visual["runtime_identity_comparison"] = compare_runtime(visual.get("runtime_identity"), index["jar_delivery"],
                                                             "Original visual capture", warnings)
    for report in index["headless_reports"]:
        report["runtime_identity_comparison"] = compare_runtime(report.get("runtime_identity"), index["jar_delivery"],
                                                                 f"{report['job']}/{report['phase']}", warnings)
    for item in index["runtime_identity_documents"]:
        value = item["document"]
        identity = value.get("runtime_identity", value) if isinstance(value, dict) else None
        item["runtime_identity_comparison"] = compare_runtime(identity, index["jar_delivery"], item["path"], warnings)
        item["job_identity"] = visual["capture"] if item["source"] == "visual" else jobs[item["source"]]
    (output / "EVIDENCE.md").write_text(markdown(index), encoding="utf-8")
    (output / "index.json").write_text(json.dumps(index, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    manifest = [f"{digest(path)}  {path.relative_to(output).as_posix()}"
                for path in sorted(output.rglob("*")) if path.is_file() and path.name != "SHA256SUMS"]
    (output / "SHA256SUMS").write_text("\n".join(manifest) + "\n", encoding="utf-8")
    print(json.dumps({"artifact_name": ARTIFACT_NAME, "copied_files": len(files),
                      "visual_scenarios": len(index["visual"]["scenarios"]),
                      "headless_reports": len(index["headless_reports"]), "warnings": warnings}, indent=2))


if __name__ == "__main__":
    main()
